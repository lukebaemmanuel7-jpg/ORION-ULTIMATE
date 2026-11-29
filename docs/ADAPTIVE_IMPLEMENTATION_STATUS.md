# ORION — état d'implémentation de l'architecture adaptative

Dernière mise à jour de cette branche : 2026-11-29.

## Implémenté dans les sources

### CORE partagé (Kotlin/JVM)
- Contrat unique `RuntimeCapabilityProfile`, interface `CapabilityProfileProvider`, politique adaptative et `AdaptiveModelBroker` sans API Android/Windows/Linux dans le cœur.
- Le broker filtre les modèles par plateforme et budget mémoire/thermique; le mode MAXIMUM n'est jamais sélectionné automatiquement.

### Android
- Profil local en lecture seule : modèle de l'appareil, version Android/API, ABI, processeurs logiques, RAM totale/disponible, indicateur de pression mémoire, capacité totale et espace libre du volume applicatif, batterie, charge, mode économie d'énergie, état thermique et type de réseau.
- Détection informative du renderer GPU via un contexte EGL temporaire. Si la détection échoue, la valeur reste inconnue.
- Le statut NPU est explicitement « non exposé par une API Android universelle » ; aucune présence NPU n'est inventée.
- Le HUD actualise le profil à intervalle régulier et affiche le mode conseillé.
- La politique centrale de chargement GGUF estime une enveloppe mémoire (taille du fichier + marge runtime/contexte), garde une réserve pour le système et refuse le chargement si le budget mesuré est insuffisant ou si l'état thermique est critique.
- Le contexte est réduit à 512 tokens en mode ECO.
- Un modèle déjà chargé et inchangé n'est pas bloqué par la baisse normale de RAM disponible après son chargement.
- Le runtime llama.cpp actuel reste CPU-only. La détection d'un GPU ne signifie pas que l'inférence l'utilise.

### Windows / Linux / Termux
- Adaptateur JVM Windows/Linux isolé dans `desktop-runtime-jvm/`, hors du module partagé pour ne pas introduire les API JDK desktop dans l'APK Android. Le contrat commun `CapabilityProfileProvider` est implémenté côté Android et côté JVM desktop.
- Package Python standard-library dans `desktop-runtime/orion_platform/` pour Termux et les environnements Python Windows/Linux.
- Profil en lecture seule : OS, version, architecture, processeur, cœurs logiques, RAM, stockage libre, GPU détectable via sysfs Linux, batterie/température lorsque l'OS expose ces informations.
- Le profil n'effectue aucun test Internet et ne transmet aucune donnée.
- Politique portable de sélection du mode et d'estimation mémoire.
- Planification locale/distante : un nœud distant doit être joignable et déjà appairé. Le plan distant est marqué `remote_pending_approval` et exige une approbation avant tout transfert. Aucun transfert réseau n'est encore implémenté.

## Tests ajoutés, exécution non confirmée

- JUnit : huit tests Android (politique de ressources et garde-fous), quatre tests du broker partagé (sélection qualité/compatibilité, mémoire insuffisante, catalogue vide) et un test du profileur JVM desktop.
- Python unittest : onze tests (collecte locale du profil, modes, garde mémoire, refus des nœuds non appairés et approbation d'un nœud distant).
- **Statut d'exécution : NOT RUN dans cette session.** Aucun résultat de compilation Android, d'exécution JUnit ou de test Python n'est revendiqué.

## Non implémenté / portes restantes

- Compilation Gradle/NDK et essais sur Infinix X6725.
- Validation du profil sur plusieurs versions Android et plusieurs fabricants.
- Installateur, interface et service Windows natifs.
- Service Linux natif et intégration réelle du package Python au serveur ORION existant.
- Accélération GPU/NPU pour l'inférence ; les backends doivent être validés séparément par appareil.
- Appairage de nœuds, authentification mutuelle, transport chiffré, révocation et synchronisation réelle.
- Catalogue de modèles mesuré (RAM réelle, contexte, latence, licence, provenance) et calibration des estimations.

## Limites connues

- La mémoire disponible est un instantané qui peut changer immédiatement.
- L'estimation mémoire est un garde-fou initial, pas une garantie de chargement réussi. Les mesures réelles sur chaque runtime et modèle restent nécessaires.
- La présence d'un GPU ne prouve pas la compatibilité avec un backend d'inférence.
- Les données matérielles non exposées par une API stable restent « inconnues ».
- Les profils et politiques sont une fondation multiplateforme ; cela ne signifie pas que les installateurs et interfaces Windows/Linux sont déjà livrés.

## Statut honnête

- Sources Android adaptatives : **IMPLEMENTED — NOT BUILT**
- Package de profil Windows/Linux/Termux : **IMPLEMENTED — NOT EXECUTED**
- Tests automatisés : **ADDED — NOT RUN**
- APK sur Infinix : **NOT TESTED**
- Fédération réelle des appareils : **NOT IMPLEMENTED**
