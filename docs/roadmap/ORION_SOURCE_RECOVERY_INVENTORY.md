# ORION — inventaire vérifié des sources récupérables

Date : 2026-12-24  
Branche : `orion-ultimate-remix1`  
Arbre inspecté : commit source `6bb2f41363919028c776d856934de81ce08c8295` (avant les deux commits documentaires de la feuille de route).

## 1. Comptage de l'arbre Git

L'arbre récursif GitHub a retourné 2 149 fichiers (arbre non tronqué).

| Zone | Fichiers | Fichiers correspondant à des tests |
|---|---:|---:|
| `src/` | 108 | 38 |
| `android-app/` | 166 | 63 |
| `orion-core/` | 212 | 97 |
| `termux-runtime/` | 157 | 77 |
| `web-client/` | 12 | 0 |
| `archive/branch-snapshots/` | 1 291 | 104 |

Le classement « correspondant à des tests » est une détection par chemin/nom de fichier ; ce n'est pas un décompte de tests réussis ni nécessairement de cas de test individuels. Les totaux par zone peuvent inclure des ressources, de la configuration et de la documentation.

Détails complémentaires :
- `src/core/` : 44 fichiers TypeScript source.
- `termux-runtime/` : 67 fichiers Python hors dossier de tests et 7 scripts shell.
- `android-app/app/src/main/` : 87 fichiers Kotlin.
- `android-app/app/src/test/` : 38 fichiers Kotlin de tests JVM.
- `android-app/app/src/androidTest/` : 25 fichiers Kotlin de tests instrumentés.
- `archive/branch-snapshots/` : 1 291 fichiers d'archives historiques ; ces sources ne sont pas des modules actifs par défaut.

## 2. Sources actives repérées

### CORE TypeScript et architecture
- `src/core/OrionCore.ts`
- `src/core/OrionMainDomainCatalog.ts`
- `src/core/OrionMainDomainExecutors.ts`
- `src/core/OrionArchitectureRuntime.ts`
- `src/core/OrionArchitectureRegistry.ts`
- `src/core/OrionArchitectureContracts.ts`
- `src/core/OrionCapabilityTraceability.ts`
- `src/core/OrionMasterAgent.ts`
- `src/core/OrionTaskManager.ts`
- `src/core/OrionUnifiedSearchEngine.ts`
- `src/core/OrionIntelligentMemory.ts`
- `src/core/OrionScienceEngine.ts`
- `src/core/OrionDocumentParser.ts`
- `src/core/OrionKiwixLibrary.ts`

Le catalogue définit 32 domaines principaux et des contrats d'exécution. Le code `OrionMainDomainExecutors.ts` distingue explicitement l'emplacement d'exécution, le gestionnaire raccordé, l'autorisation et l'état exécuté. Le constructeur `OrionCore` assemble des gestionnaires pour de nombreux domaines ; plusieurs adaptateurs restent optionnels et leur absence doit être signalée comme indisponibilité, pas comme réussite.

### Android Kotlin
- CORE et spécialistes : `OrionCore.kt`, `OrionBuiltInSpecialists.kt`, `OrionMasterAgent.kt`.
- Routage modèles : `OrionModelGatewayRouter.kt`, `LocalModelLibrary.kt`, `NativeGgufModelGateway.kt`, `TermuxQwenModelGateway.kt`.
- Mémoire : `AndroidEncryptedOrionMemoryRepository.kt`, `AndroidEncryptedOrionDataRepository.kt`, dépôts mémoire structurés.
- Recherche/connaissances : `OrionUnifiedSearchEngine.kt`, fournisseurs Wikipédia, Bing RSS et DuckDuckGo, `OrionSeshatKnowledgeService.kt`.
- Sciences : `OrionThothScientificEngine.kt`, `OrionStatisticsEngine.kt`.
- Documents : `OrionOfficeDocumentParser.kt`, `AndroidDocumentOcr.kt`.
- Automatisation et tâches : `OrionAutomationEngine.kt`, `OrionReminderScheduler.kt`, `AndroidOrionAgentRuntime.kt`.
- Sauvegarde/synchronisation : gestionnaires de sauvegarde, transports HTTPS, vérificateurs ACK, stores Android Keystore.

La présence de ces classes ne prouve pas que chaque fonction est exposée dans l'interface ou activée sur l'appareil.

### Runtime Termux Python
- CORE et runtime : `orion_core.py`, `orion_runtime.py`, `orion_termux_runtime.py`.
- IA locale : `orion_adaptive_qwen.py`, `orion_qwen_supervisor.py`.
- Mémoire : `orion_memory.py`, `orion_memory_crypto.py`, `orion_memory_service.py`.
- Recherche : `orion_web_research.py`, `orion_web_evidence.py`, `orion_termux_web.py`.
- Connaissances : `orion_knowledge_library.py`, `orion_offline_book_library.py`, `orion_kiwix_catalog.py`, `orion_kiwix_native.py`.
- Documents : `orion_documents.py`, `orion_termux_document_adapters.py`.
- Agents et automatisation : `orion_agents.py`, `orion_automation.py`, `orion_skills.py`, `orion_skills_runtime.py`.
- Voix : `orion_voice.py`, `orion_voice_adapter.py`.
- Synchronisation : modules `orion_sync_*`, fédération et magasins de clés.
- Installation et sécurité : `deploy_orion_runtime.sh`, `install_orion_widget.sh`, `run_termux_checks.sh`, verrouillage d'instance et fournisseurs de clés.

Le guide de validation Termux décrit une suite locale, mais elle doit être exécutée dans le clone isolé avant toute promotion de version.

## 3. Limites connues de l'inventaire

1. L'inventaire est une lecture de l'arbre Git et de fichiers source ciblés ; aucun build, test ou essai matériel n'a été exécuté pendant cette étape.
2. Les archives historiques doivent être analysées individuellement avant toute récupération. Ne jamais les copier en bloc dans les chemins actifs.
3. Le projet `web-client/` est documenté comme prototype isolé, sans contrat CORE/API complet.
4. Le manifeste de consolidation indique que les tests ajoutés pendant la consolidation historique n'ont pas tous été exécutés.
5. L'application Android et les bibliothèques Kotlin exigent une validation Gradle/JDK/SDK ; les tests instrumentés exigent un appareil ou émulateur.
6. Le runtime Termux doit être testé sur l'appareil réel pour les permissions, ressources, widgets, modèles et chemins Android.
7. Le serveur ORION V2 sur `orion-server-foundation` est un chantier séparé ; ne pas fusionner ses sources ou ports dans cette branche sans plan d'intégration spécifique.

## 4. Ordre de récupération concret

1. **CORE et orchestration** : comparer les contrats TypeScript, Kotlin et Python ; désigner les propriétaires et éviter les CORE concurrents.
2. **Moteurs IA** : réutiliser le routeur et le broker adaptatif ; vérifier les états indisponible/occupé et le repli local.
3. **Mémoire** : raccorder les dépôts chiffrés au consentement ; pas de migration automatique de l'ancienne base.
4. **Recherche et Kiwix** : raccorder les fournisseurs et la bibliothèque avec provenance, limites et consentement.
5. **Sciences** : relier les moteurs déterministes et leurs tests de référence.
6. **Documents** : connecter les parseurs et adaptateurs avec limites de taille et formats.
7. **Voix et multimodalité** : conserver microphone/caméra désactivés par défaut.
8. **Android/agents/automatisation** : vérifier permissions, journalisation, confirmation et révocation.
9. **Synchronisation hybride** : auditer le protocole, la gestion des clés, l'anti-rejeu et le repli local.

## 5. Statut de livraison

Cet inventaire est un résultat de récupération statique. Il rend les sources localisables et prioritaires ; il ne transforme aucun composant historique en capacité validée. Chaque module doit ensuite passer par intégration CORE, tests ciblés, tests de régression et validation sur Termux/appareil.
