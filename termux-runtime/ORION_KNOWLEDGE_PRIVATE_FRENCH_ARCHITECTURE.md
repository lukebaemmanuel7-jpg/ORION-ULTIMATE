# ORION — KNOWLEDGE, PRIVATE et maîtrise du français

## Objectif
Cette architecture donne à ORION une bibliothèque documentaire locale et portable,
un espace personnel strictement séparé et une maîtrise prioritaire du français.
Ces capacités appartiennent au CORE et restent indépendantes de Qwen.

## Routage des demandes
1. Conversation ordinaire : Qwen local.
2. Calcul simple, déterministe et vérifiable : calcul local.
3. Question de connaissance, scientifique, technique ou spécialisée : Internet prioritaire.
4. Internet indisponible : consulter KNOWLEDGE avant de solliciter Qwen comme moteur de formulation.
5. Sans référence locale, Qwen n'est autorisé en secours que pour une explication élémentaire, courte et stable; la réponse est explicitement marquée comme non vérifiée. Les raisonnements avancés et sujets incertains ne sont pas forcés dans le petit modèle.
6. Qwen hors service : utiliser uniquement une méthode déterministe ou une réponse documentaire directement étayée; sinon annoncer la limite.
7. Sources contradictoires : comparer affirmations, dates, contexte, méthodes et provenance; exposer le désaccord sans fabriquer de consensus.
8. Recherche bornée : un fournisseur, cinq résultats maximum, trois extraits maximum pour la synthèse, délais bornés et arrêt sans boucle de recherche.

Qwen aide à comprendre et formuler les éléments récupérés; il n'est pas l'autorité qui certifie la vérité.

## KNOWLEDGE
Emplacement : data/library/KNOWLEDGE/

Contenu : livres, dictionnaires, encyclopédies, PDF, documents, cours,
références scientifiques, normes, formules, démonstrations, calculs validés,
résultats de recherche avec provenance et ressources de français.

Formats d'archives : PDF, TXT, Markdown, DOCX, ODT, CSV, XLS/XLSX, JSON,
HTML, EPUB et RTF. L'archivage d'un fichier n'implique pas que son texte soit
déjà extrait ou indexé. L'extraction PDF/OCR et l'indexation restent assurées
par les adaptateurs documentaires et doivent être signalées comme disponibles
ou non.

Chaque ressource conserve son nom, son format, sa catégorie, son empreinte
SHA-256, sa taille, sa provenance et ses métadonnées. Les réponses générées
ne deviennent pas automatiquement des connaissances fiables : elles doivent
être qualifiées comme vérifiées, calculées, hypothétiques ou à confirmer.

La bibliothèque est initialisée par le runtime Termux sous data/library; ses dossiers sont créés,
mais aucun livre tiers n'est préinstallé dans cette première intégration. Les ouvrages doivent être
ajoutés depuis des sources légalement réutilisables ou des fichiers fournis par l'utilisateur.

### Bibliothèque de livres hors ligne — couverture minimale

Le CORE initialise également un registre de couverture documentaire pour 30 disciplines :
mathématiques, physique, chimie, biologie, anatomie-physiologie, écologie, astronomie,
géologie, météorologie-climatologie, géographie, histoire, philosophie, sociologie,
psychologie, économie, droit-éducation civique, informatique, algorithmique-programmation,
intelligence artificielle, électronique, télécommunications, génie électrique, génie
mécanique, génie civil, français, anglais, littérature, linguistique, arts-musique et
éducation physique. La cible est d'au moins un véritable livre complet par discipline.

Le gestionnaire accepte les livres PDF et EPUB, vérifie leur signature de format et leur
empreinte SHA-256, enregistre titre, auteur, discipline, source, licence, taille et chemin
local, puis expose les lacunes de couverture dans /status. L'acquisition réseau exige une
approbation explicite, une URL HTTPS dont le domaine figure dans la liste approuvée, une
empreinte SHA-256 attendue et une taille plafonnée. Les redirections sont refusées.

Important : le registre et le mécanisme d'import/téléchargement sont intégrés, mais aucun
livre n'est préinstallé par cette modification. La couverture reste donc incomplète jusqu'à
l'acquisition, au contrôle et à l'indexation effective d'un ouvrage pour chaque discipline.
Un fichier archivé n'est déclaré consultable par recherche locale que lorsque l'adaptateur
d'extraction/indexation correspondant a effectivement traité son contenu.
L'import explicite d'un document archive l'original et indexe les passages extraits lorsque
l'adaptateur le permet. Les fichiers de plus de 12 Mio peuvent être archivés intégralement, mais
l'indexation Termux reste limitée à 12 Mio par import dans cette première intégration. Les calculs
arithmétiques simples sont évalués localement et archivés.

Les résultats Web ne sont jamais enregistrés automatiquement par défaut. Après une recherche, le
CORE compare les empreintes des résultats à KNOWLEDGE et à la mémoire documentaire. Si des extraits
nouveaux et suffisamment pertinents sont détectés, ORION demande l'autorisation avant d'archiver les
sources et un dossier de recherche comprenant la synthèse, les extraits, les URL, les fournisseurs,
les dates disponibles et les empreintes. Un refus ne crée aucun enregistrement. Les propositions
liées à des requêtes personnelles ou sensibles sont écartées. Les dossiers signalent explicitement
qu'ils contiennent des extraits et non les pages Web complètes. Les connaissances tirées d'une
conversation ne sont enregistrées que si l'utilisateur les approuve explicitement; les conversations
brutes ne sont pas aspirées.

La bibliothèque est indépendante de Qwen, du code et des versions d'ORION.
Son export ZIP comprend un manifeste et exclut toujours PRIVATE. Un import de cet export
vérifie le manifeste, les empreintes SHA-256, les chemins et les limites avant de reconstruire
l'index local des documents extractibles. Les formats non extractibles restent archivés et sont
signalés comme non indexés.

## PRIVATE
Emplacement : data/library/PRIVATE/ et domaine mémoire PERSONAL existant.

Contenu possible : profil, préférences, emploi du temps, objectifs, projets,
documents personnels et informations confidentielles.

Toute donnée personnelle persistante doit passer par le chiffrement authentifié
déjà fourni par le service mémoire/keystore. L'écriture de faits personnels exige l'activation
explicite de PRIVATE et une approbation par enregistrement; elle reste désactivée par défaut.
Les documents privés sont stockés en blobs AES-256-GCM, avec une limite actuelle de 32 Mio par
document. La lecture et l'export privé exigent que le trousseau soit déverrouillé.
L'export privé est distinct, contient uniquement les blobs chiffrés et n'est jamais inclus dans
l'export KNOWLEDGE.

Les conversations brutes ne sont pas aspirées automatiquement dans le profil
de communication. Seules des préférences abstraites et autorisées peuvent être
conservées dans PRIVATE.

## Français et adaptation conversationnelle
Le français est la langue de communication prioritaire. ORION doit maîtriser
orthographe, grammaire, conjugaison, syntaxe, vocabulaire, nuances, expressions
familières et formulations indirectes. Il doit produire un français fluide,
correct et naturel.

Il doit aussi apprendre à interpréter le vocabulaire, les abréviations et les
habitudes de formulation de l'utilisateur grâce au contexte, sans exiger une
reformulation inutile. Il adapte longueur, ton et profondeur, sans caricaturer
le langage de l'utilisateur ni reproduire volontairement ses fautes.

La connaissance générale du français réside dans KNOWLEDGE/Languages/French.
Les préférences personnelles de communication résident dans PRIVATE/Communication_Profile.
L'intégration active les consignes françaises dans le prompt et exploite le contexte de session
pour adapter la conversation. Les préférences de communication abstraites peuvent aussi être
sauvegardées dans PRIVATE/Communication_Profile après approbation explicite, uniquement lorsque le
trousseau AES-256-GCM est déverrouillé. Le profil ne conserve ni conversations brutes ni secrets; le
statut indique si un profil persistant chiffré est effectivement présent.

## Portabilité
Les données et les index sont conservés hors du dépôt Git. KNOWLEDGE peut être
exporté avec ses fichiers et manifestes, puis réindexé sur un autre ORION.
PRIVATE est exporté séparément, chiffré et après autorisation explicite.

## Validation et statut honnête
La présence d'un dossier ne prouve pas l'indexation. L'archivage ne prouve pas
l'extraction. L'extraction ne prouve pas la fiabilité du contenu. La disponibilité
du code ne prouve pas que la fonction est activée sur le téléphone.

Les tests unitaires couvrent l'intégrité, les limites, les liens symboliques,
l'export, l'exclusion de PRIVATE et l'obligation de chiffrement. La validation
finale nécessite une exécution sur Termux/Infinix, puis un test hors ligne et
un export/import sur ordinateur.
