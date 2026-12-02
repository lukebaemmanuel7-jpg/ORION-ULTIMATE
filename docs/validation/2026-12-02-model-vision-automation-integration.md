# ORION — intégrations modèles, documents, vision et automatisations

Date : 2026-12-02
Branche : `integration/orion-foundation-capabilities-20261202`

## Réalisations de cette série

### Sélection des modèles IA
- Ajout d'un fournisseur distant compatible API OpenAI, avec endpoint HTTPS validé, délais réseau bornés, redirections HTTP désactivées et réponse limitée à 1 Mio.
- Ajout d'une configuration explicite dans l'interface : endpoint, nom de modèle, clé et consentement utilisateur.
- La clé API est chiffrée par AES-GCM via Android Keystore avec contexte dédié ; elle n'est pas conservée en clair dans les préférences.
- Le routeur reste local-first : Termux/Qwen est prioritaire ; le fournisseur distant n'est candidat que si la connexion réseau est disponible et le consentement enregistré.
- Le pont Termux est désormais strictement limité à localhost/127.0.0.1/::1 sur le port 8080 ; les redirections sont refusées et les corps de réponse bornés.
- Sauvegarde Android automatique désactivée pour éviter la copie de secrets chiffrés liés à une clé Keystore propre à l'installation. La sauvegarde ORION manuelle reste le mécanisme de migration.

### Web et traçabilité
- Extraction bornée de propositions candidates avec extrait exact, titre et URL d'origine.
- Les candidats ne sont pas présentés comme des faits vérifiés : l'évaluation sémantique source-par-source reste requise.
- Rejet des URL avec identifiants intégrés dans le moteur de recherche.

### PDF, OCR et images
- Import PDF raccordé à Android PdfRenderer et ML Kit Text Recognition, page par page, maximum 24 pages et 100 000 caractères extraits.
- Import JPEG/PNG/WebP raccordé à l'OCR et à l'étiquetage d'image ML Kit local.
- Les modèles ML Kit sont intégrés à l'application (pas de téléchargement de modèle à la première utilisation). Le modèle OCR intégré est le modèle Latin.
- Les images originales ne sont pas conservées dans la base documentaire : le texte OCR et les étiquettes probables sont enregistrés.
- Les étiquettes visuelles sont des prédictions, pas une identification certaine ni une compréhension générale de scènes.

### Analyse de données
- Ajout de `OrionCsvDataAnalyzer` : détection du séparateur, parsing des champs cités, aperçu, comptage des valeurs, min/max/moyenne des colonnes numériques.
- Bornes : 2 Mio de texte, 5 000 lignes, 100 colonnes, 10 000 caractères par cellule.
- Analyse ajoutée automatiquement au contenu documentaire lors de l'import d'un CSV.

### Automatisations
- Ajout de rappels locaux ponctuels : création explicite, persistance, annulation du rappel le plus proche et restauration après redémarrage ou mise à jour.
- Les rappels utilisent AlarmManager et les notifications Android ; la précision reste soumise aux politiques d'économie d'énergie et à l'autorisation de notification.
- Aucun microphone permanent, polling permanent, ni action système autonome n'est ajouté.
- Les automatisations récurrentes, déclencheurs conditionnels et exécution de tâches multi-étapes ne sont pas encore implémentés.

## Tests ajoutés
- Politique d'URL locale et distante.
- Basculement routeur local vers distant uniquement lorsque le réseau est disponible.
- Extraction Web candidate, traçabilité et bornes.
- Analyse CSV : séparateur, champs cités, statistiques et entrées malformées.
- Les tests Android/ML Kit, PDF renderer, AlarmManager et tests Kotlin/JUnit n'ont pas été exécutés ici.

## Limites encore bloquantes
- Synchronisation Android–Termux–PC : le dépôt contient un gestionnaire de réception Python signé/stagé, mais aucun transport complet Android/PC raccordé ni gestion de confiance/rotation de clés validée de bout en bout. La synchronisation complète reste NON TERMINÉE.
- Vision : OCR et étiquetage d'images sont présents ; pas encore de compréhension visuelle conversationnelle avancée, de détection d'objets localisée ou de raisonnement visuel multi-images.
- Web : extraction candidate ajoutée, mais pas encore de vérification sémantique automatique indépendante de chaque affirmation.
- 64 capacités : les intégrations précédentes restent à compléter et à tester individuellement ; ce rapport ne change pas leur statut de validation.
- Interface, permissions et sécurité : les contrôles source sont renforcés, mais un audit Android complet et des essais d'interface/permissions sur l'Infinix X6725 restent indispensables.
- Modèles : un seul adaptateur local Termux est configuré par défaut ; le fournisseur distant doit être configuré explicitement par l'utilisateur. Aucun modèle distant n'est fourni par défaut.
- La compilation APK, les tests Gradle/JUnit, les tests Python complets et les essais sur appareil ne sont pas disponibles dans ce cycle. Aucun PASS de compilation ou de validation sur téléphone n'est revendiqué.

## Décision
Ces changements constituent des intégrations source réelles, mais pas une livraison finale validée. Ne pas fusionner dans `main` avant compilation, tests, audit de sécurité et validation sur appareil.
