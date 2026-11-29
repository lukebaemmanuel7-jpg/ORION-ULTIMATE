# Point 12 — Fédération et synchronisation multi-appareils

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
Statut : protocoles partagés et politiques de sécurité ajoutés; transport réseau et raccordements plateformes non livrés.

## Objectif

Permettre à plusieurs installations ORION de coopérer sans serveur central obligatoire, tout en gardant une identité locale par appareil, une mémoire portable commune et le contrôle utilisateur sur chaque échange.

## Sous-points couverts

1. **Identité d'appareil** — identifiant stable, nom d'affichage borné, clé publique Ed25519 et empreinte SHA-256 cohérente. La clé privée reste dans le Keystore local.
2. **Invitation d'appairage** — nonce aléatoire 256 bits, identifiant d'invitation, expiration maximale de cinq minutes et liaison cryptographique des deux identités.
3. **Authentification mutuelle** — preuve de possession bilatérale : l'initiateur et le répondant signent chacun le même transcript de session via un vérificateur Ed25519 injecté; toute preuve manquante ou invalide est rejetée.
4. **Confiance explicite** — aucune confiance TOFU; aucune clé reçue n'est épinglée automatiquement. L'empreinte doit être vérifiée par canal indépendant puis l'utilisateur approuve.
5. **Révocation** — interface de révocation explicite via le magasin de confiance; la persistance concrète doit être raccordée au registre Keystore déjà présent.
6. **Anti-rejeu** — garde de séquence monotone par session, rejette doublons, retours en arrière et sauts excessifs. L'adaptateur doit appeler cette garde après authentification/déchiffrement.
7. **Canal sécurisé** — contrat imposant canal chiffré et authentifié, identifiant du pair attendu et fermeture explicite. Aucun socket HTTP/TCP non sécurisé n'est fourni.
8. **Consentement par domaine** — mémoire, connaissances, documents, conversations, tâches et réglages sont séparés; seuls les domaines explicitement consentis sont autorisés. Secrets Keystore, identifiants, journaux privés de sécurité, modèles exécutables et code de compétence ne sont pas synchronisés par défaut.
9. **Conflits** — horloges vectorielles distinguent ordre causal, égalité et concurrence. Une concurrence divergente exige fusion ou arbitrage; aucun écrasement silencieux.
10. **Suppressions** — les tombstones doivent être synchronisés avec horloge causale et période de rétention; une suppression locale n'est pas annulée par une ancienne copie.
11. **Intégrité** — les bundles de données existants fournissent manifeste, SHA-256, signature Ed25519 et chiffrement AES-GCM; la fédération doit réutiliser ces primitives, pas inventer un second format.
12. **Réseau pair-à-pair** — architecture sans serveur central obligatoire; découverte locale, relais et réseau public restent des adaptateurs futurs, désactivés par défaut.
13. **Résilience** — reprise par lots, curseurs, reprise idempotente et journal d'audit sont requis avant une synchronisation réelle.
14. **Protection des ressources** — quotas par domaine, débit limité, reprise sur réseau/batterie adaptés et arrêt immédiat sur révocation ou perte de consentement.
15. **Compatibilité** — version de protocole et capacités doivent être négociées; versions inconnues refusées en mode fermé.

## Fichiers ajoutés

- `OrionFederationProtocol.kt` : identité, invitation, challenge, vérification de preuve, consentement, garde anti-rejeu, horloges vectorielles, résolution des conflits et contrat de canal sécurisé.
- `FederationProtocolTest.kt` : huit tests ciblés.
- `termux-runtime/tests/test_orion_federation.py` : huit tests ciblés.
- `FEDERATION_AND_SYNC.md` : ce document.

## Limites non masquées

- Pas de transport réseau concret (Wi-Fi Direct, LAN, Bluetooth, QUIC/TLS ou relais).
- Pas de protocole cryptographique d'accord de clé de session intégré; l'interface de canal exige un transport externe déjà authentifié et chiffré.
- Les deux signatures du transcript sont vérifiées dans le protocole. L'accord cryptographique de clé de session, la confirmation de canal dans les deux directions, le renouvellement/rotation des clés de session et la révocation en temps réel restent à implémenter dans le transport.
- Pas de découverte automatique, pas de serveur central, pas de synchronisation automatique ni de service en arrière-plan.
- `AndroidOrionPeerTrustStore.kt` raccorde le contrat partagé au `AndroidPortableDataKeyManager` : clés publiques épinglées dans Keystore et liaison appareil/empreinte persistée en préférences privées. Tests d'instrumentation et validation API 33+ restent nécessaires.
- `termux-runtime/orion_federation.py` ajoute l'équivalent Termux, dont un registre public de confiance écrit atomiquement sous `data/security/trusted-peers.json`; clés privées exclues.
- Le moteur de fusion métier pour chaque domaine, le journal de sync durable et la reprise par lots restent à intégrer.
- Les API Android/Termux n'appellent pas encore ce protocole.
- La politique de synchronisation ne transfère aucune donnée à elle seule.

## Validation

- Tests ajoutés : 8 Kotlin CORE + 1 Android instrumenté + 10 Python Termux, **NOT RUN**.
- Compilation Kotlin/Gradle : **NOT RUN**.
- Tests Android instrumentés : **NOT RUN**.
- Transport réel et tests réseau adversariaux : **NOT TESTED**.
- Essais sur Infinix X6725 : **NOT TESTED**.
- Aucun APK généré; PR #12 reste en brouillon et non fusionnée.

Le point 12 est développé au niveau du protocole et des contrats de sécurité. Il ne doit pas être décrit comme une synchronisation multi-appareils opérationnelle tant que les adaptateurs réseau, le Keystore et les dépôts mémoire n'ont pas été raccordés et testés.
