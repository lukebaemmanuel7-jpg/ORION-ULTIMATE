# ORION — Point 11 : automatisation et compétences

État de cette livraison : **CORE, éditeur Android/Termux, permissions persistantes par compétence, configuration signée import/export, collecte multi-tour et historique d'audit ajoutés; raccordement du serveur Termux historique et validation complète encore nécessaires**.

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
- `android-app/.../AndroidOrionSkillRuntime.kt` : adaptateurs Android et point d'entrée de compétences.
- `android-app/.../OrionAutomationStore.kt`, `OrionAutomationScheduler.kt`, `OrionAutomationWorker.kt` : persistance, WorkManager et exécution périodique Android.
- `android-app/.../OrionCore.kt` et `MainActivity.kt` : intégration chat/diagnostic, interface des routines et écran COMPÉTENCES.
- `termux-runtime/orion_skills.py` : registre et gate Termux.
- `termux-runtime/orion_automation.py` : dépôt SQLite et exécuteur des routines dues.
- `termux-runtime/orion_skills_runtime.py` : façade Termux réunissant registre, permissions, confirmation et routines.
- `termux-runtime/tests/test_orion_skills.py`, `test_orion_automation.py` : tests Python.
- `docs/ORION_SKILLS_AUTOMATION.md` : architecture, limites et contrats.

## 10. Raccordements réalisés dans cette extension

### Android / CORE
- `AndroidOrionSkillRuntime.kt` adapte les capacités typées au contexte Android.
- `OrionCore.requestSkill(skillId, arguments)`, `resolveSkillConfirmation()` et `cancelPendingSkill()` exposent un point d'entrée commun à l'interface et à la voix.
- `OrionCore.respond()` route les phrases exactes de diagnostic « état de l'appareil » et « état du moteur IA » vers le registre. Les réponses de confirmation en attente sont traitées avant les autres intentions.
- Les adaptateurs opérationnels couvrent la recherche mémoire (en respectant le réglage de mémoire personnelle), la recherche Web, la création/annulation de rappels, l'enregistrement personnel explicitement demandé, l'état du modèle, l'état de l'appareil et l'ouverture d'une application par nom de paquet exact.
- Les actions qui modifient l'état passent par le gate de confirmation; les permissions sont revérifiées au dernier moment.
- La lecture de document utilise uniquement le dernier document choisi via SAF et analysé dans l'écran Documents; elle n'énumère aucun fichier et ne sauvegarde rien automatiquement.
- La synthèse vocale utilise le TTS Android en français si le moteur est initialisé et disponible; aucun audio n'est envoyé au réseau par cet adaptateur.
- Le catalogue reste conservateur. Les intégrations Accessibilité et Notification Listener ne sont pas activées automatiquement.

### Automatisations Android
- `OrionAutomationStore.kt` persiste les règles sous `files/data/automation/automation-rules.json`, avec écriture atomique, contrôle de chemin, validation stricte, maximum 32 règles et aucune suppression silencieuse si le fichier est corrompu.
- `OrionAutomationScheduler.kt` programme les tâches périodiques avec WorkManager, délai initial et contrainte batterie non faible.
- `OrionAutomationWorker.kt` exécute uniquement les contrôles locaux en lecture seule `device.status` et `model.status`; il ne charge jamais le modèle GGUF, ne fait pas de réseau et ne déclenche aucune modification.
- L'écran RAPPELS expose les deux routines, leur intervalle, activation/pause, dernière exécution et résultat. L'écran COMPÉTENCES permet de lancer les recherches mémoire/Web, enregistrer une information, créer/annuler un rappel et ouvrir une application avec confirmation. Les rappels ponctuels sont conservés.
- Les intervalles sont limités à 15 minutes–365 jours, conformément au planificateur Android.

### Termux
- `orion_skills.py` possède un dispatch de phrase, un refus d'ambiguïté, des identifiants de requête idempotents, un verrou local et une vérification de permission fail-closed.
- `orion_automation.py` ajoute un dépôt SQLite sous `data/automation/`, protégé par permissions de fichier, transactions, limite de règles et contrôle strict des deux capacités de diagnostic en lecture seule.
- `TermuxAutomationStore.run_due()` exécute les seules règles arrivées à échéance après validation de la compétence, de son risque et de sa capacité. Les exécutions sont réclamées transactionnellement avant appel pour éviter les répétitions après crash.
- `OrionTermuxSkillsRuntime` réunit les handlers typés injectés, le registre, la permission, le gate de confirmation et le runner d'automatisations.
- Ce module expose un point d'exécution périodique, mais ne crée pas de démon, cron ou job Termux caché.

## 11. Limites restantes, explicites

- Le dépôt de cette branche ne contient pas le serveur historique `brain.py`; l'adaptation directe au processus Termux installé sur le téléphone ne peut donc pas être vérifiée ni remplacée ici. L'orchestrateur Termux existant doit appeler le registre, `continue_arguments()` et `run_due()` lorsqu'il sera raccordé dans le point 13.
- L'éditeur Android et la façade Termux gèrent désormais l'activation/désactivation des compétences intégrées, les déclencheurs personnalisés et les autorisations persistantes par compétence. Les capacités et niveaux de risque restent immuables et allowlistés.
- Les capacités document sélectionné et TTS sont maintenant raccordées à la sélection SAF active et au TTS Android; leur disponibilité reste conditionnée à une extraction réussie et à l'initialisation du moteur vocal local.
- Les paramètres manquants sont recueillis en plusieurs tours côté Android CORE et Termux; les réponses invalides redemandent le champ, l'annulation est explicite et la collecte expire après 120 secondes.
- Termux persiste les règles et sait exécuter les tâches dues lorsqu'on appelle `run_due()`, mais le déclencheur périodique du processus hôte reste à intégrer sans créer de service caché.
- Un historique d'audit des compétences conserve l'heure, l'identifiant, la capacité, le risque, le résultat, la durée et les noms de paramètres, sans leurs valeurs; il est borné à 5 000 entrées/180 jours et exportable en JSONL. L'historique de routines conserve toujours le dernier résultat par règle.
- L'exécution fédérée entre appareils et la synchronisation relèvent du point 12.
- Les actions sensibles, paiements, envois de messages, achats, suppressions globales et actions irréversibles ne sont pas proposées dans le catalogue.


## 12. Validation

Tests ajoutés mais **NOT RUN** dans cette session. Aucune compilation Gradle/Kotlin, aucun test Android instrumenté, aucun test sur Infinix X6725 et aucune validation réelle Termux n'ont été effectués. La suite GitHub Actions n'est pas considérée comme une preuve de validation tant qu'un job de compilation/test effectif n'a pas produit ses résultats.

Le point 11 possède maintenant un raccordement Android réel pour le catalogue pris en charge, y compris document sélectionné et TTS, ainsi qu'un moteur Termux réutilisable. Il n'est pas déclaré intégralement achevé tant que l'hôte Termux installé, le déclencheur périodique Termux et les validations sur appareils ne sont pas raccordés.


## 13. Complément — collecte conversationnelle multi-tour (29/11/2026)

- Ajout de `OrionSkillArgumentCollector` dans le CORE partagé : collecte séquentielle des paramètres manquants pour recherche mémoire/Web, rappels, annulation de rappel, sauvegarde explicite, synthèse vocale et ouverture d'application.
- Les champs sont bornés et validés par compétence; les identifiants de paquet suivent une forme stricte, les délais sont numériques et bornés, et les champs de texte ont des limites distinctes.
- Une réponse vide ou invalide redemande le même champ; « annule/non/stop » annule la collecte. Expiration après 120 secondes; état uniquement en mémoire, sans persistance de paramètres sensibles.
- Android : `AndroidOrionSkillRuntime` utilise le collecteur pour les demandes directes et les phrases exactes; `OrionCore.respond()` route la réponse suivante vers la collecte avant l'interprétation conversationnelle générale. Une fois les paramètres complets, la demande revient au coordinateur habituel et conserve les confirmations obligatoires.
- Le document sélectionné, le statut du modèle et le statut de l'appareil n'exigent pas de paramètre.
- Tests Kotlin/JVM ajoutés pour l'ordre des champs, les valeurs invalides, la reprise, l'annulation, l'expiration et les noms de paquet. **ADDED / NOT RUN**.
- Cette collecte ne constitue pas encore un éditeur de compétences ni un système d'alias personnalisés persistants; ces fonctions restent à développer. Le parcours Termux historique n'est pas encore raccordé à ce collecteur.
- Aucun build Gradle/Android/NDK, aucune exécution Python/Termux, aucun test instrumenté ni validation sur Infinix X6725 n'a été effectué.


### Parité Termux — collecte multi-tour (29/11/2026)
- Ajout de `SkillArgumentCollector` Python, avec les mêmes compétences, validations de champs, limites et expiration de 120 secondes.
- `OrionTermuxSkillsRuntime.request()` et `handle_phrase()` démarrent la collecte; `continue_arguments()` transmet les paramètres complets au gate de permission/confirmation; `cancel()` annule collecte et confirmation.
- Test Python ajouté pour le parcours complet demande → question → réponse → exécution par handler typé. **ADDED / NOT RUN**.
- Le serveur Termux historique `brain.py` n'est toujours pas présent dans cette branche; le runtime est prêt à être appelé par l'hôte, mais le raccordement du serveur installé sur le téléphone reste au point 13.

- Durcissement complémentaire Termux : sérialisation des échanges multi-tour par verrou réentrant et conservation de l'identifiant de requête initial jusqu'à l'exécution, afin que la protection anti-doublon couvre aussi les demandes avec paramètres collectés en plusieurs messages. Test ajouté, **NOT RUN**.


## 14. Éditeur persistant, autorisations et export/import signé (complément 29/11/2026)

### Configuration des compétences
- Seules les dix compétences intégrées peuvent être configurées; l'import ne peut pas ajouter une capacité, un niveau de risque, du code ou un script.
- Activation/désactivation individuelle et déclencheurs personnalisés (1 à 24 par compétence, 100 caractères chacun); les identifiants, capacités et niveaux de risque restent définis par le catalogue de confiance.
- Permissions explicites et persistantes par compétence, retirables à tout moment. Le runtime exige à la fois l'autorisation de la compétence et la permission système/plateforme correspondante. Les permissions sont revérifiées au moment de la confirmation et avant exécution.
- Android : `OrionSkillSettingsStore.kt` stocke sous `files/data/skills/` via `AtomicFile`, valide les chemins et les schémas, et est raccordé à l'éditeur de l'écran COMPÉTENCES.
- Termux : `orion_skill_config.py` stocke `data/skills/skill-settings.json` avec permissions de fichiers restrictives, écriture atomique, validation stricte et refus des chemins symboliques; la façade expose `set_skill_enabled`, `set_skill_triggers`, `grant_skill`, `revoke_skill` et `refresh_registry`.

### Transfert signé de configuration
- Format versionné `orion-skill-config`, payload JSON borné, sel aléatoire 16 octets, PBKDF2-HMAC-SHA256 (310 000 itérations), clé 256 bits et HMAC-SHA256.
- Export et import demandent une phrase secrète de 12 à 256 caractères; la signature est vérifiée en temps constant avant validation et remplacement atomique de la configuration.
- Les bundles Android et Termux partagent le même format cryptographique; l'import conserve uniquement les réglages autorisés des compétences intégrées. Il ne s'agit pas d'un chiffrement du bundle : il garantit l'intégrité et l'authenticité par possession de la phrase secrète.

### Audit et confidentialité
- Historique des exécutions avec horodatage, compétence, capacité, risque, état, durée et noms des champs fournis; aucune valeur de requête, texte mémoire, nom de document ou contenu sensible n'est journalisé.
- Limites : 5 000 événements maximum, rétention de 180 jours, export JSONL borné.
- Android : fichier JSON atomique sous `files/data/skills/skill-audit.json`.
- Termux : SQLite sous `data/skills/skill-audit.sqlite3`, transactions, fermeture déterministe des connexions et permissions de fichier restrictives.
- L'écran COMPÉTENCES Android expose l'éditeur, l'octroi/révocation, le transfert signé par copier-coller et l'export de l'historique. La façade Termux expose les mêmes fonctions programmatiquement.

### Tests ajoutés
- Python : persistance des permissions, activation/désactivation, alias, transfert signé, détection de falsification, confidentialité de l'audit, révocation avant confirmation et collecte multi-tour.
- Android instrumenté : persistance, alias, autorisations, import/export signé, détection de falsification et audit sans valeurs de paramètres.
- Tous ces tests sont **ADDED / NOT RUN**; aucune compilation ni validation appareil n'est revendiquée.


## 14. Compléments de clôture du point 11 (29/11/2026)

### Éditeur et configuration persistante
- Android : `OrionSkillSettingsStore` stocke les réglages dans `files/data/skills/skill-settings.json` avec écriture atomique, validation de schéma, refus des liens symboliques et limites strictes.
- L'écran COMPÉTENCES permet d'activer/désactiver les compétences intégrées, de modifier leurs déclencheurs (1 à 24 par compétence, normalisés et sans doublons), et d'accorder/révoquer une autorisation explicite par compétence. Les capacités et niveaux de risque ne sont pas éditables.
- Termux : `SkillConfigurationStore` fournit les mêmes réglages persistants et les méthodes `set_skill_enabled`, `set_skill_triggers`, `grant_skill`, `revoke_skill`, `skill_settings`.
- Une modification de configuration annule les confirmations et collectes d'arguments en attente; la révocation d'une autorisation annule aussi la demande Termux en cours.
- Le catalogue reste fermé aux scripts et compétences arbitraires. Seules les compétences intégrées typées peuvent être activées/configurées.

### Transfert de configuration
- Import/export de bundles authentifiés par passphrase, PBKDF2-HMAC-SHA256 (310 000 itérations) et HMAC-SHA256; format JSON canonique partagé entre Android et Termux.
- Vérification de l'enveloppe, du format, de la version, du sel, de la signature, de la taille, du schéma et des déclencheurs avant remplacement de la configuration.
- Le bundle assure l'authenticité/intégrité pour les détenteurs de la passphrase; il ne s'agit pas d'une signature asymétrique à clé publique. La passphrase doit être conservée séparément du bundle.

### Audit des compétences et des routines
- Journal des compétences sur Android et Termux : compétence, capacité, risque, statut, durée et noms des paramètres uniquement. Les valeurs de requêtes, documents, contenus mémoire et autres arguments ne sont pas enregistrés.
- Rétention bornée à 5000 événements / 180 jours et export JSONL.
- Historique d'automatisation ajouté : Android dans `data/automation/automation-history.json`; Termux dans la table SQLite `run_events`. Chaque exécution conserve l'heure, l'identifiant de règle, la compétence, le statut et un message borné.
- L'écran RAPPELS Android expose l'export des 500 dernières exécutions. La façade Termux expose `automation_history()` et `export_automation_history()`.
- Une routine Android exige désormais une autorisation explicite de la compétence lors de sa création et recontrôle cette autorisation juste avant l'exécution en arrière-plan. Une révocation bloque donc les exécutions futures.

### Limites restantes, non masquées
- Le serveur Termux historique `brain.py` installé sur le téléphone n'est pas inclus dans cette branche. Le raccordement du runtime, du collecteur multi-tour et du déclencheur périodique au serveur réel reste au point 13.
- La façade Termux ne lance aucun démon ni cron caché : l'hôte doit appeler explicitement `run_due_automations()`.
- Le catalogue ne permet pas de créer du code de compétence personnalisé; seuls les déclencheurs et l'activation des compétences intégrées sont personnalisables. C'est une limite de sécurité volontaire.
- Les tests de configuration, de transfert signé, d'audit et d'historique ont été ajoutés ou étendus, mais restent **ADDED / NOT RUN** dans cette session.
- Compilation Android/Gradle, tests instrumentés, exécution Python/Termux sur téléphone et validation sur Infinix X6725 restent **NOT RUN / NOT TESTED**.

### Vérifications supplémentaires ajoutées
- Le format canonique de bundle est désormais couvert des deux côtés : Android instrumenté et Termux vérifient le même payload JSON ordonné.
- Le collecteur Termux annule aussi une collecte multi-tour si le droit correspondant est révoqué; les confirmations ambiguës restent en attente au lieu d'être perdues.
- Le gate Kotlin et le gate Termux ont un test explicite garantissant qu'une réponse ambiguë ne lance rien et conserve la confirmation en attente.
- Dernier inventaire de tests : **13 Kotlin/JVM CORE + 6 Android instrumentés + 19 Python compétences + 6 Python configuration + 9 Python automatisations = 53 tests ajoutés/présents, tous NOT RUN**.
