# PHASE 2 — Finalisation technique et validation opérationnelle

Date de l'audit : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
PR : #12 — brouillon, ouverte, non fusionnée  
HEAD audité : `b3f563336a780605510d98e2b68b6fe8572d8445`

## 1. Règle de clôture

ORION ne peut être déclaré « opérationnel » que si les critères ci-dessous sont satisfaits par des preuves reproductibles. La présence d'une classe, d'un adaptateur ou d'un test dans le dépôt ne prouve ni sa compilation ni son fonctionnement sur appareil.

Chaque exigence doit porter l'un des états suivants :

- **PASS** : exécution réussie, preuve conservée (commande, résultat, version, environnement).
- **PARTIAL** : une partie seulement est raccordée ou validée.
- **NOT RUN** : test écrit mais pas exécuté.
- **NOT TESTED** : environnement réel indisponible.
- **BLOCKED** : dépendance externe ou accès manquant empêchant l'exécution.
- **NOT IMPLEMENTED** : code fonctionnel absent.

Aucune fonctionnalité ne doit être marquée PASS sur la seule base d'une revue documentaire.

## 2. État constaté au HEAD audité

- PR #12 : ouverte, brouillon, non fusionnée; 233 fichiers modifiés.
- Les trois workflows présents sont le CORE JVM, le runtime Python/Termux et la compilation/tests Android.
- Les trois exécutions associées au HEAD (`46292303871`, `46292303919`, `46292303891`) sont terminées en échec, mais leurs jobs retournent `steps=[]`. Aucune commande de compilation ou de test n'est donc démontrée comme ayant démarré. Ce résultat ne permet pas de conclure à une erreur du code.
- La relance des workflows n'est pas incluse dans cette phase tant que la contrainte de quota/facturation GitHub Actions n'est pas levée.
- Aucun build Gradle/NDK complet, aucun APK, aucune validation Infinix X6725 et aucun test Termux sur le téléphone ne sont attestés.
- Les suites de tests ajoutées dans le dépôt restent NOT RUN tant qu'un rapport d'exécution ne le prouve pas.

## 3. Lot A — Point 6 : mémoire universelle, index et cycle de vie

### Travail à terminer
1. Raccorder l'index de recherche persistant aux dépôts Android et Termux, sans en faire la source de vérité.
2. Vérifier la cohérence de génération/empreinte entre l'index et le dépôt; reconstruire automatiquement un index absent, corrompu ou périmé.
3. Implémenter le graphe de relations avec persistance transactionnelle, validation des extrémités et suppression des arêtes orphelines.
4. Raccorder le planificateur de rétention à une interface de prévisualisation, une approbation explicite et une relecture des données juste avant toute suppression.
5. Terminer la migration des anciennes mémoires par lots reprenables, rapport d'erreurs, détection des doublons et absence d'écrasement implicite.
6. Vérifier la portabilité de la même structure `data/` entre Android et Termux, y compris les versions de schéma et les migrations ascendantes/descendantes.

### Critères d'acceptation
- Une mémoire reste retrouvable si l'index est supprimé; sa reconstruction ne perd aucune donnée.
- Une corruption d'index déclenche une reconstruction ou un état dégradé explicite, jamais une réponse « mémoire vide » trompeuse.
- Aucune suppression de mémoire personnelle n'est automatique; liste exacte, confirmation, revalidation et audit obligatoires.
- Les migrations sont idempotentes, interrompables et reprenables.
- Tests unitaires, tests de concurrence, corruption, migration et tests croisés Android/Termux exécutés.

État actuel : **PARTIAL**. Le dépôt contient des politiques de graphe/rétention, un index JVM reconstructible et des dépôts portables; le raccordement complet des politiques aux dépôts et au cycle utilisateur doit être démontré. Exécution des tests : **NOT RUN**.

## 4. Lot B — Point 8 : recherche Web et acquisition de connaissances

### Travail à terminer
1. Conserver la recherche fournisseur séparée de la récupération de pages; ne jamais traiter une URL de résultat comme une destination sûre par défaut.
2. Si un récupérateur de pages est ajouté, imposer résolution DNS et validation de toutes les adresses juste avant connexion, connexion à l'adresse validée tout en conservant le SNI/Host TLS, vérification du certificat, absence de redirection automatique et revalidation de chaque redirection.
3. Bloquer les plages privées, locales, réservées, de transition et les changements DNS entre validation et connexion (DNS rebinding).
4. Borner taille transférée et décompressée, durée, nombre de redirections, types MIME, encodage, profondeur HTML et ressources CPU.
5. Nettoyer le HTML sans exécuter scripts, styles actifs, formulaires, contenus embarqués ou téléchargements.
6. Normaliser les dates de publication avec conservation de la date brute et de la provenance; ne pas confondre date de collecte et date de publication.
7. Raccorder le classement, la fraîcheur, la provenance et la déduplication au dialogue, avec indication claire des sources insuffisantes ou contradictoires.
8. Sauvegarder uniquement après sélection explicite, sauf réglage d'auto-sauvegarde explicitement activé et révocable.

### Critères d'acceptation
- Tests SSRF couvrant IPv4/IPv6, DNS rebinding, IP multiples, redirections, ports, identifiants URL, certificats et timeouts.
- Le transport prouve que l'adresse réellement connectée est celle qui a été validée.
- Aucun contenu Web n'est exécuté.
- Les résultats périmés, contradictoires ou insuffisants sont signalés; aucune date n'est inventée.
- Les tests utilisent des serveurs de test contrôlés et n'effectuent pas de balayage de réseaux tiers.

État actuel : **PARTIAL**. Recherche et classement des résultats, validation de liens et garde-fous de résolution existent; la récupération sûre de pages n'est pas raccordée. Ne pas la simuler avec un simple contrôle DNS avant une requête HTTP ordinaire.

## 5. Lot C — Point 9 : documents, PDF et OCR

### Travail à terminer
1. Configurer un adaptateur PDF Android réel et vérifier les limites mémoire/temps sur gros documents.
2. Configurer l'OCR local optionnel, avec téléchargement/présence du modèle contrôlés et état « indisponible » explicite.
3. Raccorder les URI SAF avec permissions persistantes, contrôle des types réels, fichiers modifiés pendant lecture et erreurs d'accès.
4. Ajouter tests de DOCX/ODT/PDF malformés, ZIP bomb, XML hostile, fichiers binaires, encodages invalides, documents vides et limites de taille/pages.
5. Vérifier aperçu, sélection granulaire de chunks, empreintes, doublons, reprise et sauvegarde explicite dans la mémoire DOCUMENT.
6. Vérifier la parité des formats et limites entre Android et Termux; les adaptateurs non disponibles doivent être déclarés, pas prétendus actifs.

### Critères d'acceptation
- Un PDF texte et un PDF scanné sont testés séparément.
- OCR désactivé par défaut, activable par l'utilisateur, exécuté localement et borné.
- Seuls les chunks choisis sont mémorisés; aucune ingestion silencieuse.
- Import interrompu ou fichier remplacé pendant lecture ne publie pas de contenu partiel.
- Tests Android instrumentés et tests Termux réels exécutés.

État actuel : **PARTIAL**. Pipeline multi-format et interfaces d'adaptateurs présents; PDFBox/OCR et validation réelle restent à configurer/tester.

## 6. Lot D — Point 11 : compétences et automatisations

### Travail à terminer
1. Vérifier toutes les compétences Android et Termux avec la même matrice de capacités, permissions et risques.
2. Compléter les adaptateurs Android concrets et leurs demandes de permission au moment opportun.
3. Vérifier la persistance des règles, la reprise après redémarrage, les contraintes batterie et l'annulation.
4. Clarifier les garanties de périodicité : WorkManager est différé et approximatif; Termux ne doit pas prétendre exécuter une routine si l'hôte ne déclenche pas le planificateur.
5. Ajouter un déclencheur Termux explicite, opt-in, documenté et désinstallable si le système choisi le permet; aucun daemon caché.
6. Vérifier que révocation d'un grant, expiration ou changement de politique bloque une tâche déjà planifiée juste avant son effet.
7. Vérifier historique borné, export, absence de secrets dans les journaux et reprise après arrêt.

### Critères d'acceptation
- Aucun effet externe sans autorisation explicite et confirmation quand requise.
- Les routines par défaut restent limitées aux diagnostics locaux en lecture seule.
- Les permissions sont recontrôlées au moment de l'exécution, pas uniquement à la création.
- Tests de redémarrage, doublons, exécution concurrente, révocation, expiration et batterie faible exécutés sur Android et Termux.

État actuel : **PARTIAL**. Compétences typées, autorisations, audit et Worker Android existent; l'ordonnanceur/hôte Termux périodique et plusieurs adaptateurs concrets restent à valider.

## 7. Lot E — Point 12 : fédération réelle Android ↔ Termux

### Travail à terminer
1. Définir et implémenter un transport pair-à-pair authentifié, sans serveur central obligatoire.
2. Ajouter un véritable accord de clé éphémère avec confirmation de clé de session et chiffrement AEAD; les signatures d'appairage seules ne chiffrent pas le transport.
3. Vérifier identité, empreinte épinglée, révocation, expiration du consentement et anti-rejeu à chaque session et lot.
4. Implémenter découverte locale facultative et appairage par QR/code ou canal indépendant, avec approbation bilatérale.
5. Synchroniser par domaine et lots bornés; les suppressions doivent rester désactivées sauf consentement distinct.
6. Implémenter reprise après interruption, accusés de réception, intégrité, quotas, backpressure et nettoyage des sessions.
7. Résoudre les conflits par horloges/version et arbitrage explicite; ne jamais écraser silencieusement une version divergente.
8. Produire un journal d'audit expurgé et des diagnostics réseau sans données personnelles.

### Critères d'acceptation
- Tests cryptographiques interopérables Kotlin/Python avec vecteurs fixes.
- Tests de réseau hostile : pair non approuvé, clé changée, rejeu, message tronqué, ordre inversé, perte réseau, reprise, quota dépassé et révocation pendant transfert.
- Transfert réel d'un corpus de test entre Android et Termux, avec vérification d'empreintes et comparaison avant/après.
- Aucune synchronisation de suppression par défaut.

État actuel : **PARTIAL / NOT IMPLEMENTED pour le transport réel**. Le protocole et les magasins de confiance existent; ils ne constituent pas encore une synchronisation opérationnelle.

## 8. Lot F — Point 13 : expérience Termux complète

### Travail à terminer
1. Tester la façade et le lanceur sur l'installation Termux réellement utilisée; confirmer chemins, droits, dépendances et stockage.
2. Vérifier le contrat HTTP du serveur Qwen local (health, génération, timeouts, limites, arrêt/redémarrage, erreurs, endpoint réellement lié à loopback).
3. Raccorder le pont opt-in de `brain.py` dans une copie de travail du serveur historique et tester le retour arrière; ne jamais remplacer ses bases existantes.
4. Installer et tester Termux:API pour STT/TTS, avec consentement explicite et fonctionnement si l'extension n'est pas installée.
5. Tester Termux:Widget et le raccourci; le script d'installation doit rester une action explicite de l'utilisateur.
6. Configurer les adaptateurs PDF/OCR disponibles et l'ordonnanceur opt-in; documenter les limitations Android/Doze.
7. Réaliser une migration contrôlée des anciennes bases avec export préalable, plan, simulation, approbation et rapport.
8. Vérifier le partage de `ORION_DATA_ROOT` entre CLI, widget et pont historique.

### Critères d'acceptation
- Parcours complet conversation → mémoire → recherche Web → document → traduction → compétence → voix, avec et sans réseau.
- Le modèle Qwen n'est chargé que lorsque demandé et selon les ressources disponibles.
- Une absence de dépendance facultative ne bloque pas le démarrage de base.
- Aucun service caché, microphone permanent ou migration destructive.
- Essai sur le téléphone cible avec journaux expurgés.

État actuel : **PARTIAL / DEVICE NOT TESTED**.

## 9. Lot G — Point 14 : intégration, qualité et livraison

### Travail à terminer
1. Diagnostiquer l'échec GitHub Actions avant les étapes; récupérer les logs d'exécution ou utiliser un runner autorisé et disponible. Ne pas interpréter `steps=[]` comme une erreur de compilation.
2. Exécuter séparément : audit statique, tests Python, tests Kotlin/JVM, tests Android unitaires, compilation Kotlin Android, compilation NDK, tests instrumentés.
3. Ajouter les tests d'intégration manquants pour SAF/ZIP, Keystore, WorkManager, voix, modèle natif et fédération.
4. Corriger chaque échec observé, puis relancer les tests concernés et la suite complète.
5. Effectuer un build de diagnostic APK seulement après accord explicite de livraison; ne pas publier ni installer automatiquement.
6. Tester sur Infinix X6725 / Android 15 / ARM64 / UMS9230E, avec mesure RAM, stockage, température, batterie, réseau et stabilité.
7. Vérifier installation propre, mise à niveau, redémarrage, permissions révoquées, manque d'espace, réseau absent, corruption de données et restauration.
8. Produire une matrice de fonctionnalités PASS/PARTIAL/BLOCKED/NOT TESTED, les empreintes des artefacts, les journaux de tests et une procédure de retour arrière.
9. Garder PR #12 en brouillon jusqu'à réussite des portes de validation; ne pas fusionner sur la base d'un simple audit statique.

### Critères de sortie de Phase 2
- Tous les tests automatisés applicables passent et leur rapport est conservé.
- Compilation Android/Kotlin/NDK réussie sur une chaîne d'outils reproductible.
- Test de bout en bout sur le téléphone cible réussi.
- Les fonctionnalités non testables sont clairement désactivées ou signalées comme indisponibles, sans promesse trompeuse.
- Aucun défaut bloquant de sécurité, perte de données, crash ou blocage de l'interface.
- Sauvegarde/restauration et retour arrière validés.
- Validation humaine finale avant fusion ou livraison.

État actuel : **BLOCKED pour l'exécution CI observée; NOT TESTED sur appareil**.

## 10. Ordre d'exécution recommandé

1. Restaurer un environnement de validation fiable sans consommer un quota non autorisé.
2. Exécuter l'audit statique et toutes les suites locales possibles; corriger les défauts réels.
3. Terminer les raccordements du point 6 (mémoire) et du point 9 (documents), car ils alimentent les parcours conversationnels.
4. Terminer le point 8 dans ses limites réseau sûres; ne pas ajouter de fetcher non épinglé.
5. Finaliser le point 11 et le déclenchement Termux opt-in.
6. Implémenter le transport du point 12 seulement après accord de clé et tests cryptographiques interopérables.
7. Valider le point 13 sur une installation Termux réelle.
8. Exécuter la matrice Android/NDK et le parcours Infinix du point 14.
9. Réviser les preuves, puis demander une décision humaine de fusion/livraison.

## 11. Interdictions de clôture

- Ne pas déclarer « 100 % opérationnel » sans validation physique Android et Termux.
- Ne pas confondre test ajouté, test compilé et test exécuté.
- Ne pas installer, modifier, migrer ou supprimer des données sur l'appareil de l'utilisateur sans son accord explicite.
- Ne pas activer de microphone permanent, de daemon caché, de synchronisation de suppressions ou d'exécution arbitraire de commandes.
- Ne pas écraser les projets sources, les bases historiques, les modèles GGUF ou les sauvegardes.
- Ne pas générer, publier ou installer un APK sans demande explicite.
