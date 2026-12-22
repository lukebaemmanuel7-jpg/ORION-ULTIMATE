# PHASE 2 — Finalisation technique et validation opérationnelle

Date de cadrage : 29 novembre 2026  
Branche de travail : `architecture/adaptive-multiplatform-core-v2`  
PR : #12 — brouillon, non fusionnée

## 1. Objectif et règle de vérité

Cette phase transforme les contrats et modules déjà ajoutés en fonctions réellement raccordées, testées et utilisables. Elle ne peut être déclarée terminée sur la seule présence de fichiers ou de tests.

**Définition de « opérationnel » :** une fonction est opérationnelle uniquement si son chemin utilisateur est raccordé de bout en bout, ses erreurs et interruptions sont gérées, les permissions sont explicites, les données sont préservées, les tests automatisés passent, et le scénario réel correspondant a été exécuté sur l'environnement cible.

Il n'existe pas de garantie honnête de « 100 % sans défaut ». Le critère de sortie est un ensemble de portes vérifiables, avec chaque élément marqué PASS, BLOCKED ou NOT TESTED. Aucun élément non exécuté ne peut être marqué PASS.

## 2. Ordre d'exécution et dépendances

1. **Rétablir la validation reproductible** (prérequis transversal) : rendre les trois workflows CI exécutables, récupérer les rapports et conserver les logs.
2. **Mémoire universelle (point 6)** : terminer l'indexation, les relations, la rétention approuvée, les ponts Android/Termux et la migration sans perte.
3. **Recherche Web (point 8)** : compléter le transport HTTP sécurisé avant d'autoriser la récupération de pages arbitraires.
4. **Documents et traduction (point 9)** : brancher les adaptateurs PDF/OCR réels, contrôler les limites et tester les formats sur des fichiers de référence.
5. **Compétences et automatisation (point 11)** : planification persistante, permissions revalidées au moment d'exécution, annulation, reprise et audit.
6. **Fédération (point 12)** : négociation de session authentifiée, transport concret, transfert par lots, reprise et résolution explicite des conflits.
7. **Expérience Termux (point 13)** : raccordement de tous les services au point d'entrée historique en mode opt-in, puis validation Qwen, voix, raccourci et migration.
8. **Intégration Android/Termux et validation de livraison (point 14)** : tests bout en bout, matrice de compatibilité, installation contrôlée et critères de publication.

Les étapes 2 à 7 peuvent avancer en parallèle uniquement si elles ne contournent pas les contrats de sécurité et de données des étapes précédentes.

## 3. Porte zéro — CI et reproductibilité

### Travaux requis
- Diagnostiquer les échecs de jobs qui se terminent avec zéro étape : vérifier disponibilité/quotas/règles des runners et permissions Actions avant d'interpréter le résultat comme une erreur de code.
- Obtenir un run où les étapes Checkout, configuration des outils et commandes de test sont effectivement exécutées.
- Ajouter la collecte des rapports JUnit, des sorties Python et des logs CMake/NDK en artefacts même en cas d'échec.
- Épingler les versions d'outils et vérifier la compatibilité réelle Gradle/AGP/Kotlin/NDK/CMake.
- Établir une commande locale documentée et reproductible; n'ajouter un Gradle Wrapper qu'après validation de la distribution officielle et de son SHA-256.

### Acceptation
- CORE : compilation et `:orion-core:check` réussis.
- Termux : compileall et totalité des tests unittest réussis.
- Android : compilation Kotlin, tests unitaires et compilation native réussis.
- Les rapports et logs sont consultables; un job sans étape reste BLOCKED, jamais PASS.

## 4. Point 6 — Mémoire universelle

### Travaux requis
- Brancher l'index inversé persistant dans les recherches Android/JVM et Termux, avec digest de fraîcheur, reconstruction déterministe et repli vers le dépôt source si l'index est absent/corrompu.
- Définir et persister les arêtes du graphe de mémoire dans un format versionné; valider les références avant publication et préserver les nœuds lors d'une suppression.
- Exécuter la rétention uniquement comme workflow à deux phases : aperçu des candidats, consentement explicite, relecture de l'état, puis suppression ciblée et journalisée. PERSONAL, éléments épinglés et données de sécurité sont protégés par défaut.
- Terminer le pont Python du format `.ormem` et prouver la compatibilité binaire Kotlin ↔ Python par vecteurs de test partagés.
- Raccorder le service mémoire au chemin de conversation, aux commandes vocales, à l'import documentaire et aux recherches Web, sans mémorisation implicite des données personnelles.
- Ajouter un export sélectif, un inventaire de migration et une vérification d'intégrité avant/après migration. Les sources legacy restent en lecture seule jusqu'à validation et approbation de suppression séparée.
- Définir une stratégie de chiffrement au repos pour tout stockage portable partagé; le format à checksum seul ne convient pas aux données sensibles.

### Acceptation
- Tests de contrat communs Kotlin/Python sur les mêmes fixtures et vecteurs binaires.
- Test de redémarrage, corruption d'index, reconstruction, collision, suppression, restauration et concurrence multi-processus.
- Migration à blanc puis migration contrôlée sur copie, comparaison exhaustive des comptes/empreintes; aucune source originale supprimée.
- Recherche cross-domaines respecte strictement les autorisations PERSONAL et DOCUMENT.

## 5. Point 8 — Recherche Web et acquisition de connaissances

### Travaux requis
- Implémenter un client HTTP borné qui vérifie l'adresse IP réellement connectée, interdit loopback/privé/link-local/multicast/réservé, lie TLS/SNI au nom attendu et répète les contrôles pour chaque redirection.
- Rejeter les changements DNS entre validation et connexion (protection rebinding/TOCTOU); ne pas se fier uniquement à une résolution DNS préalable.
- Limiter schémas à HTTPS par défaut, taille transférée, temps total, nombre de redirections, types MIME et encodages; décompresser de façon bornée.
- Désactiver cookies persistants, authentification ambiante, proxy non approuvé et exécution de scripts; ne jamais exécuter HTML/JS récupéré.
- Extraire le texte dans un bac isolé, retirer scripts/styles/formulaires et métadonnées inutiles, garder URL canonique, date observée, date de publication fiable si disponible, empreinte, extrait et provenance.
- Respecter les quotas, délais, robots/politiques du fournisseur et les erreurs 403/429; prévoir cache et backoff sans contourner les protections.
- Exiger une action explicite pour enregistrer dans KNOWLEDGE; enregistrer aussi la provenance et le niveau de fraîcheur.

### Acceptation
- Suite de tests SSRF avec IP privées, IPv6, DNS rebinding, redirections multiples, ports non standards, réponses lentes, payloads énormes et MIME trompeurs.
- Tests TLS/SNI, certificats invalides et résolution DNS instable.
- Aucun contenu récupéré n'est automatiquement exécuté ou mémorisé comme vérité sans provenance.

## 6. Point 9 — Documents, PDF, OCR et traduction

### Travaux requis
- Configurer un adaptateur PDF Android réel et un adaptateur OCR on-device optionnel; conserver OCR désactivé par défaut et demander le consentement avant traitement d'images.
- Vérifier pages, taille, nombre d'objets, compression, temps CPU, mémoire et expansion ZIP; interrompre proprement les documents malformés ou dépassant les quotas.
- Définir les tests de PDF texte, PDF scanné, rotation, pages mixtes, polices incorporées, tableaux, caractères accentués, documents chiffrés et fichiers corrompus.
- Préserver page/position/source pour chaque fragment afin de permettre une citation interne et une vérification humaine.
- Ajouter des tests de non-exécution de contenu actif HTML/XML et de rejet des archives path-traversal/bombes ZIP.
- Étendre le dictionnaire FR/EN de manière versionnée et mesurée; ne pas présenter une traduction lexicale comme une traduction contextuelle parfaite. Les services externes restent opt-in.

### Acceptation
- Résultats comparés à un corpus de référence avec précision de texte, pages, encodage et limites documentés.
- Annulation, reprise et erreur de permission testées.
- Les fragments ne sont sauvés en mémoire que si l'utilisateur les sélectionne explicitement.

## 7. Point 11 — Compétences et automatisation

### Travaux requis
- Remplacer l'exécution manuelle seule de `run_due()` par un planificateur Android WorkManager et un déclencheur Termux explicitement installé/autorisé, sans daemon caché.
- Persister les échéances, fuseaux, contraintes réseau/batterie, dernière exécution, prochain essai et clé d'idempotence.
- Revalider les permissions et consentements juste avant chaque action, et les révoquer immédiatement lorsqu'une permission disparaît.
- Définir les états PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED, EXPIRED et RETRY_WAIT; assurer reprise après redémarrage sans double exécution.
- Ajouter timeout, backoff borné, limite de concurrence, verrou de tâche, annulation, journal d'audit et affichage des prochaines exécutions.
- Garder les compétences sensibles derrière une confirmation distincte; ne jamais permettre de commande shell arbitraire ou d'exécution de code téléchargé.

### Acceptation
- Tests de redémarrage, exécution doublée, permission révoquée, horaire DST, panne réseau, batterie faible, timeout et annulation.
- Vérifier sur Android réel les restrictions OEM/Doze et sur Termux les conditions exactes d'autorisation de l'utilisateur.
- Chaque exécution laisse un résultat consultable et exportable.

## 8. Point 12 — Fédération et synchronisation

### Travaux requis
- Choisir et documenter un transport concret compatible avec les cibles; implémenter découverte LAN et/ou transfert local explicite en premier, sans exposer de port public par défaut.
- Ajouter un accord de clé de session standard et audité (par exemple Noise ou TLS mutuellement authentifié) plutôt qu'un protocole cryptographique maison; lier les identités épinglées, nonces, capacités et version au transcript.
- Ajouter confirmation de canal dans les deux sens, dérivation de clés, rotation, expiration, révocation immédiate et anti-rejeu.
- Construire un journal durable de synchronisation avec curseur, lots bornés, hashes, accusés de réception et reprise idempotente après interruption.
- Implémenter des stratégies de fusion par domaine. Les conflits ne sont jamais écrasés silencieusement; les suppressions utilisent tombstones causaux et règles de rétention.
- Demander consentement distinct pour chaque domaine et chaque pair; exclure secrets, clés privées, journaux sensibles, modèles exécutables et code de compétence par défaut.
- Ajouter limitation de débit, quotas, pause/reprise et arrêt sur révocation ou perte de consentement.

### Acceptation
- Tests interopérabilité Android ↔ Termux, pair inconnu, mauvaise empreinte, clé révoquée, rejeu, coupure à chaque étape, données dupliquées, conflit concurrent et suppression.
- Aucun transfert ne démarre avant affichage du pair, des domaines, du volume estimé et confirmation utilisateur.
- Test sans serveur central; transport désactivé par défaut tant que l'appairage n'est pas approuvé.

## 9. Point 13 — Expérience Termux

### Travaux requis
- Vérifier le contrat réel du serveur Qwen local : endpoint de santé, format OpenAI-compatible, délais, erreurs, limites de contexte, streaming et arrêt du processus.
- Définir un adaptateur de modèle avec health-check, timeout, annulation, limite de tokens et repli déterministe; ne pas charger automatiquement un modèle plus lourd sans diagnostic RAM/stockage/température.
- Raccorder le pont `brain.py` uniquement derrière le commutateur opt-in existant; garder le comportement historique par défaut jusqu'à validation.
- Valider le même `ORION_DATA_ROOT` depuis launcher, raccourci Widget et bridge, avec contrôle des chemins, permissions et liens symboliques.
- Tester Termux:API séparément : absence du paquet, permission refusée, annulation micro, timeout STT, sortie TTS, langue non prise en charge.
- Finaliser l'import documentaire, le PDF/OCR optionnel, les migrations à blanc et l'historique d'automatisation.
- Documenter installation, mise à jour, sauvegarde, restauration, désactivation du bridge et récupération après panne.

### Acceptation
- Scénarios CLI complets : conversation offline, rappel mémoire, recherche avec opt-in, import et lecture d'un document, traduction, voix activée/désactivée, compétence refusée/confirmée, historique automation.
- Raccourci Termux:Widget testé sur l'appareil réel après installation et consentement.
- Pas de migration ni de modification des données historiques sans sauvegarde, aperçu et confirmation explicite.

## 10. Point 14 — Validation intégrée Android et préparation de livraison

### Travaux requis
- Construire une matrice des fonctions et dépendances : Android autonome, Termux autonome, intégration Android↔Termux optionnelle.
- Ajouter des tests d'intégration sur interfaces réelles (mémoire, conversation, document, voix, compétences, automation, recherche et sync), avec faux services pour les erreurs et vrais services sur appareil pour les validations finales.
- Tester les cycles de vie Android : rotation, processus tué, redémarrage, permissions retirées, économie d'énergie, réseau perdu et espace disque insuffisant.
- Tester le téléphone cible Infinix X6725 Android 15 ARM64, notamment RAM disponible, stockage, chauffe, consommation batterie, stabilité et durée de démarrage.
- Produire un rapport de sécurité : permissions, stockage, chiffrement, secrets, journaux, trafic réseau, dépendances et surfaces d'attaque.
- Ne générer une APK de validation qu'après demande/autorisation de l'utilisateur et passage des portes CI; installation et tests sur téléphone exigent l'accès explicite de l'utilisateur.
- Préparer une procédure de release reproductible, versionnée et signée; ne jamais inclure clés privées dans Git ou APK.

### Acceptation
- Toutes les portes CORE, Python, Android/JNI passent.
- Tests instrumentés passent sur émulateur puis appareil réel.
- APK installée, démarrée, redémarrée et désinstallée/réinstallée sans perte de données exportables.
- Android fonctionne sans Termux; Termux fonctionne sans APK; le mode hybride est optionnel.
- Aucune régression connue critique/haute non traitée; limites restantes publiées.
- PR revue, non brouillon, intégrée seulement après approbation explicite.

## 11. Matrice de statut initiale

| Domaine | État au cadrage | Preuve nécessaire pour PASS |
|---|---|---|
| CI CORE | BLOCKED — run échoue avant la première étape | run complet et rapport JUnit |
| CI Termux | BLOCKED — run échoue avant la première étape | compileall + totalité unittest |
| CI Android/JNI | BLOCKED — run échoue avant la première étape | Kotlin + unit tests + CMake |
| Point 6 mémoire | PARTIEL | ponts, index branché, graphe durable, migration testée |
| Point 8 Web | PARTIEL | transport IP/TLS/redirections sécurisé et tests SSRF |
| Point 9 documents | PARTIEL | PDF/OCR configurés et corpus de référence validé |
| Point 11 automation | PARTIEL | planification persistante, reprise, permissions revalidées |
| Point 12 federation | PARTIEL | transport, accord de clés, transfert/reprise/fusion |
| Point 13 Termux | PARTIEL | Qwen/voix/Widget/migration validés sur appareil |
| Point 14 Android | PARTIEL | compilation, instrumentation, E2E Infinix et release |

## 12. Compte rendu de validation obligatoire

Chaque exécution doit enregistrer :
- commit SHA exact, appareil/OS, versions outils et configuration;
- commande ou scénario exécuté;
- résultat PASS / FAIL / BLOCKED / NOT TESTED;
- logs et rapports, sans secrets ni données personnelles;
- anomalies, gravité, reproduction et correctif lié;
- réexécution après correctif.

Une suite ajoutée mais non exécutée est **ADDED / NOT RUN**. Un workflow sans étape est **BLOCKED**. Une compilation réussie ne prouve pas le fonctionnement sur appareil. Un test sur émulateur ne prouve pas le fonctionnement sur Infinix.

## 13. Hors périmètre automatique et actions nécessitant l'utilisateur

Cette phase ne doit pas :
- modifier les données personnelles du téléphone ou du PC;
- lancer une migration, supprimer une base, activer le microphone ou activer un serveur réseau sans consentement;
- installer Termux:API, Termux:Widget, PDF/OCR ou des dépendances sur l'appareil sans autorisation;
- fusionner la PR, publier une APK ou signer une release sans approbation explicite;
- prétendre qu'un appareil réel a été testé lorsque l'accès matériel n'est pas disponible.

## 14. Critère final

ORION ne sera qualifié de **version opérationnelle validée** qu'après réussite de toutes les portes applicables à la cible déclarée. Les fonctions facultatives (voix, Web, synchronisation, OCR) doivent être explicitement présentées comme indisponibles tant que leur dépendance/permission n'est pas prête. Le système doit rester utile en mode autonome hors ligne, sans que l'échec d'un module optionnel bloque le CORE ou les fonctions essentielles.
