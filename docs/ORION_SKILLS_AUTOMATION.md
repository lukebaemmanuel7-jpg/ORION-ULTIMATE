# ORION — Point 11 : automatisation et compétences

État de cette livraison : **fondation CORE ajoutée, raccordement applicatif et validation complète encore nécessaires**.

## 1. Objectif et architecture

Le point 11 fournit un registre de compétences typées, un moteur de correspondance déterministe, un coordinateur d'exécution soumis aux permissions et confirmations, ainsi qu'une politique commune pour les routines périodiques.

Le flux cible est :

1. L'utilisateur formule une demande écrite ou vocale.
2. Le moteur conversationnel identifie une intention; il ne transforme jamais un texte arbitraire en commande système.
3. Le registre cherche une compétence activée par correspondance exacte d'un déclencheur normalisé.
4. Une absence de correspondance est traitée comme une conversation normale; plusieurs correspondances produisent une ambiguïté et aucune action.
5. Le coordinateur vérifie la permission explicite de la capacité.
6. Une compétence en lecture seule peut être exécutée immédiatement.
7. Toute modification locale ou effet externe exige une confirmation explicite, ponctuelle et expirante.
8. L'adaptateur de plateforme exécute uniquement la capacité typée autorisée.
9. Le résultat est renvoyé à l'interface et peut être journalisé sans stocker inutilement le contenu privé.

## 2. Compétences intégrées au catalogue

Le catalogue Kotlin contient des définitions conservatrices :

| Compétence | Capacité | Risque |
|---|---|---|
| Consulter la mémoire | MEMORY_SEARCH | Lecture seule |
| Recherche Web | WEB_SEARCH | Lecture seule |
| Lire un document sélectionné | DOCUMENT_READ_SELECTED | Lecture seule |
| Créer un rappel | REMINDER_CREATE | Modification locale |
| Annuler un rappel | REMINDER_CANCEL | Modification locale |
| Enregistrer une information choisie | MEMORY_SAVE_EXPLICIT | Modification locale |
| État du modèle | MODEL_STATUS | Lecture seule |
| État de l'appareil | DEVICE_STATUS | Lecture seule |
| Lecture vocale | SPEAK_TEXT | Lecture seule |
| Ouvrir une application | OPEN_APP | Modification locale |

Ce catalogue décrit les compétences possibles, pas les capacités garanties d'un appareil. Un adaptateur doit confirmer la disponibilité réelle avant de déclarer une compétence utilisable.

## 3. Registre et déclencheurs

- Identifiant stable et version de compétence.
- Nom et description bornés.
- Déclencheurs normalisés (accents, casse et ponctuation).
- Nombre de compétences, déclencheurs et arguments limité.
- Aucun chargement dynamique de code, script fourni par l'utilisateur, `eval`, shell ou commande libre.
- Correspondance exacte uniquement; pas de déclenchement par simple similarité.
- Plusieurs compétences sur une même phrase : résultat ambigu, donc aucune exécution.
- Compétence désactivée ou absente : refus fermé.

## 4. Permissions et confirmations

Les capacités nécessitent un droit explicite fourni par l'adaptateur de plateforme. Le droit est contrôlé une première fois à la demande puis à nouveau immédiatement avant l'exécution.

Les risques READ_ONLY, LOCAL_CHANGE, EXTERNAL_EFFECT et SENSITIVE sont distingués. Les compétences non READ_ONLY passent par le `VoiceActionConfirmationGate` existant :

- action identifiée et description présentée à l'utilisateur;
- confirmation affirmative explicite;
- refus explicite ou annulation;
- réponse ambiguë : attente, sans exécution;
- expiration après 30 secondes par défaut;
- confirmation à usage unique;
- aucune action exécutée par le gate lui-même.

Le coordinateur n'exécute jamais une action si la permission a été révoquée entre la demande et la confirmation.

## 5. Arguments, répétitions et erreurs

- Arguments typés par compétence, nombre et longueur bornés.
- Les adaptateurs doivent valider à nouveau chaque argument avant d'utiliser une API système.
- Identifiant de requête pour éviter une répétition accidentelle dans la fenêtre récente.
- Résultats explicites : succès, refus ou échec; aucune réussite fictive.
- Une exception d'adaptateur est convertie en échec contrôlé.
- Les adaptateurs ne doivent pas journaliser les contenus de documents, messages ou données personnelles par défaut.

## 6. Routines et automatisation

La politique `OrionAutomationPolicy` valide les règles périodiques et détermine si elles sont dues :

- intervalle minimum de 15 minutes et maximum d'un an;
- date de création et dernière exécution cohérentes;
- compétence existante, activée et compatible;
- seules les compétences strictement READ_ONLY sont admissibles à une exécution sans présence;
- toute modification locale, action externe ou action sensible reste bloquée en arrière-plan et doit repasser par une interaction au premier plan et une confirmation.

Les rappels Android existants (`ReminderScheduler`, `ReminderReceiver`, `ReminderBootReceiver`) sont conservés : persistance locale, restauration au redémarrage et notification. Ils ne sont pas remplacés par un second système concurrent.

Les sauvegardes WorkManager existantes restent distinctes des routines de compétences. Elles ne doivent pas être utilisées comme prétexte pour exécuter des commandes générales.

## 7. Équivalence Termux

Le module `termux-runtime/orion_skills.py` apporte le registre, les capacités allowlistées, la vérification de permission, le gate de confirmation et des résultats bornés. Il réutilise la normalisation et la politique de confirmation de `orion_voice.py`.

Il ne démarre pas le microphone, n'utilise pas le shell et n'exécute aucun script arbitraire. Le module vocal existant reste responsable de l'acquisition audio après consentement explicite.

## 8. Sécurité et confidentialité

- Pas d'exécution de texte libre en tant que commande.
- Pas d'accès silencieux aux fichiers ou notifications.
- Lecture de documents limitée à une sélection explicite.
- Enregistrement mémoire seulement après demande explicite.
- Pas de messages, appels, paiements, achats, suppression globale, modification de sécurité ou action irréversible dans le catalogue initial.
- Les intégrations Android sensibles (Accessibilité, Notification Listener) restent désactivées tant que l'utilisateur ne les active pas lui-même dans Android.
- Les tâches périodiques ne doivent pas contourner les permissions, les confirmations ou les contraintes de ressources.
- L'absence d'un état de permission ou d'une capacité fiable signifie refus.

## 9. Fichiers ajoutés

- `orion-core/.../OrionSkillAutomation.kt` : registre, types de compétence, coordinateur, confirmations, catalogue intégré et politique des routines.
- `orion-core/.../OrionSkillAutomationTest.kt` : tests ciblés de correspondance, ambiguïté, permissions, confirmations et planification.
- `termux-runtime/orion_skills.py` : équivalent Termux.
- `termux-runtime/tests/test_orion_skills.py` : tests Python.
- `docs/ORION_SKILLS_AUTOMATION.md` : architecture, limites et contrats.

## 10. Éléments restant à raccorder

Cette livraison n'affirme pas que toutes les actions sont déjà utilisables depuis le chat Android ou le serveur Termux :

- le registre Kotlin n'est pas encore branché à `OrionCore.respond()` ni à l'interface de conversation;
- le coordinateur attend les adaptateurs Android réels pour chaque capacité;
- `orion_skills.py` n'est pas encore intégré au `brain.py` historique;
- la persistance des routines, l'écran de gestion et le Worker Android générique restent à réaliser;
- les déclencheurs planifiés ne doivent être activés qu'après persistance fiable, gestion des permissions et contrôle de ressources;
- l'exécution multi-appareils et la synchronisation relèvent du point 12.

## 11. Validation

Tests ajoutés mais **NOT RUN** dans cette session. Aucune compilation Gradle/Kotlin, aucun test Android instrumenté, aucun test sur Infinix X6725 et aucune validation réelle Termux n'ont été effectués. La suite GitHub Actions n'est pas considérée comme une preuve de validation tant qu'un job de compilation/test effectif n'a pas produit ses résultats.

Le point 11 constitue donc une fondation de sécurité et d'orchestration. Il ne doit pas être présenté comme un moteur d'automatisation entièrement raccordé tant que les éléments de la section 10 ne sont pas terminés.
