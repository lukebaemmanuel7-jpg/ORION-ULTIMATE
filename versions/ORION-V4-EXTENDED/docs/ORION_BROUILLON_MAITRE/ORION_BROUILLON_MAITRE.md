# ORION — BROUILLON MAÎTRE ARCHITECTURAL ET CAHIER DE CONSTRUCTION

> Statut : brouillon central de référence — à consolider avec les fiches historiques originales.
> Projet : `lukebaemmanuel7-jpg/ORION-ULTIMATE`
> Branche de travail : `orion-unified-build`
> Cible : Infinix X6725, Android 15, ARM64, Termux F-Droid.
> Identité : ORION — Omniscient Responsive Information & Operations Network.
> Devise : « Comprendre. Anticiper. Analyser. Agir. »

---

## 1. Objet du dossier

Ce dossier constitue le point unique de rassemblement du brouillon architectural ORION configuré au cours des audits et échanges de conception.

Il doit servir de référence centrale pour :
- conserver les décisions architecturales validées ;
- retrouver les éléments historiques qui doivent encore être récupérés ;
- construire le système logiciel complet ;
- définir les rôles, responsabilités, fonctions, actions et données ;
- établir les connexions et les contrats entre composants ;
- préparer les ressources externes non encore disponibles ;
- vérifier l'intégration avant exportation vers Termux.

Ce document ne prétend pas remplacer les fiches historiques qui ne sont pas présentes. Toute information manquante doit être recherchée dans les dépôts, branches, commits, archives et documents autorisés. Ne jamais inventer les noms ou définitions officiels manquants.

## 2. Principes non négociables

1. ORION possède une seule identité, contrôlée par CORE.
2. CORE est l'autorité centrale d'orchestration, d'arbitrage, de sécurité et de validation.
3. Qwen est un moteur linguistique, jamais l'identité d'ORION ni son CORE.
4. Les domaines spécialisés ont chacun un propriétaire fonctionnel.
5. Les groupes transversaux fournissent des services partagés sans prendre la place des domaines.
6. Chaque composant doit avoir une interface, des dépendances déclarées, des permissions et des tests.
7. Une connexion préparée n'est jamais déclarée opérationnelle avant vérification.
8. Un moteur absent reste déclaré ABSENT, même si son adaptateur est prêt.
9. Aucun fait, test, fichier, modèle, accès ou résultat ne doit être inventé.
10. Aucun changement durable de mémoire ou de connaissances ne doit contourner les règles de consentement.
11. Les actions externes sensibles ou irréversibles nécessitent l'autorisation appropriée.
12. Préserver les données, modèles, sauvegardes, secrets et fonctionnalités existants.
13. Ne pas modifier ni fusionner dans `main` sans autorisation explicite.
14. Les limites matérielles et les validations physiques doivent être déclarées honnêtement.

## 3. Architecture générale et hiérarchie

ORION est organisé autour de :

- Identité ORION ;
- CORE central ;
- 8 familles fonctionnelles ;
- 32 domaines principaux ;
- 10 domaines spécialisés ;
- 12 groupes transversaux ;
- 11 regroupements fonctionnels ;
- rôles et responsabilités ;
- capacités, fonctions et actions ;
- agents, moteurs et outils ;
- services communs et adaptateurs ;
- interfaces et protocoles ;
- gestionnaires de tâches et de ressources ;
- mémoires et connaissances ;
- structures de données ;
- sécurité, gouvernance, continuité et audit.

Le nombre et les intitulés des éléments officiels doivent être conservés. Toute fiche détaillée absente doit être retrouvée dans les sources historiques avant d'être considérée comme officielle.

## 4. Les huit familles fonctionnelles

La classification des familles est :

1. Intelligence.
2. Communication et perception.
3. Organisation et assistance.
4. Recherche et connaissances.
5. Technologie et infrastructure.
6. Création et interaction avancée.
7. Vie personnelle et environnement.
8. Économie, données et continuité.

Les fiches originales doivent préciser la répartition exacte des 32 domaines et leurs éventuels sous-domaines.

## 5. Les 32 domaines principaux

Les 32 domaines doivent être récupérés depuis les fiches officielles des brouillons et dépôts accessibles.

Pour chacun, produire une fiche normalisée contenant :
- identifiant stable et nom officiel ;
- famille ;
- mission et objectifs ;
- responsabilités et limites ;
- capacités, fonctions et actions ;
- entrées, sorties et formats ;
- données et mémoires accessibles ;
- outils, moteurs et services nécessaires ;
- propriétaire fonctionnel ;
- dépendances et interfaces ;
- connexions à CORE, aux groupes et aux autres domaines ;
- permissions et niveaux de risque ;
- consommation de ressources ;
- cycle de vie et conditions d'activation ;
- comportement en cas d'échec ;
- tests et critères d'acceptation.

Ne pas fabriquer les 32 intitulés si les fiches ne sont pas disponibles. Enregistrer leur absence comme un écart documentaire à résoudre.

## 6. Les dix domaines spécialisés

Les domaines spécialisés validés sont :

1. Intelligence juridique.
2. Agriculture et alimentation.
3. Commerce et entrepreneuriat.
4. Sciences du sport et performance.
5. Gestion des risques et continuité.
6. Gestion des connaissances collectives.
7. Développement logiciel avancé.
8. Intelligence économique et analyse décisionnelle.
9. Gestion des équipements et du matériel.
10. Gestion énergétique.

Ils sont chargés à la demande selon la mission. Le domaine juridique reste déchargé au repos et ne s'active que si une demande le nécessite. Les autres domaines spécialisés suivent le même principe d'activation à la demande lorsque leur classification le prévoit.

Chaque domaine spécialisé doit avoir une fiche de responsabilité, des contrats, des outils, des données, des permissions et des tests propres.

## 7. Les douze groupes transversaux

Classification de cycle de disponibilité :

### A — Disponibles en permanence
- Groupe 1 : Intelligence, mémoire et connaissances.
- Groupe 2 : Communication et interaction.
- Groupe 3 : Organisation et autonomie.
- Groupe 4 : Sécurité et gouvernance.

### B — Activés à la demande
- Groupe 5 : Systèmes et maintenance.
- Groupe 6 : Données et ressources.
- Groupe 9 : Connaissances spécialisées et sciences.
- Groupe 10 : Collaboration et relations.
- Groupe 12 : Analyse et optimisation.

### C — Chargés mais suspendus
- Groupe 7 : Appareils et infrastructures.
- Groupe 8 : Recherche et documentation.
- Groupe 11 : Simulation et production avancée.

Les protections essentielles de CORE demeurent disponibles en permanence. La disponibilité d'un groupe ne signifie pas que les capteurs, la caméra ou le microphone sont actifs.

Un groupe transversal expose des services partagés ; il ne remplace pas le propriétaire fonctionnel d'une mission.

## 8. Les onze regroupements fonctionnels

Les regroupements examinés pendant l'audit sont :

1. Connaissances et pédagogie.
2. Recherche documentaire et scientifique.
3. Sécurité, cybersécurité et risques.
4. Maintenance, infrastructure et équipements.
5. Ressources, économie, intelligence décisionnelle et énergie.
6. Communication, relations et collaboration.
7. Organisation et assistance quotidienne.
8. Santé, sport et alimentation.
9. Création, robotique et simulation.
10. Environnement, domotique et mobilité.
11. Autonomie et anticipation.

Ces regroupements facilitent la coopération sans créer de doublons de propriété fonctionnelle.

## 9. CORE : responsabilités centrales

CORE possède dix responsabilités :

1. Identité et cohérence.
2. Orchestration.
3. Arbitrage.
4. Sécurité et autorisations.
5. Validation.
6. Coordination centrale de la mémoire.
7. Gestion des ressources.
8. Continuité.
9. Analyse et propositions d'évolution.
10. Supervision, audits et traçabilité.

Circuit d'exécution :

Utilisateur → CORE → analyse de l'intention → décomposition → sélection des domaines et groupes → vérification des permissions → exécution → contrôle des résultats → validation CORE → réponse.

Aucun agent, domaine ou moteur ne peut usurper l'identité ORION ni s'attribuer l'autorité centrale.

## 10. Rôles internes

Le registre architectural récent prévoit 11 rôles internes. Il doit être conservé et relié à CORE sans transfert de l'autorité de CORE.

Les rôles doivent distinguer au minimum les fonctions de :
- orchestration centrale ;
- coordination des familles ;
- responsabilité des domaines ;
- fourniture de services transversaux ;
- exécution spécialisée ;
- calcul par moteurs ;
- exécution par outils ;
- adaptation et connexion aux ressources ;
- gestion des mémoires et données ;
- supervision et diagnostic ;
- interaction avec l'utilisateur.

Les intitulés exacts des 11 rôles doivent être repris du registre logiciel existant, et non réinventés dans cette description synthétique.

Pour chaque rôle, préciser : autorité, périmètre, responsabilités, permissions, limites, données accessibles, délégations autorisées, contrôles et mécanismes d'audit. Une délégation de tâche ne transfère jamais les permissions de CORE ou de l'utilisateur.

## 11. Capacités, fonctions, actions, outils et processus

Maintenir une distinction stricte :

- **Capacité** : ce qu'ORION peut accomplir.
- **Fonction** : traitement logiciel qui réalise une capacité.
- **Action** : opération demandée ou exécutée.
- **Outil** : moyen technique utilisé par une fonction.
- **Moteur** : composant de calcul ou d'intelligence.
- **Service** : fonction partagée entre composants.
- **Processus** : enchaînement coordonné de fonctions.
- **Tâche** : unité de travail suivie par CORE.
- **Mission** : objectif global composé de tâches.

Chaque entrée du catalogue possède un identifiant, un propriétaire, une description, des paramètres, des données d'entrée et de sortie, des dépendances, des permissions, des effets possibles, des erreurs et des tests.

Les actions sont classées selon les huit niveaux de risque enregistrés dans le registre architectural logiciel. Leurs libellés exacts doivent être conservés depuis le code source du registre ; ne pas substituer une classification improvisée.

## 12. Référentiel des 50 capacités et des 14 sous-capacités

**État : références historiques récupérées et source conservée.**

Les références historiques ont été retrouvées dans le dépôt :

- Référentiel des 50 capacités : commit complet `9472e0290f623f1db65f1f254e759fb4fdd4829d`.
- Matrice des 14 sous-capacités : commit complet `6101639c772de0c449caf8291dc6ab39b989e44e`.
- Document source restauré dans cette branche : `docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md`.

Le document restauré conserve les intitulés historiques et les tableaux de référence. Il doit être utilisé comme source normative pour les capacités, sans transformer une exigence cible en preuve d'implémentation.

Les 50 capacités sont réparties en cinq catégories :
- A. Compréhension du langage : 1 à 11.
- B. Compréhension conversationnelle : 12 à 20.
- C. Raisonnement et résolution de problèmes : 21 à 32.
- D. Construction des réponses : 33 à 42.
- E. Adaptation de l'intelligence : 43 à 50.

La matrice des 14 sous-capacités est également restaurée dans le document source. Chaque capacité doit ensuite être reliée à un composant propriétaire, à des interfaces, à des tests et à un état de validation.

**Important :** la présence des 50 capacités et des 14 sous-capacités dans la documentation ne signifie pas que toutes sont déjà implémentées ou validées sur appareil. Leur couverture doit être auditée séparément.

Les 32 domaines principaux font partie de l’architecture ORION décrite dans ce brouillon maître. Leur représentation technique ne requiert pas 32 fichiers distincts ; le registre runtime ne doit ni créer de faux emplacements ni déclarer ces domaines absents.

## 13. Cycle de vie des composants

Le registre architectural récent comprend 14 états officiels avec transitions contrôlées. Reprendre exactement ces 14 états et leurs transitions depuis `src/core/OrionArchitectureRegistry.ts`.

Le cycle de vie doit couvrir découverte, enregistrement, validation, initialisation, chargement, activation, exécution, surveillance, mise en attente, suspension, arrêt, déchargement, redémarrage et récupération, selon les transitions réellement autorisées.

Ne pas confondre les états de cycle de vie des composants avec les classes A/B/C des groupes transversaux.

Chaque transition doit préciser :
- état source et état cible ;
- préconditions ;
- autorité responsable ;
- permissions ;
- effets sur les ressources ;
- événements journalisés ;
- erreurs possibles ;
- stratégie de récupération ;
- tests.

## 14. Tâches et organisation du travail

CORE gère demandes, intentions, objectifs, missions, tâches, sous-tâches, processus, étapes, opérations, résultats et validations.

Chaque tâche possède un identifiant, un propriétaire, une priorité, un état, des dépendances, des ressources, des entrées, des sorties et un résultat vérifiable.

Règles de planification validées :
- une tâche active ;
- au maximum une tâche en attente ;
- exécution séquentielle ;
- tâches légères prioritaires ;
- tâches lourdes planifiées ;
- pas de charge parallèle lourde non maîtrisée ;
- reprise contrôlée après interruption.

Prévoir annulation, pause, reprise, expiration, échec, changement de priorité et récupération.

## 15. Données et mémoires

Le modèle de données doit couvrir au minimum :
utilisateur, identité ORION, famille, domaine, groupe, rôle, capacité, fonction, action, outil, moteur, agent, service, adaptateur, connecteur, tâche, mission, processus, événement, permission, consentement, ressource, dépendance, connexion, mémoire, document, connaissance, source, preuve, résultat, erreur, diagnostic, sauvegarde, version et configuration.

Le registre récent prévoit six niveaux de sensibilité des données. Reprendre exactement leurs libellés depuis le code source, sans inventer de classification concurrente.

Espaces de mémoire validés :
1. Mémoire personnelle.
2. Mémoire opérationnelle.
3. Mémoire expérientielle.
4. Bibliothèque de connaissances.
5. Mémoire système.
6. Coffre privé.

CORE coordonne les accès. Les domaines appliquent le moindre privilège. Les connaissances conservent provenance, date, fiabilité, version et niveau d'incertitude. Les changements durables et l'apprentissage persistant respectent les autorisations prévues.

## 16. Connexions et raccordements

Le registre logiciel récent contient un registre testable de 12 connexions. Le code source `src/core/OrionArchitectureRegistry.ts` constitue la référence à examiner et à synchroniser.

Les relations à couvrir comprennent :
- CORE ↔ familles ;
- CORE ↔ domaines ;
- CORE ↔ groupes ;
- domaines ↔ groupes ;
- domaines ↔ domaines ;
- domaines ↔ outils ;
- domaines ↔ moteurs ;
- moteurs ↔ adaptateurs ;
- mémoire ↔ CORE ;
- interface ↔ CORE ;
- sécurité ↔ opérations protégées ;
- gestionnaire de ressources ↔ composants.

Pour chaque connexion, enregistrer identifiant, source, destination, propriétaire, interface, protocole, schéma des données, permissions, dépendances, état, délai, erreurs, repli et test.

Une connexion est déclarée opérationnelle uniquement après un test réel réussi. Les connexions simulées ou préparées doivent porter un état distinct.

## 17. Moteurs et ressources externes

Préparer les interfaces, adaptateurs, configurations, manifestes, diagnostics et tests pour :
- Qwen ;
- llama.cpp et llama-server ;
- modèles GGUF ;
- modèles d'embeddings ;
- ressources de vision et audio si retenues ;
- Kiwix et archives ZIM ;
- bases documentaires ;
- OCR ;
- extensions Android natives ;
- services externes autorisés.

Les emplacements existants signalés dans les travaux récents comprennent :
- `termux-widget/models/` ;
- `termux-widget/manifests/external-resources.json`.

Vérifier ces chemins dans le dépôt avant toute modification.

Pour chaque ressource externe, préciser source fiable, version, licence, format, taille, empreinte, compatibilité, exigences matérielles, rôle, configuration, adaptateur, procédure d'installation et test.

Ne pas télécharger de gros modèles sans vérifier stockage, RAM, compatibilité et consentement requis. Ne jamais intégrer de secrets dans Git.

États possibles à distinguer : ABSENT, EMPLACEMENT PRÊT, CONFIGURATION PRÊTE, INSTALLÉ, DÉTECTÉ, CONNECTÉ, TESTÉ, OPÉRATIONNEL.

## 18. Les dix règles d'interaction

1. Circuit central d'exécution.
2. Coopération multi-domaines avec un propriétaire principal par tâche.
3. Partage d'informations selon les permissions.
4. Arbitrage des conflits et contrôle des sources.
5. Isolation des erreurs et solutions de repli.
6. Gestion des ressources et priorités.
7. Autorisations des opérations externes.
8. Communications internes et traçabilité.
9. Apprentissage et amélioration contrôlés.
10. Continuité et récupération.

## 19. Dix scénarios fonctionnels

1. Question simple.
2. Recherche scientifique.
3. Organisation personnelle.
4. Diagnostic Android.
5. Conception énergétique.
6. Suivi des habitudes de santé et du sommeil, sans diagnostic.
7. Incident de sécurité.
8. Création immersive et simulation.
9. Évolution des connaissances.
10. Projet entrepreneurial global.

## 20. Douze cas exceptionnels

1. Coupure Internet.
2. Mémoire centrale indisponible.
3. RAM insuffisante.
4. Domaine défaillant.
5. Qwen indisponible.
6. Informations contradictoires.
7. Permission refusée.
8. Stockage presque plein.
9. Batterie faible ou surchauffe.
10. Mission impossible.
11. Interruption brutale.
12. Incidents simultanés.

Les comportements approuvés pendant l'audit doivent être repris, testés et tracés.

## 21. Six piliers de protection

1. Sécurité.
2. Continuité.
3. Confidentialité.
4. Résilience.
5. Gestion des ressources.
6. Gouvernance.

Caméra et microphone désactivés par défaut ; activation uniquement sur demande explicite, avec état visible et arrêt possible. La biométrie n'est pas un prérequis des fonctions ordinaires. Les opérations sensibles exigent autorisation adaptée.

## 22. Interface

L'interface officielle doit être raccordée à CORE et afficher des états réels :
- identité et état de CORE ;
- familles, domaines et groupes ;
- tâches et missions ;
- moteurs et ressources ;
- registre des connexions ;
- mémoire accessible ;
- permissions ;
- diagnostics ;
- supervision et récupération.

Aucun bouton, panneau ou indicateur ne doit prétendre exécuter une fonction dont le backend est absent.

## 23. Ressources et contraintes Infinix / Termux

Cible de déploiement :
- Infinix X6725 ;
- Android 15 ;
- ARM64 ;
- Termux F-Droid ;
- Python compatible avec l'environnement réel ;
- llama.cpp / llama-server ;
- modèles locaux compatibles.

Gérer RAM, CPU, stockage, batterie, température, réseau et processus. CORE doit rester disponible même si un moteur secondaire est indisponible.

Le paquet doit préserver données, modèles, jetons et sauvegardes. Prévoir installation, démarrage, arrêt, état, diagnostic, mise à jour, récupération, restauration et désinstallation contrôlée. Le widget doit être testé sur l'appareil réel.

## 24. Construction, tests et convergence

Effectuer les cycles :
AUDIT → RÉCUPÉRATION DES SOURCES → SPÉCIFICATION → CONSTRUCTION → RACCORDEMENT → TESTS → CORRECTIONS → RÉGRESSION → NOUVEL AUDIT.

Tests obligatoires :
- unitaires ;
- contrats et schémas ;
- intégration ;
- connexions ;
- rôles et permissions ;
- cycles de vie ;
- données et mémoires ;
- moteurs présents et absents ;
- domaines et groupes ;
- coopération ;
- sécurité ;
- ressources ;
- continuité ;
- scénarios ;
- cas exceptionnels ;
- régression ;
- bout en bout ;
- compatibilité Termux.

Les doubles de test doivent être identifiés comme tels. Ils ne prouvent pas le fonctionnement des vrais moteurs. Les tests physiques Infinix et Termux:Widget restent en attente tant qu'ils ne sont pas exécutés sur l'appareil.

## 25. État connu du paquet 0.4.0 et points restant à vérifier

Les comptes rendus fournis pendant les travaux annoncent :
- paquet autonome `delivery/orion-infinix-termux-package-v0.4.0.tar.gz` ;
- application Web/PWA et OrionCore ;
- passerelle locale Termux ;
- scripts de cycle de vie, diagnostic, mise à jour et désinstallation ;
- référentiel architectural `src/core/OrionArchitectureRegistry.ts` ;
- manifeste externe `termux-widget/manifests/external-resources.json` ;
- emplacements de modèles `termux-widget/models/` ;
- registre des 12 connexions ;
- affichage des 8 familles et de l'état des 32 domaines ;
- groupes A/B/C ;
- capteurs OFF par défaut ;
- coffre privé isolé.

Ces résultats sont des déclarations issues des rapports transmis. Avant de les considérer comme l'état actuel du dépôt, l'agent doit les vérifier dans le code, les rapports, les artefacts et les tests.

Éléments signalés comme absents ou non validés :
- portage et validation runtime des définitions des 32 domaines (sans exigence d’un fichier séparé par domaine) ;
- définitions exactes des 50 capacités et matrice historique des 14 sous-capacités ;
- llama-server et modèles GGUF réels ;
- archives Kiwix/ZIM ;
- certaines intégrations Android natives ;
- validation physique Infinix X6725 et widget natif.

## 26. Ordre de réalisation

1. Explorer le dépôt, les branches, commits, tags, releases et ressources GitHub accessibles.
2. Retrouver les sources historiques et vérifier les références annoncées.
3. Auditer le paquet et le code actuels.
4. Compléter le référentiel officiel sans inventer les éléments absents.
5. Construire et raccorder CORE.
6. Construire les familles, domaines, groupes, rôles et responsabilités.
7. Implémenter capacités, fonctions, actions, outils et processus.
8. Implémenter données, mémoires, permissions et cycles de vie.
9. Vérifier et compléter le registre des connexions.
10. Préparer les moteurs externes, manifestes et emplacements.
11. Raccorder l'interface et les outils de supervision.
12. Exécuter les tests complets et corriger les défauts.
13. Produire le paquet Termux et les empreintes.
14. Ajouter les ressources externes manquantes avec vérification de provenance.
15. Vérifier les connexions réelles.
16. Installer sur Infinix, configurer le widget et exécuter les tests physiques.
17. Utiliser ORION sur des tâches contrôlées et valider ses fonctions réelles.

## 27. États de complétude à utiliser dans tous les rapports

- CONSTRUIT ET TESTÉ ;
- CONSTRUIT MAIS NON TESTÉ ;
- INTÉGRÉ ET CONNECTÉ ;
- CONNEXION PRÉPARÉE ;
- RESSOURCE ABSENTE ;
- PARTIELLEMENT OPÉRATIONNEL ;
- NON IMPLÉMENTÉ ;
- TEST PHYSIQUE EN ATTENTE.

Ne jamais transformer un état en un autre sans preuve vérifiable.

## 28. Critère final

Le résultat attendu est un seul ORION cohérent, centralisé autour de CORE, avec familles, domaines, groupes, rôles, fonctions, actions, données, mémoires, cycles de vie, connexions et mécanismes de gouvernance effectivement implémentés.

Toutes les ressources externes absentes doivent avoir des emplacements, contrats, adaptateurs, configurations et procédures prêts. Leur absence ne doit pas être masquée.

Le travail ne doit pas s'arrêter à une documentation ou à une interface. Il doit aboutir au logiciel construit, testé, empaqueté, puis validé sur l'Infinix.

**Objectif : construire le véritable ORION, puis compléter ses ressources externes et le déployer, sans devoir reconstruire l'architecture une seconde fois.**
