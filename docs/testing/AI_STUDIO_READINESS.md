# ORION — dossier de préparation aux tests externes / AI Studio

## Objet et périmètre

Ce document définit les contrôles à effectuer sur la branche unifiée Web, Android, Kotlin partagé et Termux. Il ne constitue pas un rapport de réussite. Aucune ligne ne doit être marquée PASS sans preuve d'exécution, commit exact et environnement identifié.

**Branche candidate :** `orion-ultimate-remix1`

**Périmètre source :**
- client Web React/Vite et CORE TypeScript ;
- application Android Kotlin et intégrations natives ;
- bibliothèque partagée `orion-core` ;
- runtime Python Termux, scripts, mémoire, recherche, synchronisation et Kiwix ;
- documentation, tests et ressources locales.

AI Studio doit d'abord annoncer les capacités réelles de son environnement. Si aucun terminal, shell ou exécuteur de code n'est disponible, il peut effectuer un audit statique, mais il ne doit pas prétendre avoir exécuté les commandes.

## 1. Préconditions et outils

Référence de préparation : `docs/roadmap/ORION_V1_V10_MASTER_PLAN.md`, `docs/roadmap/ORION_CAPABILITY_RECOVERY_REGISTER.md` et `docs/roadmap/ORION_SOURCE_RECOVERY_INVENTORY.md`. Le plan directeur ne remplace pas les contrôles ci-dessous.


| Surface | Prérequis | Commandes prévues | État initial |
|---|---|---|---|
| Web principal | Node.js, npm | `npm install`, `npm run lint`, `npm test`, `npm run build` | À exécuter |
| Web secondaire | Node.js, npm | `cd web-client && npm install && npm run build` | Prototype isolé, à vérifier séparément |
| Kotlin partagé | JDK 17, Gradle compatible | `gradle :orion-core:test` | À exécuter |
| Android JVM | JDK 17, Gradle, SDK Android | `gradle :android-app:app:testDebugUnitTest` | À exécuter |
| Android APK | SDK 35, NDK 27.2.12479018, CMake 3.22.1 | `gradle :android-app:app:assembleDebug` | À exécuter |
| Android instrumenté | Émulateur ou appareil Android | tâches connectedAndroidTest pertinentes | À exécuter sur appareil |
| Termux | Python, pytest | `python -m compileall -q termux-runtime`, `python -m pytest termux-runtime/tests` | À exécuter |
| Ressources locales | Modèles, WASM, OCR, langues | vérification présence, taille, empreinte et chargement | À installer/vérifier |
| Services externes | Instances et accès de test autorisés | essais dédiés, secrets non exposés | Selon disponibilité |

Le dépôt ne fournit actuellement aucun Gradle Wrapper. Ne pas supposer que `./gradlew` existe. Les commandes Gradle supposent une installation Gradle compatible disponible dans l'environnement.

Les workflows GitHub Actions ne sont pas la voie de validation de cette campagne. Ne lancer, relancer ni consommer aucun workflow avant la compilation APK finale explicitement autorisée. Les résultats attendus doivent provenir de l'exécution AI Studio et des environnements matériels dédiés.

## 2. Instructions générales à l'exécutant

1. Identifier le commit exact et confirmer que l'arbre correspond à la branche candidate.
2. Lire `docs/INTEGRATION_BRANCH_MANIFEST.md`, le présent dossier, le guide Android–Termux et les documents d'architecture.
3. Inspecter les scripts et dépendances avant toute installation.
4. Exécuter les contrôles Web, Kotlin et Termux séparément ; ne pas confondre leur réussite.
5. Pour chaque commande, conserver la commande exacte, le code de sortie, la durée, les versions d'outils et les extraits de logs non sensibles.
6. Ne pas modifier le comportement produit pour faire passer un test. Toute correction doit être isolée, documentée et suivie d'une nouvelle exécution.
7. Ne pas créer de secrets, ne pas exposer de jetons, ne pas utiliser de données personnelles réelles et ne pas restaurer une sauvegarde sur le profil principal.
8. Si une capacité de l'environnement manque, inscrire **BLOQUÉ — environnement indisponible** au lieu de PASS.

## 3. Matrice CORE et architecture

- Vérifier que le CORE demeure l'autorité unique de routage, d'autorisation, d'ordonnancement et de validation.
- Vérifier que Qwen est un moteur linguistique facultatif, jamais l'identité ou l'autorité d'ORION.
- Vérifier les 32 domaines principaux : catalogue, gestionnaires, emplacements d'exécution et adaptateurs requis, séparément.
- Vérifier les 10 domaines spécialisés : activation à la demande, autorisation, retour au repos et absence de chargement permanent non requis.
- Vérifier les 12 groupes transversaux, les six espaces mémoire et les contrats d'intégration.
- Vérifier le séquencement des tâches, les limites de ressources et le plafond opérationnel d'une tâche active plus une en attente.
- Vérifier `OrionHeavyTaskCoordinator` : une seule tâche active, une seule en attente, rejet immédiat du surplus, réentrance et annulation sans exécution tardive.
- Vérifier que toutes les générations de modèle du CORE Android passent par le coordinateur ; l'extraction des documents, la sauvegarde/restauration manuelle, les snapshots WorkManager et les opérations de préparation/livraison sync utilisent maintenant le coordinateur process-wide. Vérifier les voies restantes et la portée limitée au processus Android courant.
- Vérifier que les actions inconnues, non autorisées ou sans adaptateur requis échouent de façon explicite et sûre.
- Vérifier que l'état affiché distingue « déclaré », « enregistré », « adaptateur injecté », « exécutable » et « validé par essai réel ».

## 4. Matrice Web et interfaces

- Exécuter lint, tests unitaires/intégration et build.
- Ouvrir les routes déclarées et vérifier navigation, affichage mobile, erreurs, états vides et chargement.
- Exécuter séparément le build de `web-client/` ; vérifier qu'il reste isolé et ne revendique pas de connexion CORE.
- Vérifier que chaque action visible appelle son gestionnaire réel et qu'un succès n'est affiché qu'après confirmation.
- Tester l'importation de documents : texte, Office, PDF natif, PDF scanné et images.
- Vérifier les limites de taille, de pages, les formats invalides, les ressources OCR absentes et les erreurs de parsing.
- Vérifier la vision avec image fournie ; aucun test ne doit activer la caméra implicitement.
- Vérifier les sorties WAV/WebM synthétiques sans les qualifier de studio audio/vidéo complet.
- Vérifier Home Assistant en lecture seule avec instance de test et permissions minimales.
- Vérifier `OrionStatisticsEngine` et `OrionStatisticsCapability`, ainsi que la validation des valeurs et les limites numériques.
- Vérifier `OrionTaskManager`, le stockage chiffré Android, l'écran natif Tâches et les confirmations à usage unique pour `tasks.create` et `tasks.complete`. Les échéances et rappels relatifs sont maintenant saisissables ; vérifier la planification via `OrionReminderScheduler`, la liaison via `tasks.attach_reminder` dans le registre CORE et l'annulation lors de la clôture. L'écran Rappels reste distinct.

## 5. Matrice Kotlin / Android

- Vérifier la configuration Gradle, les dépendances, les versions Kotlin/AGP et la compilation de `orion-core`.
- Exécuter les tests JVM disponibles.
- Si Android SDK/NDK/CMake sont disponibles, construire l'APK et exécuter les tests Android adaptés.
- Vérifier le routage Android vers CORE, la passerelle de modèle et le coordinateur Termux.
- Vérifier que l'écran Statistiques appelle le moteur déterministe et que les capacités statistiques/tâches sont enregistrées une seule fois.
- Vérifier les permissions, le stockage chiffré, la sauvegarde/restauration, les rappels et les états d'activité.
- Vérifier que caméra et microphone restent inactifs jusqu'à une demande explicite, avec état visible et arrêt possible.
- Vérifier sur appareil réel les performances, le démarrage, la mémoire, la compatibilité ABI et l'inférence locale. Un environnement cloud ne peut pas remplacer ces essais.

## 6. Matrice Termux

- Vérifier la syntaxe des scripts shell et la compilation syntaxique Python.
- Exécuter les tests pytest du runtime.
- Vérifier installation, mise à jour, verrouillage, transactions, rollback et préservation des données utilisateur.
- Vérifier le bridge local, les ports, les délais d'attente et les erreurs serveur/modèle.
- Vérifier qu'une réponse health ne vaut pas preuve d'inférence : effectuer une vraie génération uniquement dans un environnement disposant du modèle local et de ressources suffisantes.
- Vérifier la mémoire, le coffre privé, la recherche Web avec consentement, la synchronisation et Kiwix selon les dépendances réellement installées.
- Auditer `orion_agents.py` et ses tests, mais ne pas l'activer : une admission locale au processus limite maintenant à une mission active et une en attente ; vérifier les cas de concurrence/timeout et noter que le verrou inter-processus et le raccordement au CORE restent à réaliser.
- Vérifier le widget Termux et les raccourcis sur un appareil Android ; l'absence d'Android ne doit pas être présentée comme un succès.

## 7. Sécurité, confidentialité et résilience

- Aucune donnée personnelle réelle ou aucun secret ne doit être transmis à l'environnement AI Studio.
- Les écritures durables, l'apprentissage, les exports et les restaurations doivent respecter le consentement explicite.
- La mémoire PRIVATE doit rester isolée des espaces ordinaires.
- Tester les erreurs de permissions, les fichiers corrompus, les interruptions, les délais dépassés et les ressources absentes.
- Vérifier qu'aucune action externe sensible n'est exécutée automatiquement.
- Vérifier l'absence de clés, jetons, mots de passe ou données privées dans les logs et artefacts.

## 8. Services et capacités non simulables

- **Qwen / llama.cpp réel** : modèle et runtime local nécessaires.
- **Android natif** : SDK/NDK pour compilation ; émulateur/appareil pour les tests instrumentés.
- **Termux et widgets** : appareil Android avec Termux configuré.
- **Caméra/microphone** : matériel et permissions explicites.
- **Home Assistant** : instance dédiée et jeton temporaire à privilèges minimaux.
- **Kiwix** : stockage disponible, dépendances natives et catalogue accessible.
- **Transports collectifs** : aucun fournisseur ne doit être déclaré actif sans flux actuel, licence et couverture vérifiés.

Ces contrôles doivent être notés BLOQUÉS ou À EFFECTUER SUR APPAREIL si l'environnement AI Studio ne les fournit pas.

## 9. Archives et client Web secondaire

- Ne pas inclure `archive/branch-snapshots/` dans les commandes de build ou d'exécution ; auditer son contenu comme référence seulement.
- `web-client/` est une interface de présentation isolée sans API CORE. Ne pas la déclarer opérationnelle.
- Les documents statiques sous `android-app/app/src/main/assets/knowledge/` ne sont pas automatiquement indexés dans DATA.

## 10. Critères de décision

**Prêt pour audit AI Studio :** dépôt importé, commit identifié, instructions et matrice accessibles.

**Contrôles de code réussis :** lint, tests et build Web réussis ; tests Kotlin/Termux exécutés lorsque les outils sont disponibles ; anomalies bloquantes documentées.

**Prêt pour essais matériels :** builds disponibles, ressources installées, aucun blocage critique non résolu et plan d'essais appareil préparé.

**Validé en usage réel :** essais sur Android/Termux et services externes réalisés avec preuves.

Ne jamais transformer un contrôle indisponible en PASS. La validation AI Studio ne prouve pas automatiquement le fonctionnement sur le téléphone.

## 11. Rapport de campagne

- Commit exact :
- Environnement AI Studio et capacités d'exécution :
- Node / npm / navigateur :
- `npm run lint` :
- `npm test` :
- `npm run build` :
- Gradle / JDK :
- `orion-core:test` :
- Android unit tests :
- APK build :
- Tests instrumentés :
- Python / pytest :
- Tests Termux :
- Ressources modèles / OCR / vision :
- CORE / domaines / cycle de vie :
- Mémoire / sauvegardes / sécurité :
- Qwen / llama.cpp réel :
- Home Assistant :
- Kiwix :
- Essais sur appareil :
- Contrôles BLOQUÉS :
- Anomalies :
- Décision : AUDIT STATIQUE / TESTS PARTIELS / TESTS DE CODE RÉUSSIS / PRÊT POUR ESSAIS MATÉRIELS / VALIDÉ SUR APPAREIL

## 12. État initial de cette branche unifiée

La branche rassemble maintenant les fichiers Web, Android, Kotlin partagé et Termux. Cette consolidation est une opération d'arbre Git, pas une preuve de compatibilité entre les modules.

Aucun lint, test, build, APK, installation Android ou essai matériel n'a été exécuté par l'assistant lors de cette consolidation. Le statut de validation reste **EN ATTENTE — campagne AI Studio requise**.


## Changements d'intégration avant campagne
- L'écran Android Tâches a été ajouté et les mutations utilisent le registre de capacités CORE avec confirmation ponctuelle.
- L'extraction de documents Android utilise le coordinateur des opérations lourdes.
- L'extension d'agents Termux applique une admission bornée au niveau du processus Python, mais reste dormante et non raccordée au CORE.
- Aucun test, lint ou build n'a été exécuté par l'assistant après ces modifications. La campagne AI Studio doit vérifier la compilation et les tests avant tout statut PASS.


Vérifier que le worker de snapshot automatique renvoie `Result.retry()` sur saturation/interruption du coordinateur, sans classer ce refus comme une erreur d'E/S.
