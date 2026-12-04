# ORION — raccordement du registre au runtime de synchronisation (2026-12-04)

## Modifications
- Ajout de `termux-runtime/orion_sync_runtime.py`.
- Le runtime construit le registre authentifié au démarrage et exige la vérification de sa chaîne d'audit, de ses MAC et des enregistrements avant de créer le service de réception.
- L'adaptateur `RegistryBackedSyncTrust` impose explicitement le droit `sync:write` avant de résoudre un appareil pour la réception.
- Le handler reçoit donc le registre authentifié, et non un ensemble de clés approuvées en mémoire.
- Toute indisponibilité de la clé d'intégrité, corruption du registre ou absence d'autorisation fait échouer le démarrage ou l'authentification sans mode dégradé.

## Tests ajoutés
`termux-runtime/tests/test_orion_sync_runtime.py` couvre l'intégrité au démarrage, l'autorisation d'écriture, le refus d'un appareil disposant seulement de `sync:read`, la mauvaise clé d'intégrité et le refus de créer un handler après altération.

## Diagnostic CI antérieur
Workflow `47288800905` (SHA `e1e624a`) : échec du lot Python, 27 tests exécutés. Les tests de fédération, inbox et protocole existants ont réussi; les 8 erreurs du nouveau registre provenaient d'une divergence de nom d'attribut (`_verify_admin_approval` contre `_verify_approval`). Correction apportée dans `56d9817`.

Les workflows `47289365443` et `47289305674` ont été annulés par les mises à jour rapprochées. Le workflow `47289393386` sur le commit `7e701dd` doit fournir le prochain résultat complet. Aucune réussite n'est déclarée avant sa conclusion.

## Limites restantes
- Ce runtime raccorde le registre au handler applicatif, mais ne crée pas à lui seul un serveur réseau TLS. Le contexte TLS/mTLS doit encore être fourni et intégré par un serveur réel.
- Les fournisseurs de clés de production et les primitives de signature doivent être injectés par les fournisseurs de plateforme. Aucun faux fournisseur matériel n'est déclaré.
- Le client Android et le client PC ne sont pas encore raccordés à ce runtime Termux.
