"""Runnable Termux/PC HTTPS sync service for ORION.

The service provides transport and encrypted durable queues. A DATA adapter must
enqueue exported batches and apply verified inbox batches after explicit policy checks.
"""
from __future__ import annotations
import argparse
import getpass
import os
import threading
from pathlib import Path

from orion_federation import (
    FederatedDevice, SQLitePeerTrustStore, SQLiteReplayGuard, SQLiteNonceGuard
)
from orion_sync_crypto import (
    TermuxSyncIdentity, AesGcmInboxCodec, build_pairing_bundle,
    approve_pairing_bundle, load_or_create_storage_key
)
from orion_sync_inbox import SQLiteSyncInboxStore, SQLiteSyncOutboxStore
from orion_sync_data_adapter import EncryptedPortableDataAdapter
from orion_sync_https_handler import (
    OrionSyncHttpsReceiveHandler, OrionSyncAckReceiveHandler, OrionSyncPollAuthorizer, OrionSyncInboxProcessor
)
from orion_sync_https_transport import OrionSyncHttpsServer


def main():
    parser = argparse.ArgumentParser(description="Service de synchronisation ORION TLS")
    parser.add_argument("--data-dir", default=str(Path.home() / ".orion" / "data" / "sync"))
    parser.add_argument("--portable-data-dir", default=str(Path.home() / ".orion" / "data"))
    parser.add_argument("--queue-outbox-for", help="Queue a current encrypted DATA snapshot for this trusted peer device ID")
    parser.add_argument("--device-id", default="termux-device")
    parser.add_argument("--display-name", default="ORION Termux")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8769)
    parser.add_argument("--certificate")
    parser.add_argument("--private-key")
    parser.add_argument("--export-pairing", action="store_true")
    parser.add_argument("--trust-pairing", help="Chemin du bundle public du pair")
    parser.add_argument("--fingerprint", help="Empreinte SHA-256 vérifiée par un canal distinct")
    parser.add_argument("--approve", action="store_true", help="Confirme explicitement le jumelage")
    args = parser.parse_args()

    os.umask(0o077)
    data_dir = Path(args.data_dir).expanduser()
    data_dir.mkdir(parents=True, exist_ok=True)
    passphrase = getpass.getpass("Phrase secrète du coffre ORION : ")
    if len(passphrase) < 12:
        parser.error("La phrase secrète doit comporter au moins 12 caractères.")

    identity_path = data_dir / "identity.enc"
    if identity_path.exists():
        identity = TermuxSyncIdentity.load_encrypted(identity_path, passphrase)
    else:
        identity = TermuxSyncIdentity.generate()
        identity.save_encrypted(identity_path, passphrase)

    local = FederatedDevice(
        args.device_id, args.display_name, identity.signing_public_key,
        "termux-p256-v1", identity.agreement_public_key
    )
    if not local.valid():
        parser.error("Identité locale invalide.")

    if args.export_pairing:
        print(build_pairing_bundle(identity, args.device_id, args.display_name))
        print("Empreinte SHA-256 :", identity.fingerprint)
        return

    trust = SQLitePeerTrustStore(data_dir / "trusted-peers.sqlite")
    if args.trust_pairing:
        if not args.fingerprint or not args.approve:
            parser.error("Le jumelage exige --fingerprint et --approve après comparaison hors bande.")
        raw = Path(args.trust_pairing).read_text(encoding="utf-8")
        peer = approve_pairing_bundle(
            raw, expected_fingerprint=args.fingerprint, user_approved=args.approve
        )
        trust.trust(peer)
        print("Pair approuvé :", peer.device_id)
        trust.close()
        return

    if not args.queue_outbox_for and (not args.certificate or not args.private_key):
        parser.error("Le service exige --certificate et --private-key TLS valides.")

    storage_key = load_or_create_storage_key(data_dir / "storage.salt", passphrase)
    codec = AesGcmInboxCodec(storage_key)
    inbox = SQLiteSyncInboxStore(data_dir / "inbox.sqlite", encrypt=codec.encrypt, decrypt=codec.decrypt)
    outbox = SQLiteSyncOutboxStore(data_dir / "outbox.sqlite", encrypt=codec.encrypt, decrypt=codec.decrypt)
    portable_data = EncryptedPortableDataAdapter(args.portable_data_dir, storage_key)
    if args.queue_outbox_for:
        matches = [peer for peer in trust.list_trusted_devices() if peer.device_id == args.queue_outbox_for]
        if len(matches) != 1:
            parser.error("Le pair doit être approuvé et posséder une seule clé active.")
        batch_id = portable_data.enqueue_snapshot(
            identity, local.device_id, local.display_name, local.signing_key_id,
            matches[0], outbox
        )
        print("Lot DATA chiffré ajouté à la boîte sortante :", batch_id)
        portable_data.close()
        inbox.close()
        outbox.close()
        trust.close()
        storage_key = b""
        return
    replay = SQLiteReplayGuard(data_dir / "replay.sqlite")
    nonces = SQLiteNonceGuard(data_dir / "nonces.sqlite")

    verifier = lambda peer, message, signature: TermuxSyncIdentity.verify(
        peer.signing_public_key, message, signature
    )
    receiver = OrionSyncHttpsReceiveHandler(
        inbox=inbox, trust_store=trust, local_device=local,
        signer=identity.sign, verifier=verifier, replay_guard=replay
    )
    ack_receiver = OrionSyncAckReceiveHandler(
        outbox=outbox, trust_store=trust, local_device=local,
        verifier=verifier, replay_guard=replay
    )
    poll_authorizer = OrionSyncPollAuthorizer(
        trust_store=trust, verifier=verifier,
        nonce_guard=nonces, local_device_id=local.device_id
    )

    def next_outbox(peer_device_id):
        pending = outbox.next_pending(peer_device_id)
        return pending[1] if pending else None

    processor = OrionSyncInboxProcessor(
        inbox=inbox, identity=identity, trust_store=trust, local_device=local,
        apply_batch=portable_data.apply_incoming_batch
    )
    stop_worker = threading.Event()

    def process_inbox_loop():
        while not stop_worker.is_set():
            try:
                processor.process_pending(limit=50)
            except Exception:
                # Keep the service alive; staged batches remain available for retry.
                pass
            stop_worker.wait(5)

    server = OrionSyncHttpsServer(
        args.host, args.port, receiver,
        certificate=args.certificate, private_key=args.private_key,
        outbox_provider=poll_authorizer, outbox_getter=next_outbox,
        ack_receiver=ack_receiver
    )
    worker = threading.Thread(target=process_inbox_loop, name="orion-sync-inbox", daemon=True)
    worker.start()
    print("ORION Sync TLS actif sur", args.host, args.port)
    print("DATA chiffrées actives. Utilisez --queue-outbox-for <device-id> pour préparer un snapshot sortant.")
    try:
        server.serve_forever()
    finally:
        stop_worker.set()
        worker.join(timeout=3)
        server.shutdown()
        inbox.close()
        outbox.close()
        portable_data.close()
        trust.close()
        replay.close()
        nonces.close()
        storage_key = b""


if __name__ == "__main__":
    main()
