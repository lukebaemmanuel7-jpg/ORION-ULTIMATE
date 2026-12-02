"""Runnable Termux/PC HTTPS sync service for ORION.

The service provides transport and encrypted durable queues. A DATA adapter must
enqueue exported batches and apply verified inbox batches after explicit policy checks.
"""
from __future__ import annotations
import argparse
import getpass
from pathlib import Path

from orion_federation import (
    FederatedDevice, SQLitePeerTrustStore, SQLiteReplayGuard, SQLiteNonceGuard
)
from orion_sync_crypto import (
    TermuxSyncIdentity, AesGcmInboxCodec, build_pairing_bundle,
    approve_pairing_bundle, load_or_create_storage_key
)
from orion_sync_inbox import SQLiteSyncInboxStore, SQLiteSyncOutboxStore
from orion_sync_https_handler import (
    OrionSyncHttpsReceiveHandler, OrionSyncAckReceiveHandler, OrionSyncPollAuthorizer
)
from orion_sync_https_transport import OrionSyncHttpsServer


def main():
    parser = argparse.ArgumentParser(description="Service de synchronisation ORION TLS")
    parser.add_argument("--data-dir", default=str(Path.home() / ".orion" / "data" / "sync"))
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

    if not args.certificate or not args.private_key:
        parser.error("Le service exige --certificate et --private-key TLS valides.")

    storage_key = load_or_create_storage_key(data_dir / "storage.salt", passphrase)
    codec = AesGcmInboxCodec(storage_key)
    inbox = SQLiteSyncInboxStore(data_dir / "inbox.sqlite", encrypt=codec.encrypt, decrypt=codec.decrypt)
    outbox = SQLiteSyncOutboxStore(data_dir / "outbox.sqlite", encrypt=codec.encrypt, decrypt=codec.decrypt)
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

    server = OrionSyncHttpsServer(
        args.host, args.port, receiver,
        certificate=args.certificate, private_key=args.private_key,
        outbox_provider=poll_authorizer, outbox_getter=next_outbox,
        ack_receiver=ack_receiver
    )
    print("ORION Sync TLS actif sur", args.host, args.port)
    print("Boîtes chiffrées actives. Les lots DATA doivent être produits par l'adaptateur de données.")
    try:
        server.serve_forever()
    finally:
        server.shutdown()
        inbox.close()
        outbox.close()
        trust.close()
        replay.close()
        nonces.close()
        storage_key = b"\\x00" * len(storage_key)


if __name__ == "__main__":
    main()
