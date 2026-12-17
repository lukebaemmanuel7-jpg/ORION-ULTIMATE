#!/usr/bin/env python3
"""Interactive ORION Termux entry point. Run manually; no background service."""
from __future__ import annotations

import argparse
import getpass
import os
import signal
import select
from pathlib import Path
import sys
from urllib.parse import urlsplit

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from orion_termux_runtime import OrionTermuxRuntime



def read_interruptible(prompt: str) -> str:
    """Read terminal input while remaining responsive to process signals."""
    print(prompt, end="", flush=True)
    while True:
        readable, _, _ = select.select([sys.stdin], [], [], 0.5)
        if readable:
            line = sys.stdin.readline()
            if line == "":
                raise EOFError
            return line.strip()


def main() -> int:
    parser = argparse.ArgumentParser(
        description="ORION — assistant Termux",
        epilog="Contrôle externe: --control status|stop|restart --data CHEMIN",
    )
    parser.add_argument("--data", default=os.environ.get("ORION_DATA_ROOT", str(Path.home() / "ORION_DATA")))
    parser.add_argument("--model-url", default=f"http://127.0.0.1:{os.environ.get('ORION_QWEN_PORT', '8080')}")
    parser.add_argument("--no-web", action="store_true")
    parser.add_argument("--web", action="store_true", help="Démarrer la console JARVIS locale dans le navigateur")
    parser.add_argument("--web-port", type=int, default=8002)
    model_group = parser.add_mutually_exclusive_group()
    model_group.add_argument("--manage-model", action="store_true", help="Démarrer et arrêter Qwen via le superviseur ORION")
    model_group.add_argument("--adaptive-model", action="store_true", help="Choisir Qwen 1.5B ou 0.5B selon la RAM disponible")
    conversation_group = parser.add_mutually_exclusive_group()
    conversation_group.add_argument("--save-conversations", action="store_true", dest="save_conversations")
    conversation_group.add_argument("--no-save-conversations", action="store_false", dest="save_conversations")
    parser.set_defaults(save_conversations=True)
    parser.add_argument("--enable-personal-memory", action="store_true", default=os.environ.get("ORION_ENABLE_PERSONAL_MEMORY") == "1", help="Autoriser la mémoire personnelle après demande explicite")
    parser.add_argument("--migrate-legacy-data", action="store_true", help="Prévisualiser puis copier l’ancien data/data/ sans supprimer la source")
    parser.add_argument(
        "--memory-encryption", choices=("auto", "initialize", "off"), default="auto",
        help="Déverrouiller le chiffrement mémoire existant, l'initialiser avec migration, ou le désactiver"
    )
    parser.add_argument(
        "--import-legacy-memory", action="store_true",
        help="Prévisualiser puis importer les anciennes sources JSON/SQLite dans le dépôt chiffré"
    )
    parser.add_argument("--show-bridge-pairing", action="store_true",
                        help="Afficher explicitement le jeton privé pour appairer l'application Android")
    parser.add_argument("--rotate-bridge-pairing", action="store_true",
                        help="Remplacer le jeton privé du bridge et du moteur Qwen")
    parser.add_argument(
        "--federation-identity", choices=("initialize", "show"),
        help="Initialiser explicitement ou afficher l'identité publique fédérée Termux"
    )
    parser.add_argument(
        "--install-federation-authority-manifest", metavar="MANIFEST",
        help="Installer explicitement un manifeste d'autorités v2 signé par la racine approuvée"
    )
    parser.add_argument(
        "--federation-authority-root-public-key", metavar="PEM",
        help="Clé publique racine P-256 PEM; fichier privé 0600"
    )
    parser.add_argument(
        "--federation-authority-root-sha256", metavar="HEX",
        help="Empreinte SHA-256 DER de la racine obtenue par un canal indépendant"
    )
    parser.add_argument(
        "--verify-federation-authority", action="store_true",
        help="Vérifier le manifeste persistant avec la racine épinglée et une empreinte indépendante"
    )
    parser.add_argument(
        "--federation-authority-status", action="store_true",
        help="Afficher un diagnostic passif du stockage fédéré sans activer de handler"
    )
    parser.add_argument("--control", choices=("status", "stop", "restart"),
                        help="Contrôler une session ORION déjà lancée depuis une autre session Termux")
    args = parser.parse_args()

    if args.federation_authority_status:
        from orion_federation_startup import federation_startup_snapshot
        snapshot = federation_startup_snapshot(
            args.data,
            handler_configured=False,
            verified_manifest_version=None,
        )
        print(json_status({
            "inspection": "DISK_ONLY_PASSIVE",
            "handler_configured": False,
            "cryptographic_signature_checked": False,
            "startup": snapshot,
        }))
        print("Diagnostic du stockage uniquement : aucune signature n'a été revérifiée et aucun handler n'a été activé.", file=sys.stderr)
        return 0

    if (args.federation_authority_root_public_key or
        args.federation_authority_root_sha256 or
        args.install_federation_authority_manifest or
        args.verify_federation_authority):
        from orion_federation_authority_policy import OrionFederationAuthorityManifestStore
        from orion_federation_root_verifier import (
            load_p256_root_verifier, load_persisted_root_verifier,
            persist_root_key_once, read_signed_manifest_file,
        )
        try:
            data_root = Path(args.data).expanduser()
            try:
                data_root.resolve().relative_to(Path.home().resolve())
            except ValueError:
                raise PermissionError("Le stockage d'autorité doit rester dans le HOME privé de Termux.")
            store = OrionFederationAuthorityManifestStore(
                data_root / "data" / "security" / "federation" / "authority-manifest.json"
            )
            if args.verify_federation_authority:
                if (args.install_federation_authority_manifest or
                    args.federation_authority_root_public_key or
                    not args.federation_authority_root_sha256):
                    parser.error("La vérification exige uniquement --verify-federation-authority et l'empreinte racine.")
                verify_root, fingerprint = load_persisted_root_verifier(
                    data_root, args.federation_authority_root_sha256
                )
                policy = store.load(verify_root_signature=verify_root)
                if policy is None:
                    raise PermissionError("Aucun manifeste d'autorité persistant.")
                print("Manifeste persistant valide; signature et version monotone vérifiées.")
                print("Version :", policy.manifest_version)
                print("Autorités :", len(policy.authority_device_ids))
                print("Empreinte racine :", fingerprint)
                print("Vérification seule : aucun handler réseau n'a été activé.")
                return 0

            if not (args.federation_authority_root_public_key and
                    args.federation_authority_root_sha256 and
                    args.install_federation_authority_manifest):
                parser.error("L'installation exige le manifeste, la clé publique racine et son empreinte SHA-256.")
            verify_root, canonical_root_pem, fingerprint = load_p256_root_verifier(
                args.federation_authority_root_public_key,
                args.federation_authority_root_sha256,
            )
            root_path = persist_root_key_once(data_root, canonical_root_pem, fingerprint)
            raw_manifest = read_signed_manifest_file(args.install_federation_authority_manifest)
            policy = store.install(raw_manifest, verify_root_signature=verify_root)
            print("Manifeste d'autorité installé et signature racine vérifiée.")
            print("Version :", policy.manifest_version)
            print("Autorités :", len(policy.authority_device_ids))
            print("Empreinte racine :", fingerprint)
            print("Racine épinglée :", root_path)
            print("Aucun pair n'a été appairé et aucun serveur réseau n'a été démarré.")
            return 0
        except Exception as exc:
            print(f"Opération sur le manifeste d'autorité refusée : {type(exc).__name__}: {exc}", file=sys.stderr)
            return 3

    if args.federation_identity:
        import base64
        from orion_termux_federation_keystore import TermuxFederationIdentityService
        private_directory = (
            Path(args.data).expanduser() / "data" / "security" / "federation"
        ).resolve()
        try:
            private_directory.relative_to(Path.home().resolve())
        except ValueError:
            print("Le stockage fédéré doit rester dans le HOME privé de Termux.", file=sys.stderr)
            return 2
        service = TermuxFederationIdentityService(private_directory)
        identity_file = service.identity_path
        if identity_file.is_symlink():
            print("Le fichier d'identité fédérée ne peut pas être un lien symbolique.", file=sys.stderr)
            return 3
        if args.federation_identity == "show" and not identity_file.exists():
            print("Aucune identité fédérée Termux n'est initialisée.", file=sys.stderr)
            return 2
        try:
            identity = service.load_or_create_identity("ORION Termux")
        except Exception as exc:
            print(f"Identité fédérée indisponible : {type(exc).__name__}: {exc}", file=sys.stderr)
            return 3
        print("Identité fédérée ORION — Termux")
        print("Appareil :", identity.device_id)
        print("Protocole :", identity.protocol_version)
        print("Empreinte de signature SHA-256 :", identity.signing_key_id)
        print("Clé publique de signature (DER/Base64) :",
              base64.b64encode(identity.signing_public_key).decode("ascii"))
        print("Empreinte ECDH SHA-256 :",
              __import__("hashlib").sha256(identity.key_agreement_public_key).hexdigest())
        print("Clé publique ECDH (DER/Base64) :",
              base64.b64encode(identity.key_agreement_public_key).decode("ascii"))
        print("Garde : logiciel Termux, non matériel ; une extraction complète du HOME peut compromettre les clés.")
        print("Cette opération ne paire aucun appareil et n'active aucun serveur réseau.")
        return 0

    if args.show_bridge_pairing or args.rotate_bridge_pairing:
        from orion_bridge_auth import OrionBridgeAuthenticator
        authenticator = OrionBridgeAuthenticator(args.data)
        token = authenticator.rotate_pairing_token() if args.rotate_bridge_pairing else authenticator.pairing_token
        print("Identifiant runtime :", authenticator.runtime_id)
        print("JETON PRIVÉ (ne pas partager) :", token)
        print("Saisissez ce jeton dans Paramètres > Liaison Android–Termux sur ORION Android.")
        if args.rotate_bridge_pairing:
            print("Redémarrez ORION Termux pour appliquer le nouveau jeton au serveur Qwen.")
        return 0

    if args.control:
        from orion_termux_control import status as control_status, stop as control_stop, restart as control_restart
        try:
            if args.control == "status":
                print(json_status(control_status(args.data)))
            elif args.control == "stop":
                print(json_status(control_stop(args.data)))
            else:
                control_restart(args.data)
        except Exception as exc:
            print(f"Contrôle ORION impossible : {type(exc).__name__}: {exc}", file=sys.stderr)
            return 3
        return 0

    def _terminate_foreground(_signum, _frame):
        raise SystemExit(0)

    signal.signal(signal.SIGTERM, _terminate_foreground)

    supervisor = None
    model_manager = None
    runtime = None
    instance_lock = None
    memory_cipher = None
    try:
        from orion_termux_instance_lock import OrionTermuxInstanceLock
        try:
            instance_lock = OrionTermuxInstanceLock(args.data)
        except RuntimeError as exc:
            print(str(exc), file=sys.stderr)
            return 2

        if args.migrate_legacy_data:
            from orion_data_layout_migration import migrate_legacy_nested_data
            plan = migrate_legacy_nested_data(args.data)
            if plan["status"] == "no_legacy_layout":
                print("Aucun ancien dossier data/data/ détecté. Aucune migration nécessaire.")
                return 0
            print(f"Migration proposée : {plan['files']} fichier(s), {plan['bytes']} octet(s).")
            print(f"Déjà identiques : {plan['identical']}. Les sources ne seront jamais supprimées.")
            confirmation = input("Copier les données vers data/ ? Tapez OUI pour confirmer : ").strip()
            if confirmation != "OUI":
                print("Migration annulée; aucune donnée source modifiée.")
                return 0
            result = migrate_legacy_nested_data(args.data, confirmed=True)
            print(f"Migration terminée : {result['copied']} copié(s), {result['identical']} identique(s).")
            print("Les anciennes données restent intactes dans data/data/.")
            return 0

        # One private token authenticates both the JARVIS bridge and llama-server.
        # It is generated once, stored with owner-only permissions and never logged.
        from orion_bridge_auth import OrionBridgeAuthenticator
        bridge_authenticator = OrionBridgeAuthenticator(args.data)
        qwen_key_path = (Path(args.data).expanduser() / "data" / "security" / "qwen-api-key").absolute()
        if qwen_key_path.exists() and (qwen_key_path.is_symlink() or not qwen_key_path.is_file()):
            raise RuntimeError("Fichier de clé Qwen non sûr.")
        key_fd = os.open(
            qwen_key_path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC | getattr(os, "O_NOFOLLOW", 0), 0o600
        )
        try:
            os.fchmod(key_fd, 0o600)
            with os.fdopen(key_fd, "w", encoding="ascii") as key_stream:
                key_stream.write(bridge_authenticator.pairing_token + "\n")
                key_stream.flush()
                os.fsync(key_stream.fileno())
        except BaseException:
            raise
        os.environ["ORION_QWEN_API_KEY_FILE"] = str(qwen_key_path)

        from orion_memory_crypto import OrionMemoryEncryption
        memory_keyring_path = Path(args.data).expanduser() / "data" / "security" / "memory-keyring.json"
        memory_cipher = OrionMemoryEncryption(memory_keyring_path)
        if args.memory_encryption == "initialize":
            if memory_cipher.initialized:
                raise RuntimeError("Un trousseau mémoire existe déjà; aucune réinitialisation ne sera effectuée.")
            first = getpass.getpass("Nouvelle phrase secrète pour la mémoire ORION (12 caractères minimum) : ")
            second = getpass.getpass("Confirmer la phrase secrète : ")
            if first != second:
                raise ValueError("Les phrases secrètes ne correspondent pas.")
            memory_cipher.initialize(first)
            from orion_memory import PortableMemoryRepository
            plaintext_repository = PortableMemoryRepository(args.data)
            migration = memory_cipher.migrate_plaintext_records(plaintext_repository)
            print("Chiffrement mémoire portable : " + str(migration["migrated"]) + " enregistrement(s) converti(s).")
            print("Copies de récupération conservées sous forme chiffrée dans " + migration["backup_directory"] + ".")

            # Legacy JSON/SQLite inputs are read-only. Import is separately confirmed;
            # original files remain untouched for recovery and are reported as plaintext.
            from orion_memory_migration import preview_legacy_migration, apply_legacy_migration
            legacy_report = preview_legacy_migration(
                args.data, include_personal=True, include_conversations=True,
                include_knowledge=True, now_epoch_ms=int(__import__("time").time() * 1000)
            )
            print("Aperçu des anciennes sources :", json_status(legacy_report.summary()))
            if legacy_report.planned and not legacy_report.errors:
                legacy_confirmation = input(
                    "Importer ces anciennes mémoires dans le dépôt chiffré sans supprimer les sources originales ? Tapez OUI : "
                ).strip()
                if legacy_confirmation == "OUI":
                    encrypted_repository = memory_cipher.repository(args.data)
                    applied = apply_legacy_migration(
                        legacy_report, encrypted_repository, confirm_import=True
                    )
                    print("Résultat de migration legacy :", json_status(applied.summary()))
                else:
                    print("Import legacy différé. Les fichiers sources restent intacts et non chiffrés.")
            elif legacy_report.errors:
                print("Migration legacy bloquée; les sources originales restent intactes.")
        elif memory_cipher.initialized:
            if args.memory_encryption == "off":
                raise RuntimeError("Trousseau mémoire présent : désactivation refusée pour éviter d'exposer les données.")
            passphrase = getpass.getpass("Phrase secrète de la mémoire ORION : ")
            memory_cipher.unlock(passphrase)
            from orion_memory import PortableMemoryRepository
            current_report = memory_cipher.encryption_report(memory_cipher.repository(args.data))
            if current_report["plaintext_records"] > 0:
                resume = input(
                    "Des enregistrements .ormem en clair subsistent après une migration interrompue. Reprendre la migration ? Tapez OUI : "
                ).strip()
                if resume == "OUI":
                    resumed = memory_cipher.migrate_plaintext_records(
                        PortableMemoryRepository(args.data)
                    )
                    print("Reprise de migration :", json_status(resumed))
            print("Trousseau mémoire déverrouillé (clé v" + str(memory_cipher.active_key_version) + ").")
        elif args.memory_encryption == "off":
            memory_cipher = None
            print("AVERTISSEMENT : la mémoire reste non chiffrée au repos.")
        else:
            memory_cipher = None
            print("AVERTISSEMENT : aucun trousseau mémoire configuré; données existantes conservées sans modification.")

        if args.import_legacy_memory:
            if memory_cipher is None:
                raise RuntimeError("Le trousseau mémoire doit être initialisé et déverrouillé avant l'import legacy.")
            from orion_memory_migration import preview_legacy_migration, apply_legacy_migration
            legacy_report = preview_legacy_migration(
                args.data, include_personal=True, include_conversations=True,
                include_knowledge=True, now_epoch_ms=int(__import__("time").time() * 1000)
            )
            print("Aperçu des anciennes sources :", json_status(legacy_report.summary()))
            if legacy_report.planned and not legacy_report.errors:
                approval = input(
                    "Importer ces anciennes mémoires dans le dépôt chiffré sans supprimer les sources originales ? Tapez OUI : "
                ).strip()
                if approval == "OUI":
                    applied = apply_legacy_migration(
                        legacy_report, memory_cipher.repository(args.data), confirm_import=True
                    )
                    print("Résultat de migration legacy :", json_status(applied.summary()))
                else:
                    print("Import legacy différé; sources conservées sans modification.")
            elif legacy_report.errors:
                print("Migration legacy bloquée; sources conservées.")

        if args.adaptive_model:
            from orion_adaptive_qwen import AdaptiveQwenManager
            model_manager = AdaptiveQwenManager.from_environment()
            validate_model_endpoint(args.model_url, model_manager.port)
            model_manager.start()
            model = model_manager
        else:
            if args.manage_model:
                from orion_qwen_supervisor import OrionQwenSupervisor
                supervisor = OrionQwenSupervisor.from_environment()
                validate_model_endpoint(args.model_url, supervisor.port)
                supervisor.start()
            from orion_termux_runtime import LocalQwenClient
            model = LocalQwenClient(args.model_url)
        runtime = OrionTermuxRuntime(
            args.data, model=model,
            search_provider=OfflineProvider() if args.no_web else None,
            conversation_history_enabled=args.save_conversations,
            personal_memory_enabled=args.enable_personal_memory,
            memory_cipher=memory_cipher,
        )

        print("O.R.I.O.N. — Comprendre. Anticiper. Analyser. Agir.")
        print("Contrôle externe : python start_orion_termux.py --control status|stop|restart --data CHEMIN")
        print("Commandes : /status, /skills, /skill enable|disable|grant|revoke ID,")
        print("            /skill history, /memory check|recover|backup|restore|rotate, /automation list|create|enable|disable|delete|run|history, /voice on|off, /listen, /speak TEXTE,")
        print("            /agents status | run MISSION | run-all MISSION, /search QUESTION, /document [--ocr] CHEMIN, /translate TEXTE, /sync init|unlock|lock|rotate, /quit")
        print("La voix reste désactivée tant que /voice on n'a pas été demandé.")
        if args.web:
            from orion_termux_web import OrionWebConsole
            web_console = OrionWebConsole(
                runtime, port=args.web_port,
                revocation_handler=runtime.federation_revocation_handler,
            )
            try:
                url = web_console.start(open_browser=True)
                print(f"Interface JARVIS : {url}")
                print("Gardez cette session Termux active. Ctrl+C pour arrêter ORION.")
                import time
                while True:
                    time.sleep(3600)
            except KeyboardInterrupt:
                print("\nArrêt demandé.")
            finally:
                web_console.stop()
            return 0

        while True:
            try:
                line = read_interruptible("\nVous > ")
            except (EOFError, KeyboardInterrupt):
                print("\nORION : session terminée.")
                break
            if not line:
                continue
            if line in {"/quit", "/exit"}:
                break
            if line in {"/help", "/aide"}:
                print("Utilisez /status, /skills, /skill enable|disable|grant|revoke ID,")
                print("/skill history, /memory check|recover|backup|restore CHEMIN|rotate, /automation list|create|enable|disable|delete|run|history, /voice on|off, /listen,")
                print("/speak TEXTE, /listen [auto|fr|en], /agents status | run MISSION | run-all MISSION, /search QUESTION, /document CHEMIN, /translate TEXTE, /sync init|unlock|lock|rotate, /quit")
                continue

            if line == "/agents status":
                print(json_status(runtime.status().get("agents", {})))
                continue
            if line.startswith("/agents run-all "):
                mission = line[len("/agents run-all "):].strip()
                if not mission:
                    print("Syntaxe : /agents run-all MISSION")
                    continue
                try:
                    from orion_agents import TEAMS
                    team_ids = [team.id for team in TEAMS if team.id != "qa-01"]
                    result = runtime.run_agent_mission(mission, team_ids=team_ids)
                    print(json_status(result))
                except Exception as exc:
                    print("Mission complète refusée ou indisponible :", type(exc).__name__, str(exc)[:240])
                continue
            if line.startswith("/agents run "):
                mission = line[len("/agents run "):].strip()
                if not mission:
                    print("Syntaxe : /agents run MISSION")
                    continue
                try:
                    result = runtime.run_agent_mission(mission)
                    print(json_status(result))
                except Exception as exc:
                    print("Mission multi-agents refusée ou indisponible :", type(exc).__name__, str(exc)[:240])
                continue
            if line.startswith("/agents"):
                print("Syntaxe : /agents status | /agents run MISSION | /agents run-all MISSION")
                continue

            if line.startswith("/sync"):
                parts = line.split()
                if len(parts) != 2 or parts[1] not in {"init", "unlock", "lock", "rotate"}:
                    print("Syntaxe : /sync init|unlock|lock|rotate")
                    continue
                try:
                    if parts[1] in {"init", "unlock"}:
                        first = getpass.getpass("Phrase secrète du journal ORION : ")
                        if parts[1] == "init":
                            second = getpass.getpass("Confirmer la phrase secrète : ")
                            if first != second:
                                print("Confirmation différente; aucune initialisation.")
                                continue
                            version = runtime.unlock_sync_journal(first, initialize_if_missing=True)
                            print(f"Trousseau initialisé et déverrouillé (clé v{version}). Aucun transfert réseau démarré.")
                        else:
                            version = runtime.unlock_sync_journal(first)
                            print(f"Journal déverrouillé (clé active v{version}). Aucun transfert réseau démarré.")
                    elif parts[1] == "lock":
                        runtime.lock_sync_journal()
                        print("Journal verrouillé; clés en mémoire effacées best-effort.")
                    else:
                        version = runtime.rotate_sync_key()
                        print(f"Nouvelle version de clé active : v{version}. Les anciennes versions restent lisibles.")
                except Exception as exc:
                    print("Opération de synchronisation refusée :", type(exc).__name__)
                continue
            if line == "/status":
                print(json_status(runtime.status()))
                continue
            if line.startswith("/memory"):
                parts = line.split()
                if len(parts) == 2 and parts[1] == "check":
                    print(json_status(runtime.memory_integrity_report()))
                    if memory_cipher is not None:
                        print(json_status(memory_cipher.encryption_report(runtime.memory.repository)))
                    continue
                if len(parts) == 2 and parts[1] == "rotate":
                    if memory_cipher is None:
                        print("Activez d'abord le chiffrement mémoire.")
                    else:
                        try:
                            rotation = memory_cipher.rotate_and_reencrypt(runtime.memory.repository)
                            print("Nouvelle version de clé mémoire :", rotation["key_version"])
                            print("Enregistrements rechiffrés :", rotation["records_reencrypted"])
                            print("Sauvegarde de récupération chiffrée :", rotation["backup_directory"])
                            print("Les anciennes versions restent disponibles pour restaurer les sauvegardes antérieures.")
                        except Exception as exc:
                            print("Rotation refusée :", type(exc).__name__)
                    continue
                if len(parts) == 2 and parts[1] == "backup":
                    try:
                        print(json_status(runtime.memory.backup_memory()))
                    except Exception as exc:
                        print("Sauvegarde mémoire refusée :", type(exc).__name__)
                    continue
                if len(parts) == 3 and parts[1] == "restore":
                    confirmation = input(
                        "Restaurer uniquement les mémoires absentes depuis cette sauvegarde chiffrée ? Tapez OUI : "
                    ).strip()
                    if confirmation != "OUI":
                        print("Restauration annulée; aucune donnée modifiée.")
                        continue
                    try:
                        print(json_status(runtime.memory.restore_memory_backup(parts[2])))
                    except Exception as exc:
                        print("Restauration refusée :", type(exc).__name__)
                    continue
                if len(parts) == 2 and parts[1] == "recover":
                    confirmation = input(
                        "Mettre les enregistrements endommagés en quarantaine sans supprimer leurs octets ? Tapez OUI : "
                    ).strip()
                    if confirmation != "OUI":
                        print("Récupération annulée; aucune donnée modifiée.")
                        continue
                    print(json_status(runtime.recover_memory()))
                    continue
                print("Syntaxe : /memory check|recover|backup|restore CHEMIN_SAUVEGARDE|rotate")
                continue
            if line == "/skills":
                print(json_status(runtime.skill_catalog()))
                continue
            if line.startswith("/skill "):
                parts = line.split()
                try:
                    if len(parts) == 3 and parts[1] in {"enable", "disable"}:
                        runtime.skills.set_skill_enabled(parts[2], parts[1] == "enable")
                        print("Configuration enregistrée.")
                    elif len(parts) == 3 and parts[1] == "grant":
                        runtime.skills.grant_skill(parts[2])
                        print("Autorisation ORION accordée pour cette compétence.")
                    elif len(parts) == 3 and parts[1] == "revoke":
                        runtime.skills.revoke_skill(parts[2])
                        print("Autorisation révoquée.")
                    elif len(parts) == 2 and parts[1] == "history":
                        print(runtime.skills.export_skill_history(100))
                    else:
                        print("Syntaxe : /skill enable|disable|grant|revoke ID | /skill history")
                except Exception as exc:
                    print("Modification refusée :", type(exc).__name__)
                continue
            if line.startswith("/automation"):
                parts = line.split()
                try:
                    store = runtime.skills.automation
                    if len(parts) == 2 and parts[1] == "list":
                        rules = store.all()
                        for rule in rules:
                            state = "active" if rule.enabled else "désactivée"
                            print(f"{rule.rule_id} · {rule.skill_id} · {rule.interval_minutes} min · {state} · {rule.last_result}")
                        if not rules:
                            print("Aucune routine configurée.")
                    elif len(parts) == 4 and parts[1] == "create":
                        if parts[2] not in {"device.status", "model.status"}:
                            print("Seules les routines device.status et model.status sont autorisées.")
                        else:
                            rule = store.create(parts[2], int(parts[3]))
                            print(f"Routine créée : {rule.rule_id} · {rule.skill_id} · toutes les {rule.interval_minutes} minutes.")
                            print("Rappel : l'exécution reste manuelle via /automation run; aucun daemon n'est actif.")
                    elif len(parts) == 3 and parts[1] in {"enable", "disable"}:
                        changed = store.set_enabled(parts[2], parts[1] == "enable")
                        print("Routine mise à jour." if changed else "Routine introuvable.")
                    elif len(parts) == 3 and parts[1] == "delete":
                        print("Routine supprimée." if store.delete(parts[2]) else "Routine introuvable.")
                    elif len(parts) == 2 and parts[1] == "run":
                        runs = runtime.run_due_automations()
                        for item in runs:
                            print(f"{item.rule_id}: {item.status} — {item.message}")
                        if not runs:
                            print("Aucune routine en attente ou exécutable.")
                    elif len(parts) == 2 and parts[1] == "history":
                        print(runtime.skills.export_automation_history(100))
                    else:
                        print("Syntaxe : /automation list | create device.status|model.status MINUTES | enable|disable|delete ID | run | history")
                except Exception as exc:
                    print("Automatisation indisponible :", type(exc).__name__)
                continue
            if line == "/voice on":
                runtime.enable_microphone(True)
                print("Microphone activé à la demande. /listen lance une seule écoute.")
                continue
            if line == "/voice off":
                runtime.enable_microphone(False)
                print("Microphone désactivé.")
                continue
            if line == "/listen" or line.startswith("/listen "):
                language = line.partition(" ")[2].strip() or "auto"
                if language not in {"auto", "fr", "en"}:
                    print("Syntaxe : /listen [auto|fr|en]")
                    continue
                try:
                    heard = runtime.listen_once(language=language)
                    print("Vous (voix) :", heard)
                    print("ORION :", runtime.respond(heard))
                except Exception as exc:
                    print("Voix indisponible :", type(exc).__name__, str(exc)[:180])
                continue
            if line.startswith("/speak "):
                print("Synthèse vocale :", "OK" if runtime.speak(line[7:]) else "indisponible")
                continue
            if line.startswith("/search "):
                try:
                    execution = runtime.search_web(line[8:])
                    result = execution.response
                    if result.results:
                        # The cached result set is reviewed by Qwen; only the top three
                        # filtered sources are shown and offered for explicit memory saving.
                        print(runtime.answer_web_research(line[8:]))
                        selected_results = result.results[:3]
                        selection = input("Numéros des sources à enregistrer en mémoire (1-3; vide = aucun) > ").strip()
                        chosen = {int(value.strip()) for value in selection.split(",")
                                  if value.strip().isdigit() and 1 <= int(value.strip()) <= len(selected_results)}
                        saved = sum(int(runtime.save_research_result(item))
                                     for index, item in enumerate(selected_results, start=1)
                                     if index in chosen)
                        print(f"{saved} résultat(s) enregistré(s) après sélection explicite.")
                    else:
                        print(result.warning or "Aucun résultat Web exploitable.")
                except Exception as exc:
                    print("Recherche indisponible :", type(exc).__name__)
                continue
            if line.startswith("/document "):
                try:
                    argument = line[10:].strip()
                    allow_ocr = argument.startswith("--ocr ")
                    document_path = argument[6:].strip() if allow_ocr else argument
                    if not document_path:
                        print("Syntaxe : /document [--ocr] CHEMIN")
                        continue
                    doc = runtime.import_document(document_path, allow_ocr=allow_ocr)
                    print(f"Document : {doc.status.value} | {len(doc.chunks)} extraits")
                    for chunk in doc.chunks[:40]:
                        print(f"{chunk.index + 1}. {chunk.text[:220]}")
                    if doc.chunks:
                        selection = input("Extraits à enregistrer (numéros séparés par virgule; vide = aucun) > ").strip()
                        indexes = {int(v.strip()) for v in selection.split(",")
                                   if v.strip().isdigit() and 1 <= int(v.strip()) <= len(doc.chunks)}
                        ids = [chunk.id for chunk in doc.chunks if chunk.index + 1 in indexes]
                        print(f"{runtime.save_document_chunks(ids)} extrait(s) enregistré(s).")
                except Exception as exc:
                    print("Import impossible :", type(exc).__name__)
                continue
            if line.startswith("/translate "):
                result = runtime.translate(line[11:], "auto", "fr")
                quality = getattr(getattr(result, "quality", None), "value", "résultat")
                coverage = getattr(result, "coverage", 0)
                print(f"ORION ({quality}, couverture {coverage:.0%}) :", getattr(result, "text", str(result)))
                continue
            print("\nORION :", runtime.respond(line))
        return 0
    finally:
        cleanup_resources(runtime, supervisor, instance_lock, model_manager, memory_cipher)


def validate_model_endpoint(model_url: str, supervisor_port: int) -> None:
    """Validate the complete local HTTP endpoint before starting the model process."""
    try:
        parsed = urlsplit(model_url)
        effective_port = parsed.port or 80
        expected_port = int(supervisor_port)
        valid_port = 1 <= expected_port <= 65535
    except (TypeError, ValueError):
        raise ValueError("Adresse du moteur local invalide.") from None
    if (
        not valid_port
        or parsed.scheme != "http"
        or parsed.username is not None
        or parsed.password is not None
        or parsed.path not in ("", "/")
        or parsed.query
        or parsed.fragment
    ):
        raise ValueError("Adresse du moteur local invalide.")
    if parsed.hostname not in {"127.0.0.1", "localhost", "::1"} or effective_port != expected_port:
        raise ValueError("Le port du client Qwen ne correspond pas au port du superviseur ORION.")


def cleanup_resources(runtime, supervisor, instance_lock, model_manager=None, memory_cipher=None):
    try:
        if runtime is not None:
            runtime.close()
    finally:
        try:
            if model_manager is not None:
                model_manager.close()
        finally:
            try:
                if supervisor is not None:
                    supervisor.stop()
            finally:
                try:
                    if memory_cipher is not None:
                        memory_cipher.lock()
                finally:
                    if instance_lock is not None:
                        instance_lock.release()


def json_status(status):
    import json
    return json.dumps(status, ensure_ascii=False, indent=2)


class OfflineProvider:
    def search(self, query, limit):
        return []

if __name__ == "__main__":
    raise SystemExit(main())
