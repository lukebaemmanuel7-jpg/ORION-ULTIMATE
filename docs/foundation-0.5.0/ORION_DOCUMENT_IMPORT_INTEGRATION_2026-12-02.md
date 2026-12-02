# ORION — intégration de l'import documentaire dans le CORE DATA

Date : 2026-12-02  
Branche : `audit/foundation-0.5.0-integration-status-20261201`  
HEAD vérifié après intégration : `6dfae5ca8ba755c1e5eea7c01d82cb03c17883fc`

## Fonctionnalité raccordée

L'écran MODULES expose désormais une action réelle d'importation documentaire Android via le sélecteur système `ACTION_OPEN_DOCUMENT`.

Formats explicitement proposés :
- texte brut ;
- Markdown ;
- CSV ;
- JSON ;
- XML.

Le flux :
1. l'utilisateur choisit volontairement un document ;
2. ORION lit le contenu hors du thread UI ;
3. le texte est validé comme UTF-8 strict ;
4. les octets sont limités à 256 Kio et le texte stocké à 24 000 caractères ;
5. les caractères NUL sont supprimés ;
6. le contenu est enregistré dans la base de connaissances commune via `OrionFileDataStore.learn` ;
7. la recherche locale existante peut ensuite retrouver ces connaissances et le CORE peut les transmettre au modèle.

Le contenu est enregistré localement dans le DATA privé de l'application, sous `data/knowledge/knowledge.tsv`. Ce changement ne rend pas encore le DATA exportable ni accessible à Termux.

## Sécurité et limites

- Aucun accès global au stockage n'est demandé : l'utilisateur sélectionne le fichier avec le sélecteur Android.
- Les documents dépassant 256 Kio sont rejetés.
- Les encodages UTF-8 invalides sont rejetés au lieu d'être silencieusement corrompus.
- Les documents vides sont rejetés.
- Seul le texte est pris en charge. PDF, DOCX, XLSX, PPTX, OCR et extraction d'images ne sont pas implémentés par cette intégration.
- Le contenu importé est une source de connaissance, pas une instruction système.
- Aucun document n'est importé automatiquement sans action de l'utilisateur.

## Tests et validation

- Compilation/exécution Kotlin isolée de la politique de décodage : **PASS**.
- Vérifications exécutées : texte français UTF-8, retrait NUL, rejet du vide, rejet UTF-8 malformé, limite octets, limite caractères.
- Cinq tests JUnit ajoutés dans `OrionTextDocumentPolicyTest` : **NOT RUN** (Gradle/Wrapper absents).
- Compilation complète Android/APK : **BLOCKED** (quota/environnement).
- Sélecteur Android et import réel sur Infinix X6725 : **NOT TESTED**.
- La fonctionnalité est codée et raccordée à l'interface source, mais pas encore validée sur appareil.

## Autres corrections de cohérence UI

- L'écran Intelligence indique maintenant que la passerelle Qwen/Termux est configurée sur `localhost:8080`, et que le serveur Termux doit être démarré pour répondre.
- L'écran Modules indique correctement que le fournisseur de recherche existant est Wikipédia FR, et qu'il ne s'agit pas encore d'une recherche Web exhaustive.

## Commits

- `cb2d2f21acc6592666482216f44a692ea4956077` — import documentaire dans l'interface et DATA.
- `332f7738a0e64c145664359588f974d8497812ed` — validation UTF-8 stricte et description fidèle du moteur de recherche.
- `aa8c213f6f83d0f4e01800c3fcca2eb1140bd586` — politique de décodage et de limites.
- `4dbfc2537374ee625cae1b57bbfa716fe9b8debf` — cinq tests JUnit.
- `6dfae5ca8ba755c1e5eea7c01d82cb03c17883fc` — raccordement de la politique commune au sélecteur Android.

Le HEAD de la branche a été relu et correspond au dernier commit ci-dessus. La branche `main` n'a pas été modifiée.

## État global

Cette étape ajoute une capacité utilisateur concrète au pipeline commun ORION → DATA → recherche locale → CORE → modèle. Elle ne prétend pas achever l'import universel de documents ni l'intégration complète de toutes les capacités de ChatGPT.
