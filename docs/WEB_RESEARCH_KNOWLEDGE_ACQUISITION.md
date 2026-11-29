# ORION — Recherche Web et acquisition de connaissances (Point 8)

## Objectif

Ajouter une chaîne de recherche hors ligne par défaut, avec fournisseur interchangeable, résultats bornés, provenance, déduplication, classement, cache et règles explicites de conservation. Le moteur ne doit jamais présenter un résultat non vérifié comme une vérité garantie.

## Architecture ajoutée

- `ResearchQueryPlanner` extrait une requête utile des formulations « cherche/recherche sur internet/le web » et refuse les requêtes vides ou excessivement longues.
- `WebSearchProvider` est un contrat indépendant du fournisseur; aucune clé API n'est codée en dur.
- `WebResearchService` borne les résultats, titres, extraits, nombre d'entrées, classe les résultats par recouvrement lexical, déduplique les URL canoniques et empreintes de contenu, puis met les résultats en cache avec expiration.
- `ResearchSourceUrlPolicy` accepte uniquement les URL HTTPS sans identifiants, refuse les hôtes locaux et les IP littérales, retire les paramètres de suivi et les fragments.
- `KnowledgeAcquisitionPolicy` refuse l'enregistrement automatique par défaut : il faut une sélection explicite ou un réglage d'auto-conservation activé, avec un seuil minimal de pertinence.

## Sécurité et confidentialité

- Les résultats d'un fournisseur sont des données non fiables. Le service ne télécharge pas les pages arbitraires et ne suit aucun lien automatiquement.
- Tout futur composant de récupération de pages devra revalider chaque redirection, résoudre les DNS et refuser toute adresse privée, locale, link-local, multicast ou réservée avant connexion; limites strictes de taille, durée et débit obligatoires.
- Aucune clé de fournisseur n'est incluse dans le dépôt. Les secrets devront être injectés via le stockage sécurisé Android/Termux et ne jamais apparaître dans logs, prompts ou sauvegardes.
- Les résultats conservés doivent inclure URL canonique, fournisseur, date de collecte, date de publication si connue, empreinte, extrait et score; la provenance doit rester attachée à chaque connaissance.
- L'auto-sauvegarde est désactivée par défaut. Pas de crawling massif ni de collecte de données personnelles.

## Intégration et limites actuelles

- Le noyau Kotlin/JVM et le runtime Python Termux reçoivent des contrats compatibles.
- Android réutilise le client existant DuckDuckGo HTML → DuckDuckGo Lite → Bing RSS, désormais enveloppé par le pipeline commun de validation, canonicalisation, déduplication, classement et cache. Les appels restent déclenchés depuis l'écran Web ou le chat sur un dispatcher IO; les redirections HTTP sont refusées et les réponses sont bornées à 3 Mio / 8 secondes.
- Termux dispose d'un adaptateur DuckDuckGo HTML optionnel sans clé, à origine HTTPS fixe, sans suivi de redirection, avec plafond de 1 Mio, délai de 8 secondes et limitation de débit. Le module reste opt-in et n'est pas encore raccordé au serveur historique brain.py; l'intégration opérationnelle au serveur appartient au point 13.
- La récupération du contenu intégral des pages, l'analyse HTML, les politiques robots/ToS propres à chaque fournisseur et la vérification factuelle multi-sources restent à développer.
- Le chat et l'écran Recherche Web Android passent désormais par le pipeline commun; les résultats pertinents peuvent être enregistrés dans le domaine KNOWLEDGE uniquement après pression explicite sur « Enregistrer ».
- L'auto-enregistrement reste désactivé par défaut. Le service vocal Android partage le même CORE et le même fallback Web; seul le serveur Termux historique reste à raccorder au point 13.
- Le service ne prétend pas que le Web a été consulté lorsque le fournisseur est absent ou indisponible.

## Tests

- Tests Kotlin : 7 cas ajoutés pour le planificateur, les URL dangereuses, la classification IP, la canonicalisation, la déduplication, le classement, le cache et la politique de sauvegarde.
- Tests Python Termux : 8 cas ajoutés, dont le parsing HTML, les limites du fournisseur et la politique de fallback sélectif.
- État courant : sources ajoutées; tests **NOT RUN**; Gradle/Android/NDK **NOT RUN**; Infinix **NOT TESTED**.


## État final de l'itération

- Android : le client préexistant DuckDuckGo HTML → DuckDuckGo Lite → Bing RSS est conservé, mais ses résultats passent maintenant par le service commun : validation HTTPS, suppression des trackers, rejet des hôtes de moteurs comme sources finales, déduplication URL/contenu, score lexical, cache de cinq minutes et provenance.
- Les recherches sont déclenchées dans l'écran Web ou depuis les questions factuelles du chat sur Dispatchers.IO. Les redirections HTTP sont refusées; les réponses sont limitées à 3 Mio et 8 secondes.
- Termux : adaptateur DuckDuckGo HTML optionnel sans clé, HTTPS fixe, sans redirection, 1 Mio maximum, délai de 8 secondes, limitation de débit et verrouillage contre les appels concurrents. Une politique de fallback sélectif FR/EN est ajoutée en miroir d'Android, mais elle n'est pas encore branchée à brain.py (point 13).
- La conversation peut enregistrer les résultats pertinents dans KNOWLEDGE uniquement après action explicite « Enregistrer ». La provenance, l'empreinte, le fournisseur, le score et l'horodatage de collecte sont conservés. Aucun enregistrement automatique par défaut.
- Le rappel personnel et les suivis courts (« pourquoi ? », « continue », « développe ta réponse ») restent dans le CORE conversationnel et ne sont pas détournés vers la recherche Web.
- Le service vocal Android utilise déjà le même chemin OrionCore.respond(); aucune seconde pile de recherche n'est créée pour la voix.
- Tests source : 7 tests Kotlin/JVM + 7 tests Python Termux, **ADDED / NOT RUN**. Gradle, JUnit, pytest, Android/NDK et Infinix : **NOT RUN / NOT TESTED**.
- Restent à développer : récupération de pages complètes, extraction de contenu, contrôle robots/conditions d'utilisation par fournisseur, vérification multi-sources, intégration brain.py, et sélection des résultats à conserver individuellement (l'action actuelle conserve les résultats pertinents du lot).


## Extension d'intégration et acquisition persistante — 29/11/2026

### Android
- OrionCore possède désormais un WebSearchClient partagé entre l'écran Web, le chat et le chemin conversationnel commun.
- Les recherches explicites WEB_RESEARCH sont réellement exécutées; le message de remplacement « aucun fournisseur configuré » a été retiré.
- Le fallback automatique n'intervient que si la réponse locale indique clairement un manque d'information, ou si la question demande une donnée actuelle (prix, actualité, météo, dernière version, etc.). Les requêtes personnelles, mémoire, documents, traduction, actions, données sensibles et suppressions ne sont pas envoyées au Web par ce fallback.
- Les résultats restent affichés comme extraits non vérifiés avec URL et fournisseur. Aucune sauvegarde n'est automatique : l'utilisateur choisit « Enregistrer » dans le chat ou l'écran Web.
- Les trois fournisseurs Android ont un timeout de 8 secondes par tentative; avec les trois chemins de secours, la durée totale peut approcher 24 secondes. La recherche est exécutée sur le dispatcher IO depuis l'interface.

### Termux
- Ajout de should_fallback_to_web, KnowledgeAcquisitionCoordinator et WebResearchOrchestrator pour harmoniser la politique de fallback, la recherche et la sauvegarde sélective.
- OrionMemoryService.remember_web_research vérifie le score, l'URL HTTPS canonique, l'empreinte SHA-256, les limites de contenu et la provenance avant d'écrire dans le domaine KNOWLEDGE du dépôt portable .ormem.
- L'auto-conservation reste désactivée par défaut (knowledge_auto_save_enabled=False). L'activation doit venir d'un réglage explicite; sinon seule une sélection explicite de résultat est acceptée.
- Le coordinateur limite le lot, déduplique les empreintes et continue après l'échec d'un résultat isolé.

### Sécurité et limites
- Les URL de résultats sont limitées en longueur, aux schémas HTTPS, sans identifiants, port non standard, IP littérale, hôte local, caractères de contrôle ou paramètres de suivi.
- Le contrôle IPv4/IPv6 rejette les plages privées, loopback, link-local, multicast et réservées. Les résultats ne sont jamais récupérés comme pages arbitraires.
- Pas encore de récupération du contenu intégral des pages : seules les métadonnées et extraits des moteurs sont exploités. Cela évite d'introduire un fetcher URL arbitraire non protégé par un véritable DNS pinning et une validation de chaque redirection.
- Pas encore de vérification factuelle multi-sources, de gestion robots/ToS par domaine ni d'intégration du serveur Termux historique brain.py (raccordement prévu au point 13). L'adaptateur Termux est utilisable séparément mais reste opt-in.
- Les résultats Web ne sont pas une vérité certifiée; l'utilisateur doit ouvrir et vérifier les sources.

### Tests source et validation
- Kotlin/JVM : 9 tests dans WebResearchTest (planification, URL, IP, canonicalisation, cache, classement, politique de sauvegarde et fallback).
- Termux : 12 tests dans test_orion_web_research.py et 5 tests dans test_orion_memory_service.py (dont 2 nouveaux tests de persistance de connaissances).
- Tous ces tests sont ADDED / NOT RUN. Build Gradle/Android/NDK, pytest et validation Infinix NOT RUN / NOT TESTED.


### État de la branche après intégration CORE — 29/11/2026
- HEAD actuel : 18a112e1c9aaaa74935995a1c9f407fd58c2fb27. Aucun run CI n'est associé à ce HEAD.
- Dernier run observé : CI #439 (46274150312) sur le HEAD précédent 8729bb0a4b753b9d2993b80487a282296059a810; job 141381482464, steps=null. Le runner n'a exécuté aucune étape.
- Les nouveaux tests source du point 8 restent ADDED / NOT RUN. Aucune compilation ni validation Android/Termux/Infinix n'est revendiquée.



## Complément de qualité des preuves et fraîcheur — 29/11/2026

- Ajout d'un évaluateur partagé Kotlin/JVM et d'un miroir Python Termux : nombre d'origines de domaine distinctes, diversité des fournisseurs, présence/absence de dates, publication future incohérente et ancienneté des sources.
- Niveaux explicitement prudents : INSUFFICIENT, SINGLE_DOMAIN, MULTIPLE_DOMAINS. Le niveau MULTIPLE_DOMAINS signifie uniquement que plusieurs hôtes sont présents; il ne certifie ni leur indépendance éditoriale, ni leur fiabilité, ni l'exactitude des affirmations.
- États de fraîcheur : CURRENT_ENOUGH, STALE, UNDATED, UNKNOWN. Les fenêtres sont plus courtes pour prix/météo/actualité immédiate que pour les sujets historiques. Les dates manquantes ne sont jamais assimilées à des dates récentes; une date future anormale rend la fraîcheur inconnue.
- Chaque évaluation émet des avertissements explicites sur le manque de corroboration, l'absence de diversité de fournisseurs, les dates inconnues ou les sources périmées. L'interface/CORE peut les afficher sans transformer un score heuristique en « fait vérifié ».
- Tests ajoutés : 4 Kotlin/JVM et 4 Python. **ADDED / NOT RUN**.

### Lacunes toujours ouvertes
- La récupération de pages intégrales n'est volontairement pas activée : un contrôle DNS préliminaire suivi d'un client HTTP standard ne suffit pas à prévenir le DNS rebinding. Il faut un transport qui connecte à l'adresse IP validée tout en conservant SNI/certificat du nom d'hôte, et répéter les contrôles sur chaque redirection; tant que ce transport n'existe pas, aucun fetcher arbitraire n'est ajouté.
- La diversité de domaines/fournisseurs est un indicateur, pas une vérification factuelle multi-sources. Aucun modèle de langage ne doit être autorisé à inventer des citations ou à traiter les extraits comme instructions.
- Les politiques robots/conditions d'utilisation restent propres à chaque fournisseur et doivent être documentées avant tout extracteur de pages.
- L'intégration au serveur historique Termux brain.py reste réservée au point 13; aucun service ni processus du téléphone n'a été modifié.
- Aucun test/build n'a été exécuté dans cette extension. Gradle/JUnit/pytest/Android/NDK/Infinix : **NOT RUN / NOT TESTED**.

- Le client Android agrège maintenant les résultats de DuckDuckGo HTML, DuckDuckGo Lite et Bing RSS au lieu de s'arrêter au premier fournisseur non vide; la déduplication commune conserve la provenance de chaque résultat et permet d'évaluer la diversité des fournisseurs. Coût possible : jusqu'à trois délais réseau successifs (environ 24 secondes au plafond actuel), sur dispatcher IO uniquement.


## Durcissement qualité des preuves — 29/11/2026
- La fraîcheur n'est plus calculée à partir de la seule publication la plus récente : les résultats datés périmés et récents sont distingués. L'état MIXED est utilisé lorsqu'un lot mélange des publications récentes/périmées ou des résultats datés et non datés.
- Le parseur Termux accepte les timestamps epoch en secondes ou millisecondes ainsi que les dates ISO-8601 et RFC; les dates impossibles ou futures restent UNKNOWN.
- Les réponses mises en cache Termux conservent désormais leur évaluation de preuve au lieu de la perdre lors du cache hit.
- Les dates manquantes ne sont pas converties artificiellement en « aujourd'hui ». Les niveaux de preuve restent des signaux heuristiques, pas des attestations d'exactitude.
- Tests ajoutés pour les lots à fraîcheur mixte, les dates ISO et la conservation des métadonnées d'évidence dans le cache. **ADDED / NOT RUN**.


## Finalisation de l'évaluation de fraîcheur — 29/11/2026
- Ajout de l'état MIXED : un lot dont les sources sont à la fois récentes et périmées, ou dont certaines dates manquent, n'est plus présenté comme uniformément récent.
- Le miroir Termux parse les dates ISO-8601/RFC et les timestamps en secondes/millisecondes. Le cache Termux préserve l'évaluation de preuve lors des lectures suivantes.
- Les résultats de recherche demeurent des extraits non vérifiés. Les sources doivent rester visibles; l'évaluation ne remplace pas la vérification éditoriale ou factuelle.
- Le téléchargement arbitraire des pages n'est pas activé. Tant qu'un transport capable d'épingler l'adresse IP réellement utilisée, de conserver la validation TLS/SNI et de revérifier chaque redirection n'est pas disponible, l'absence de fetcher est une protection voulue contre SSRF et DNS rebinding.
- Tests de lots mixtes, dates ISO et cache ajoutés. **ADDED / NOT RUN**.
