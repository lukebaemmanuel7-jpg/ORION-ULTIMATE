# Audit de réutilisation externe — Android / Termux

Date : 2026-12-26

Branche de travail : `integration/external-android-termux-review-20261226`
Base : `repair/orion-v10-memory-consent-hardening-20261226`
Commit de base : `99d356be196ce796035e6d49cffaef5fb69f2546`

## Décision

Aucun code tiers n'est copié dans ORION à ce stade. Une licence permissive autorise certaines formes de réutilisation, mais ne prouve ni la compatibilité Android/Termux, ni l'absence de dépendances incompatibles, ni l'adéquation avec CORE et les contrats de sécurité d'ORION. Les composants ne seront intégrés au cœur qu'après examen du code exact, de ses dépendances, de ses tests et de ses frontières de plateforme.

Cette branche sert de zone d'étude isolée. Elle ne modifie pas `main` ni la branche de réparation de base.

## Projets examinés

| Projet | Licence observée | Compatibilité Android / Termux | Décision |
|---|---|---|---|
| PersonalClaw / PersonalClaw | MIT | Son `pyproject.toml` impose `Python >=3.12,<3.14`, alors que l'environnement Termux ORION connu est en Python 3.14.10 : incompatibilité directe avec l'interpréteur actuel. L'application Android décrite est un compagnon qui ouvre le gateway, pas une preuve que le gateway fonctionne sous Termux. Projet pré-1.0 avec changements cassants annoncés. | Pas d'intégration runtime dans l'environnement actuel. Étudier seulement des modules indépendants après portage ciblé et tests sur une version Python compatible ; conserver l'avis MIT. |
| zhayujie / CowAgent | MIT | Le README annonce un usage téléphone/Android, mais l'installation source documentée vise Linux/macOS ou Docker. Le manifeste Python annonce `>=3.7`, tandis que les dépendances tirent de nombreux SDK/canaux et bibliothèques natives ou spécifiques à des plateformes. Le serveur complet sous Termux n'est pas démontré. | Candidat prioritaire pour un prototype isolé, mais aucun module n'est encore certifié Termux. Auditer les dépendances et tester les sous-ensembles avant toute reprise ; conserver l'avis MIT. |
| OpenSarthi / opensarthi | Apache-2.0 | L'application Android repose sur Capacitor + Chaquopy et embarque Python dans l'APK ; la construction requiert Node/pnpm, Android SDK et JDK. Le runtime dépend aussi de composants tels que PyAudio, FasterWhisper, SentenceTransformers et Playwright, avec une sélection conditionnelle spécifique à Android. Ce n'est pas une preuve de compatibilité du runtime sous Termux. | Garder les interfaces et idées Android en référence. Toute reprise doit conserver les notices Apache-2.0, séparer les dépendances desktop/Android et être testée dans l'environnement visé. |
| mimir-foundation / mimir | Licence non établie dans les fichiers examinés | Le README décrit un déploiement Docker Compose, avec ChromaDB, SQLite FTS5, RAG et graphe de connaissances. Le fonctionnement direct sous Termux n'est pas établi. | Pas de copie de code sans licence explicite. Les idées d'indexation et de récupération peuvent être étudiées indépendamment. |
| csornyei / mimir (candidat alternatif) | Licence non établie dans les fichiers examinés | Le README décrit une pile locale RAG/MCP et un serveur d'inférence compatible OpenAI ; compatibilité Termux non vérifiée. | Ne pas copier sans identifier la licence et auditer les dépendances. |
| Mayros / voice-assistant | Dépôt exact non identifié | Aucun dépôt fiable correspondant exactement à « Mayros » n'a été identifié dans la recherche effectuée. | Aucun code ni documentation attribués à ce nom ne sont repris. Réévaluer lorsque le dépôt exact sera connu. |

## Conditions de reprise

1. Vérifier la licence du dépôt et les licences des dépendances/fichiers concernés.
2. Conserver les avis de copyright, les fichiers LICENSE/NOTICE requis et l'attribution.
3. Vérifier la compatibilité avec Python/Android/Termux réellement ciblés par ORION ; ne pas déduire la compatibilité d'une simple mention « Android ».
4. Isoler les adaptateurs spécifiques à Android, Linux, desktop, Docker ou Chaquopy derrière les interfaces de plateforme d'ORION.
5. Préserver les contrats CORE, la validation des sorties, les permissions, le consentement mémoire et les contrôles de sécurité.
6. Exécuter les tests ciblés et les contrôles locaux avant toute proposition d'intégration.
7. Ne pas lancer GitHub Actions ni compiler l'APK dans le cadre de cet audit.

## Références des projets

- https://github.com/PersonalClaw/PersonalClaw
- https://github.com/zhayujie/CowAgent
- https://github.com/OpenSarthi/opensarthi
- https://github.com/mimir-foundation/mimir
- https://github.com/csornyei/mimir

## État

- Branche d'étude créée depuis la branche de réparation V10.
- Aucun fichier tiers source copié.
- Compatibilité PersonalClaw avec le Python Termux actuel explicitement écartée : le projet refuse Python 3.14 selon son propre manifeste.
- Aucun changement appliqué à `main` ou à la branche de réparation.
- Prochaine étape : analyser module par module les candidats MIT/Apache qui ont une chance réelle de fonctionner sous Android/Termux ; laisser en quarantaine les éléments non compatibles ou dont la licence n'est pas établie.
