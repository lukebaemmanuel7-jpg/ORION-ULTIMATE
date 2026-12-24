# ORION — registre de récupération et traçabilité des 111 capacités

Date : 2026-12-24  
Branche : `orion-ultimate-remix1`  
Référence de plan : `ORION_V1_V10_MASTER_PLAN.md`

## Légende des preuves

- **SOURCE_REPÉRÉE** : un fichier ou un composant correspondant existe dans le dépôt ou une source historique préservée.
- **RACCORDEMENT_À_VÉRIFIER** : l'intégration au CORE canonique et le chemin d'exécution doivent être inspectés.
- **TEST_À_EXÉCUTER** : des tests sont présents ou à écrire, mais leur présence ne prouve pas leur réussite.
- **NON_IDENTIFIÉ** : aucun composant suffisamment probant n'a encore été retrouvé.
- **EXTERNE/CONDITIONNEL** : dépend d'une API, d'un fournisseur, d'une permission ou d'un moteur externe.

Aucune capacité de ce registre n'est déclarée opérationnelle sur la seule base du nom d'un fichier. Les statuts doivent être mis à jour avec commit, chemin, test exécuté, environnement et résultat.

## 1. Intelligence et raisonnement — V2

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 1 | Compréhension du langage naturel | `src/core/OrionCore.ts`, `OrionCore.kt`, `orion_core.py` | SOURCE_REPÉRÉE |
| 2 | Raisonnement logique | CORE, spécialistes intégrés | RACCORDEMENT_À_VÉRIFIER |
| 3 | Résolution de problèmes complexes | CORE, `OrionMasterAgent.kt`, spécialistes | RACCORDEMENT_À_VÉRIFIER |
| 4 | Planification stratégique | `OrionAgentOrchestrator.kt`, moteurs de planification | SOURCE_REPÉRÉE |
| 5 | Aide à la décision | CORE et spécialistes | RACCORDEMENT_À_VÉRIFIER |
| 6 | Apprentissage contrôlé | dépôts Android chiffrés d'apprentissage, mémoire | SOURCE_REPÉRÉE |
| 7 | Vérification des réponses | CORE, politiques QA et preuves de recherche | RACCORDEMENT_À_VÉRIFIER |
| 8 | Multilinguisme et traduction | `orion_language_profile.py`, composants vocaux bilingues | SOURCE_REPÉRÉE |
| 9 | Gestion du contexte et anticipation | CORE, mémoire, profil de raisonnement adaptatif | RACCORDEMENT_À_VÉRIFIER |

## 2. CORE et orchestration — V1

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 10 | CORE central et autorité unique | `OrionCore.kt`, `src/core/OrionCore.ts`, `orion_core.py` | SOURCE_REPÉRÉE |
| 11 | Routage des tâches | `OrionModelGatewayRouter.kt`, `ModelTaskRouter.kt`, CORE Python | SOURCE_REPÉRÉE |
| 12 | Moteurs et spécialistes | `OrionBuiltInSpecialists.kt`, registre de capacités | SOURCE_REPÉRÉE |
| 13 | Priorités et gestion des tâches | `OrionHeavyTaskCoordinator.kt`, `OrionTaskManager.kt` | SOURCE_REPÉRÉE |
| 14 | Exécution séquentielle et validation | coordinateurs Android/Termux, orchestrateurs | SOURCE_REPÉRÉE |
| 15 | Gestion des erreurs et récupération | reprise contrôlée, journaux et gestionnaires de tâches | SOURCE_REPÉRÉE |
| 16 | Agents contrôlés par CORE | `OrionAgentOrchestrator.kt`, `orion_agents.py`, skills | SOURCE_REPÉRÉE |

## 3. Mémoire et connaissances — V3

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 17 | Mémoire personnelle persistante | `orion_memory.py`, dépôts Android chiffrés | SOURCE_REPÉRÉE |
| 18 | Historique des conversations | `orion_conversation.py`, mémoire TypeScript | SOURCE_REPÉRÉE |
| 19 | Mémoire contextuelle | `OrionIntelligentMemory.ts`, espaces mémoire | SOURCE_REPÉRÉE |
| 20 | Mémoire historique | journaux de missions, conversations et transitions | SOURCE_REPÉRÉE |
| 21 | Base de connaissances interne | `orion_knowledge_library.py`, service Seshat | SOURCE_REPÉRÉE |
| 22 | Bibliothèques documentaires | `orion_documents.py`, pipeline documentaire | SOURCE_REPÉRÉE |
| 23 | Indexation et recherche locale | `OrionRagIndex.ts`, index de connaissances | SOURCE_REPÉRÉE |
| 24 | Connaissances scientifiques | ressources françaises, moteur Thoth et moteur science | SOURCE_REPÉRÉE |

## 4. Recherche et information — V4

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 25 | Recherche Web | `orion_web_research.py`, moteur de recherche unifié | SOURCE_REPÉRÉE |
| 26 | Recherche académique | fournisseurs et connecteurs à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 27 | Recherche documentaire | parseurs, index RAG, bibliothèque locale | SOURCE_REPÉRÉE |
| 28 | Recherche locale et géographique | adaptateurs géographiques/fournisseurs à auditer | RACCORDEMENT_À_VÉRIFIER |
| 29 | Comparaison de sources | `orion_web_evidence.py`, moteur unifié | RACCORDEMENT_À_VÉRIFIER |
| 30 | Vérification des faits et références | politiques de preuves et registre de confiance | SOURCE_REPÉRÉE |
| 31 | Surveillance des sujets et actualités | Watchtower et fournisseurs RSS | SOURCE_REPÉRÉE |

## 5. Sciences, calcul et données — V5

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 32 | Mathématiques avancées | moteur Thoth, moteur scientifique, calculatrice | SOURCE_REPÉRÉE |
| 33 | Algèbre symbolique | backend symbolique à inspecter | RACCORDEMENT_À_VÉRIFIER |
| 34 | Calcul numérique et matriciel | moteurs scientifiques ; bibliothèques numériques à intégrer | RACCORDEMENT_À_VÉRIFIER |
| 35 | Statistiques et probabilités | `OrionStatisticsEngine.kt`, capacité statistique | SOURCE_REPÉRÉE |
| 36 | Physique et simulation | moteur Thoth et moteur science | RACCORDEMENT_À_VÉRIFIER |
| 37 | Électronique et télécommunications | ressources de connaissances françaises, moteur Thoth | SOURCE_REPÉRÉE |
| 38 | Finance et économétrie | adaptateurs spécialisés à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 39 | Optimisation et recherche opérationnelle | backend d'optimisation à intégrer | NON_IDENTIFIÉ |
| 40 | Traitement de données | moteur statistique et outils de données à vérifier | RACCORDEMENT_À_VÉRIFIER |

## 6. Programmation et ingénierie — V6

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 41 | Génération de code | moteur linguistique et outils de développement | RACCORDEMENT_À_VÉRIFIER |
| 42 | Analyse de projets logiciels | adaptateurs Git et analyse de dépôt | RACCORDEMENT_À_VÉRIFIER |
| 43 | Débogage | flux de diagnostic et outils de développement | RACCORDEMENT_À_VÉRIFIER |
| 44 | Tests automatisés | suites Web/Kotlin/Python et outils Git | SOURCE_REPÉRÉE |
| 45 | Développement logiciel | CORE et passerelles de programmation à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 46 | Gestion Git | passerelle GitHub contrôlée et registre d'audit | SOURCE_REPÉRÉE |
| 47 | Compilation et déploiement | scripts Termux et contrats de déploiement | SOURCE_REPÉRÉE |
| 48 | Analyse défensive de sécurité | moteurs qualité défensive et tests sécurité | SOURCE_REPÉRÉE |
| 49 | Automatisation des workflows | moteur d'automatisation et skills | SOURCE_REPÉRÉE |

## 7. Documents et productivité — V7

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 50 | Création de documents Word | adaptateurs documentaires ; génération à valider | RACCORDEMENT_À_VÉRIFIER |
| 51 | Création et analyse PDF | parseurs, OCR et pipeline documentaire | SOURCE_REPÉRÉE |
| 52 | Création et analyse Excel | adaptateurs tableurs à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 53 | Création de présentations PowerPoint | adaptateurs bureautiques à vérifier | RACCORDEMENT_À_VÉRIFIER |
| 54 | Gestion des fichiers | runtime Termux et dépôts Android | SOURCE_REPÉRÉE |
| 55 | Analyse documentaire | `OrionDocumentPipeline.kt`, parseurs et OCR | SOURCE_REPÉRÉE |
| 56 | Conversion et exportation | adaptateurs documentaires et export de données | RACCORDEMENT_À_VÉRIFIER |
| 57 | Archivage et sauvegarde | gestionnaires de sauvegarde et données portables | SOURCE_REPÉRÉE |

## 8. Communication et création — V8

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 58 | Rédaction et édition | moteurs linguistiques et CORE | SOURCE_REPÉRÉE |
| 59 | Génération d'images | moteur de génération externe/local à connecter | EXTERNE/CONDITIONNEL |
| 60 | Analyse d'images | moteurs de vision et OCR | SOURCE_REPÉRÉE |
| 61 | Traitement audio | adaptateurs audio à auditer | RACCORDEMENT_À_VÉRIFIER |
| 62 | Création et traitement vidéo | pipeline média complet à identifier | NON_IDENTIFIÉ |
| 63 | Synthèse vocale | TTS Android et adaptateurs vocaux | SOURCE_REPÉRÉE |
| 64 | Assistance à la communication | moteur linguistique et connecteurs autorisés | RACCORDEMENT_À_VÉRIFIER |

## 9. Android et contrôle de l'appareil — V9

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 65 | Interaction avec les interfaces Android | services natifs et adaptateurs d'accessibilité à auditer | RACCORDEMENT_À_VÉRIFIER |
| 66 | Ouverture et contrôle des applications | intents Android et adaptateurs autorisés | RACCORDEMENT_À_VÉRIFIER |
| 67 | Notifications autorisées | rappels, receivers et notifications Android | SOURCE_REPÉRÉE |
| 68 | Paramètres et services autorisés | adaptateurs Android et vérificateur de permissions | RACCORDEMENT_À_VÉRIFIER |
| 69 | Automatisation inter-applications | moteur d'automatisation et permissions Android | RACCORDEMENT_À_VÉRIFIER |
| 70 | Fichiers et ressources de l'appareil | SAF, runtime Termux et profil matériel | SOURCE_REPÉRÉE |
| 71 | Vérification des actions | confirmations, journal et capacités CORE | SOURCE_REPÉRÉE |

## 10. Réseaux sociaux et messagerie — V9

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 72 | Intégration WhatsApp | connecteur/API officiel à identifier et autoriser | EXTERNE/CONDITIONNEL |
| 73 | Intégration Messenger | connecteur/API officiel à identifier et autoriser | EXTERNE/CONDITIONNEL |
| 74 | Intégration Instagram | connecteur/API officiel à identifier et autoriser | EXTERNE/CONDITIONNEL |
| 75 | Intégration Telegram | connecteur/API officiel à identifier et autoriser | EXTERNE/CONDITIONNEL |
| 76 | Accès autorisé aux messages/conversations | contrats de plateformes et permissions | EXTERNE/CONDITIONNEL |
| 77 | Préparation et envoi de messages | moteur de communication + confirmation explicite | RACCORDEMENT_À_VÉRIFIER |
| 78 | Publications et interactions permises | API et règles propres à chaque plateforme | EXTERNE/CONDITIONNEL |
| 79 | Connecteurs extensibles | registre de capacités et adaptateurs gouvernés | SOURCE_REPÉRÉE |

## 11. Voix et multimodalité — V8

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 80 | Commandes vocales | `orion_voice.py`, adaptateurs Android | SOURCE_REPÉRÉE |
| 81 | Activation vocale configurable | politique d'activation et préférences | SOURCE_REPÉRÉE |
| 82 | Dialogue vocal bidirectionnel | reconnaissance vocale + TTS | SOURCE_REPÉRÉE |
| 83 | Reconnaissance vocale | SpeechRecognizer et adaptateurs Termux | SOURCE_REPÉRÉE |
| 84 | Exécution de commandes complexes par la voix | CORE + porte de confirmation des actions | RACCORDEMENT_À_VÉRIFIER |
| 85 | Sortie vocale | TTS Android et adaptateurs vocaux | SOURCE_REPÉRÉE |
| 86 | Compréhension texte/voix/image/fichiers | orchestration multimodale à consolider | RACCORDEMENT_À_VÉRIFIER |

## 12. Autonomie et automatisation — V9

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 87 | Planification des tâches | coordinateurs et ordonnanceurs | SOURCE_REPÉRÉE |
| 88 | Missions automatiques autorisées | orchestrateur d'agents et permissions CORE | RACCORDEMENT_À_VÉRIFIER |
| 89 | Tâches récurrentes | rappels et moteur d'automatisation | SOURCE_REPÉRÉE |
| 90 | Surveillance d'événements/conditions | Watchtower, runtime et déclencheurs | RACCORDEMENT_À_VÉRIFIER |
| 91 | Notifications et rapports | notifications Android et rapports d'audit | SOURCE_REPÉRÉE |
| 92 | Automatisation multi-applications | adaptateurs Android et moteur d'automatisation | RACCORDEMENT_À_VÉRIFIER |
| 93 | Contrôle et validation des actions | confirmations, politiques et journaux | SOURCE_REPÉRÉE |

## 13. Architecture distribuée — V10

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 94 | APK autonome | application Android et runtime local | SOURCE_REPÉRÉE |
| 95 | Serveur ORION facultatif | dossier `ORION_SERVER` et contrat serveur | SOURCE_REPÉRÉE |
| 96 | Connexion sécurisée APK–serveur | protocoles sync, authentification et transport HTTPS | SOURCE_REPÉRÉE |
| 97 | Répartition intelligente des tâches | routeurs de modèles et coordinateurs | RACCORDEMENT_À_VÉRIFIER |
| 98 | Repli vers les capacités locales | broker adaptatif et modèles locaux | SOURCE_REPÉRÉE |
| 99 | Synchronisation contrôlée | protocoles `orion_sync_*`, fédération et journaux | SOURCE_REPÉRÉE |
| 100 | Gestion des ressources et performances | sonde Android, moniteur Termux et broker | SOURCE_REPÉRÉE |
| 101 | Portabilité Android/Linux/PC | adaptateurs plateforme et contrat de portabilité | RACCORDEMENT_À_VÉRIFIER |

## 14. Sécurité et gouvernance — V1 à V10

| ID | Capacité | Sources candidates | État initial |
|---:|---|---|---|
| 102 | Authentification et permissions | bridge auth, vérificateurs de permissions | SOURCE_REPÉRÉE |
| 103 | Protection des données personnelles | dépôts chiffrés, espaces mémoire et politiques | SOURCE_REPÉRÉE |
| 104 | Chiffrement | crypto mémoire, sauvegardes, synchronisation AEAD | SOURCE_REPÉRÉE |
| 105 | Coffre privé | vault et dépôts isolés | SOURCE_REPÉRÉE |
| 106 | Gestion des clés et jetons | keyring Termux, Android Keystore, gestionnaires de clés | SOURCE_REPÉRÉE |
| 107 | Journaux d'audit | journaux de missions, opérations Git et capacités | SOURCE_REPÉRÉE |
| 108 | Confirmation des actions sensibles | autorités de confirmation et portes vocales | SOURCE_REPÉRÉE |
| 109 | Protection contre l'injection d'instructions | sanitisation, validation de réponses et politiques de confiance | RACCORDEMENT_À_VÉRIFIER |
| 110 | Sauvegarde et restauration | gestionnaires de sauvegarde, vérificateurs et planificateurs de reprise | SOURCE_REPÉRÉE |
| 111 | Contrôle humain et révocation | consentement, permissions, révocation fédérée et suspension | SOURCE_REPÉRÉE |

## 15. Priorités de récupération

1. Récupérer les corrections et tests Termux récents de remix2 (CORE, Kiwix et installateur) — avance rapide déjà effectuée sur la branche de travail.
2. Auditer le CORE canonique et supprimer les chemins d'exécution concurrents uniquement après preuve qu'ils ne sont plus utilisés.
3. Raccorder le DATA FABRIC serveur aux dépôts mémoire/documentaires avec consentement et chiffrement.
4. Réutiliser les modules de recherche, connaissances et Kiwix après audit des dépendances.
5. Raccorder les moteurs scientifiques/statistiques avec jeux de référence.
6. Raccorder les documents et exports avec tests de formats.
7. Consolider voix, Android, agents et automatisations avec permissions.
8. Construire les connecteurs externes uniquement lorsque les API officielles et autorisations sont disponibles.
9. Finaliser le contrat hybride APK/serveur, repli local, synchronisation et portabilité.

## 16. Champs obligatoires lors de chaque mise à jour

Pour toute capacité promue au-delà de SOURCE_REPÉRÉE, renseigner :
- commit source et commit d'intégration ;
- chemin du composant actif ;
- dépendances et plateformes ;
- contrat d'appel CORE ;
- permissions et consentement ;
- tests exacts exécutés ;
- environnement et version d'outil ;
- résultat/code de sortie ;
- limites restantes ;
- statut de livraison.

Ce registre est un inventaire initial de récupération. Il doit être corrigé à mesure que les sources sont inspectées ; les statuts ne constituent pas une certification.
