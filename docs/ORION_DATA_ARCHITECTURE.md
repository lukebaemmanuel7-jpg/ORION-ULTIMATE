# ORION DATA — Architecture de la mémoire indépendante

Statut : fondation approuvée, implémentation progressive sur une branche dédiée.

## Objectif

Séparer l'application (interface, moteurs et logique) des données durables de l'utilisateur. La mémoire, les connaissances, les documents, les conversations, les dictionnaires et les paramètres doivent survivre aux mises à jour et pouvoir être exportés puis restaurés sur un autre téléphone.

## Contraintes non négociables

1. Ne jamais supprimer ni migrer destructivement les données existantes pendant une mise à jour.
2. Toute migration doit être versionnée, transactionnelle, vérifiée et réversible autant que possible.
3. Les fichiers originaux restent la source de vérité; les index et caches sont reconstructibles.
4. La restauration fusionne par défaut et ne remplace rien sans confirmation explicite.
5. Une sauvegarde est validée par manifeste, tailles et empreintes SHA-256 avant restauration.
6. Le fonctionnement local ne dépend pas d'Internet.
7. Le dossier de données ne contient ni APK ni code exécutable.
8. Les données sensibles restent protégées; aucune clé secrète ne doit être incluse en clair dans l'archive.

## Architecture de stockage proposée

ORION_DATA/
- system/ : configuration exportable non secrète, préférences, version du schéma
- memory/ : souvenirs et faits personnels structurés
- conversations/ : historiques sélectionnés et résumés
- knowledge/ : articles, fiches et recherches sauvegardées par domaine
- dictionaries/ : lexiques, synonymes et ressources linguistiques
- documents/ : documents importés et textes extraits
- models/ : modèles locaux optionnels, avec métadonnées et licences
- voice/ : préférences vocales et ressources téléchargées compatibles
- tasks/ : tâches et rappels exportables
- indexes/ : index de recherche régénérables
- backups/ : manifestes et sauvegardes
- logs/ : journaux techniques expurgés de secrets

Les noms de dossiers internes sont stables et indépendants de la langue de l'interface. Chaque élément possède un identifiant, une catégorie, une date, une source, un type MIME et une empreinte.

## Accès Android

Le dossier maître sera choisi par l'utilisateur avec le Storage Access Framework (SAF), puis son accès sera conservé avec une permission URI persistante. ORION doit détecter un accès révoqué et proposer de reconnecter le dossier. Un espace privé temporaire peut servir aux bases SQLite, caches et opérations atomiques; les fichiers durables et les archives exportées restent dans le dossier choisi.

Ne pas supposer qu'un chemin absolu est disponible pour un URI SAF. Les lectures/écritures doivent passer par ContentResolver/DocumentFile. Les index locaux sont reconstructibles depuis les fichiers maîtres.

## Chiffrement et portabilité

La mémoire actuelle utilise une clé Android Keystore non exportable. Cette clé ne peut pas être transférée telle quelle sur un autre téléphone. La migration devra donc:
- conserver le chiffrement local actuel pendant la transition;
- concevoir un format de sauvegarde portable chiffré avec une clé dérivée d'une phrase secrète choisie par l'utilisateur;
- ne jamais inclure la phrase secrète dans la sauvegarde;
- vérifier l'intégrité et demander la phrase secrète à la restauration;
- proposer une exportation non chiffrée uniquement après avertissement explicite.

Une restauration sur un nouveau téléphone doit créer une nouvelle clé locale Keystore après déchiffrement, puis ré-enregistrer les données localement.

## Format de sauvegarde

Archive ZIP versionnée avec:
- manifest.json (version, date, identifiant d'archive, catégories, tailles, SHA-256, versions de schéma)
- payload/ (fichiers et exports de base de données)
- README_RESTAURATION.txt

La sauvegarde doit être créée dans un fichier temporaire, fermée, vérifiée, puis renommée. Une interruption ne doit jamais remplacer la dernière sauvegarde valide.

## Phases d'implémentation

### Phase 1 — Inventaire et socle
- Cartographier LocalMemoryStore, DocumentStore, GgufModelStore, préférences et tâches.
- Définir les catégories et identifiants stables.
- Ajouter le gestionnaire de dossier SAF et le manifeste de données.
- Ne pas déplacer les données existantes avant la validation du socle.

### Phase 2 — Migration non destructive
- Copier les données existantes vers ORION_DATA.
- Vérifier nombre d'enregistrements, tailles et empreintes.
- Conserver l'ancienne source jusqu'à validation et période de sécurité.
- Ajouter un rollback.

### Phase 3 — Gestionnaire de connaissances
- Enregistrer les recherches et réponses avec leur source et date.
- Catégoriser, dédupliquer et indexer.
- Permettre consultation, renommage, suppression et recherche.

### Phase 4 — Import/export et restauration
- Export complet et sélectif.
- Archive ZIP versionnée, intégrité SHA-256.
- Chiffrement portable par phrase secrète.
- Fusion sans écrasement par défaut.

### Phase 5 — Lecteur et index
- Lire les formats pris en charge et extraire le texte.
- Recréer les index hors ligne.
- Afficher les documents sources utilisés dans les réponses.

### Phase 6 — Validation
- Tests unitaires et instrumentation.
- Test de mise à jour sans perte.
- Test de restauration sur installation propre.
- Test de migration avec stockage insuffisant et interruption.
- Test hors ligne et test de stabilité sur le téléphone cible.

## Point de vigilance connu

La base LocalMemoryStore est actuellement chiffrée avec Android Keystore. Une simple copie du fichier SQLite ne suffit donc pas pour migrer la mémoire vers un autre appareil. La sauvegarde portable doit passer par une exportation contrôlée et un chiffrement dédié, sans réutiliser la clé Keystore comme si elle était transférable.
