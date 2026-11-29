# ORION — audit architectural transversal après les moteurs 23–33

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
Périmètre : sources et documentation présentes au HEAD audité. Audit statique uniquement; aucune exécution de test ou de build n'est revendiquée.

## 1. Décision de séquencement

La prochaine étape n'est **pas** d'ajouter immédiatement un numéro de module 35. Le plan précédent exige d'abord un audit transversal des points existants, puis l'identification des capacités réellement absentes. Les moteurs 23–33 ajoutent des contrats et politiques au CORE, mais leurs adaptateurs et chemins utilisateur ne sont pas tous opérationnels.

Les capacités déjà présentes doivent être raccordées et validées avant de créer un moteur concurrent. Les sources historiques et les fonctions existantes restent à préserver.

## 2. Carte de couverture constatée

| Domaine / points | Présence source observée | Verdict statique |
|---|---|---|
| CORE conversationnel, mémoire, connaissances, documents, voix et tâches historiques (points 1–5 selon le socle existant) | Sources Android, Termux et références historiques présentes; le détail varie selon la plateforme | EXISTE, couverture E2E non démontrée |
| 6 — Mémoire universelle | Contrats communs, adaptateurs Android chiffré, fichier JVM/Termux, service Python, index et politiques de graphe/rétention/transfert | PARTIEL : ponts, parité binaire, index réellement branché partout, migration et tests multi-processus à finaliser |
| 8 — Recherche Web / acquisition | Clients et politiques d'évidence présents | PARTIEL : transport HTTP avec défense SSRF/DNS/TLS complète, redirections et tests adversariaux restent des portes explicites |
| 9 — Documents / OCR / traduction | Pipeline documentaire et composants Android présents | PARTIEL : corpus de référence, limites adversariales, qualité OCR/PDF et parcours complet à valider |
| 11 — Compétences / automatisation | Registre, runtime Android/Termux, configuration, confirmations et stockage présents | PARTIEL : déclencheur périodique Termux autorisé, reprise, annulation et tests de cycle de vie à valider |
| 12 — Fédération | Identités, invitations, preuves, confiance, consentement, anti-rejeu et conflits définis; magasins de confiance Android/Termux présents | PARTIEL : accord de clés/session, transport concret, journal de sync, lots/reprise et fusion par domaine manquants |
| 13 — Termux | CLI, mémoire, documents, voix, skills, recherche, fédération et raccourci script présents | PARTIEL : raccordement du point d'entrée historique, contrat Qwen, Termux:API, Widget et migration sur appareil non validés |
| 14 — CI / intégration / release | Workflows et documentation de validation présents | BLOCKED : obtenir des jobs qui exécutent réellement les étapes, rapports reproductibles et validation complète avant release |
| 15 — Vision | validation d'image/OCR et politique partagée présentes | PARTIEL : interprétation sémantique multimodale et intégration conversationnelle non raccordées |
| 16 — Traduction | moteur et adaptateurs présents | PARTIEL : qualité et intégration vocale/document à valider |
| 17 — Planning | moteur et règles présentes | PARTIEL : persistance/calendrier/adaptateurs E2E |
| 18 — Communication | contrats et compétences existants | PARTIEL : fournisseurs réels SMS/e-mail/WhatsApp absents ou non validés; aucun envoi simulé ne doit être présenté comme réel |
| 19 — Search | moteur de recherche et acquisition existants | PARTIEL : recherche locale/Web unifiée et parcours sur appareil à valider |
| 20 — Learning | politiques et dépôt d'apprentissage présents | PARTIEL : approbation UI et réglages persistants intégralement raccordés à valider |
| 21 — Security | politiques, chiffrement et confiance présents | PARTIEL : audit runtime, intégration des clés et instrumentation multi-plateforme |
| 22 — Device Manager | profilage adaptatif et broker présents | PARTIEL : GPU/NPU spécifiques, mesures réelles et calibration thermique |
| 23–33 — Plugin, Update, Backup, Resource, Notification, Event, Workflow, Identity, API Gateway, Recovery, Evaluation | Implémentations de politique/contrats et façade CORE ajoutées | PARTIEL : plusieurs adaptateurs d'exécution, persistance, transport et intégrations plateformes ne sont pas fournis |

## 3. Lacunes transversales prioritaires

### A. Validation reproductible — BLOQUANT
- Aucun résultat complet CORE/JUnit, Python/unittest, Android/Kotlin/JNI/NDK ne peut être marqué PASS sur la base des éléments disponibles.
- Les runs GitHub Actions sans étapes effectives sont BLOCKED, pas des échecs de code.
- Il faut une voie locale reproductible documentée et des artefacts de rapports/logs.

### B. Contrats partagés vers adaptateurs concrets — PRIORITÉ CRITIQUE
- Les moteurs 23–33 ne disposent pas tous d'adaptateurs Android, Termux et desktop.
- Le Notification Engine doit être relié aux notifications natives; Event Engine à une stratégie de livraison durable/ordonnée lorsque nécessaire; Workflow Engine à un exécuteur persistant avec reprise/annulation; Plugin Engine à un sandbox et à un cycle d'approbation/révocation; Update Engine à une vérification de signature et un installateur transactionnel; Backup Engine aux vrais stores/schedulers; API Gateway à un transport local sécurisé; Recovery Engine à des actions réelles approuvées.
- Ne pas activer l'exécution de code plugin arbitraire ou téléchargé. Le registre/manifest ne constitue pas un sandbox.

### C. Un seul CORE et un seul modèle de données
- Les flux Android, Termux et desktop doivent appeler les mêmes contrats et partager le même schéma portable sans créer une seconde identité, une seconde mémoire ou des moteurs concurrents.
- Les chemins legacy doivent être migrés par copie, prévalidation, aperçu, approbation et vérification; jamais par remplacement silencieux.
- La parité Kotlin/Python doit être démontrée par des fixtures communes pour les formats portables.

### D. Sécurité des données et de la fédération
- Distinguer intégrité (hash), authenticité (signature) et confidentialité (chiffrement).
- Les clés privées restent locales; appairage et clés de session exigent une construction standard auditée, rotation/révocation et confirmation bilatérale.
- Pas de synchronisation tant que transport, consentement par domaine, reprise idempotente et conflits ne sont pas intégrés.
- Les adaptateurs de fichiers doivent résister aux liens symboliques, courses, interruption et récupération; SAF ne doit pas être assimilé à un filesystem atomique.

### E. Expérience utilisateur / cycle de vie
- Chaque capacité doit exposer un état stable (READY, DEGRADED, UNAVAILABLE, UNSUPPORTED, BLOCKED) et une raison compréhensible.
- Une panne de voix, réseau, GPU, nœud distant ou modèle ne doit pas faire tomber le CORE.
- Les actions sensibles requièrent permission et confirmation au moment d'exécution, pas uniquement à l'installation ou à la configuration.

## 4. Capacités candidates pour les extensions futures — numérotation non attribuée

Ces domaines sont des candidats issus des lacunes observées; ils ne sont **pas** encore des modules officiels 35+ et ne doivent pas être développés en doublon des moteurs existants.

1. **Runtime Integration & Lifecycle** — cycle de vie unifié des adaptateurs, état des capacités, démarrage/arrêt, health checks, annulation et repli.
2. **Secure Session & Transport** — accord de clés standard, canal mutuellement authentifié, découverte locale et transport chiffré inter-nœuds.
3. **Model Provider Runtime** — contrats concrets multi-backends, chargement/déchargement, streaming, timeout, annulation, mesure et fallback.
4. **Observability & Diagnostics** — journaux structurés expurgés, traces corrélées, métriques ressources, rapports de santé et export de diagnostic sans secrets.
5. **Quality & Release Gate** — matrice de tests multi-plateforme, compatibilité/versionnement, SBOM/provenance, artefacts reproductibles et portes de publication.

Avant d'attribuer des numéros, vérifier que chaque domaine n'est pas déjà couvert par un composant existant ou une évolution de 1–33.

## 5. Ordre de correction recommandé

1. Débloquer la validation reproductible et obtenir au moins une compilation/test JVM réel; ensuite Python, puis Android/NDK.
2. Raccorder et tester les composants de stockage/mémoire communs et les chemins de données portables.
3. Terminer les adaptateurs des moteurs 23–33 dans le CORE puis Android/Termux/desktop, sans dupliquer les politiques.
4. Finaliser les flux des points 8, 9, 11, 12 et 13 selon leurs portes de sécurité.
5. Exécuter les scénarios d'intégration et de non-régression, puis valider l'Infinix X6725 Android 15.
6. Seulement après cette couverture, figer la liste et la numérotation des éventuels modules supplémentaires.

## 6. Statut de preuve

- Lecture statique des arbres de sources et des documents d'architecture/progression : EFFECTUÉE.
- Inventaire des points 6, 8, 9, 11–14 et 15–33 : EFFECTUÉ au niveau documentaire/source.
- Audit exhaustif ligne par ligne de chaque fichier et de chaque dépendance : NON EFFECTUÉ.
- Compilation, tests JUnit/Gradle, tests Python, build Android/NDK : NOT RUN / BLOCKED selon disponibilité des runners.
- Android réel, Termux réel, Windows/Linux réels, transport réseau et scénario utilisateur bout en bout : NOT TESTED.
- PR #12 : à maintenir en brouillon; aucune fusion, publication APK ou modification de main n'est autorisée par cet audit.

**Conclusion :** le prochain chantier de développement doit être la finalisation opérationnelle et l'intégration des moteurs existants, pas l'ajout prématuré d'une nouvelle série de modules. Les candidats 35+ restent non numérotés jusqu'à ce que les doublons soient éliminés et les portes des modules actuels franchies.
