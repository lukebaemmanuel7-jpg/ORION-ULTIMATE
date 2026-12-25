# Index des anciennes preuves — périmètre et limites

Ce document évite de réutiliser par erreur des résultats d'anciens workspaces comme validation du candidat actuel.

| Fichier | Ce qu'il prouve réellement | Ce qu'il ne prouve pas |
|---|---|---|
| `TEST_EVIDENCE_REPORT.md` | Une ancienne exécution du workspace Web/React/PWA datée du 19 décembre 2026; le tableau annonce 71 tests. | Le candidat actuel, Android/Kotlin, Termux réel, APK ou ORION SERVER. Aucun SHA testé n'est indiqué. |
| `vitest-output.txt` | Une autre exécution historique affichant 15 fichiers et 121 tests. | Il ne correspond pas au tableau 71 tests du rapport précédent; aucun SHA de commit n'est indiqué. Ne pas fusionner ces deux chiffres. |
| `termux-bridge-unittest.txt` | Une exécution historique de 10 tests du bridge HTTP. | Les modules V3/V10 récents, le commit candidat actuel ou l'appareil Infinix; SHA non consigné. |
| `termux-lifecycle-e2e.txt` | Des scripts d'installation, démarrage, mise à jour, récupération et désinstallation exécutés dans un environnement temporaire Linux x86_64 (`/tmp/tmp...`), Python 3.11.2. | Un vrai appareil Android/Termux : le journal indique explicitement l'absence d'informations Android, de Termux:API et de llama-server. Ce n'est pas un E2E Infinix. |
| `termux-widget-smoketest.txt` | Un smoke test de scripts et raccourcis dans un répertoire temporaire Linux. | L'ajout réel du widget à l'écran Android, le runtime sur l'Infinix ou une validation matérielle. |
| `ORION_SERVER/VALIDATION.md` sur `orion-server-foundation` | Les preuves V1 historiques et V2 Termux spécifiques au serveur, avec commits identifiés. | La validation produit V1–V10 ou l'intégration APK/serveur complète. |

## Règle de conservation

- Ces fichiers restent conservés comme archives; ne pas les réécrire pour leur faire représenter une exécution plus récente.
- Une preuve future doit enregistrer le SHA exact, la branche, l'environnement, la commande, le code de sortie, le nombre de tests et les limites observées.
- Les essais Linux simulés, les tests Python Termux et les tests sur l'appareil Infinix sont trois catégories distinctes.
- La matrice active est `ORION_V1_V10_VALIDATION_MATRIX.md`; elle référence les preuves récentes et les portes de sortie encore ouvertes.
