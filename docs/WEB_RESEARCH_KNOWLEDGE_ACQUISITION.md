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
- Android réutilise le client existant DuckDuckGo HTML → DuckDuckGo Lite → Bing RSS, désormais enveloppé par le pipeline commun de validation, canonicalisation, déduplication, classement et cache. Les appels restent déclenchés depuis l'écran Web ou le chat sur un dispatcher IO; les redirections HTTP sont refusées et les réponses sont bornées à 3 Mio / 15 secondes.
- Termux dispose d'un adaptateur DuckDuckGo HTML optionnel sans clé, à origine HTTPS fixe, sans suivi de redirection, avec plafond de 1 Mio, délai de 8 secondes et limitation de débit. Le module reste opt-in et n'est pas encore raccordé au serveur historique brain.py; l'intégration opérationnelle au serveur appartient au point 13.
- La récupération du contenu intégral des pages, l'analyse HTML, les politiques robots/ToS propres à chaque fournisseur et la vérification factuelle multi-sources restent à développer.
- Le chat et l'écran Recherche Web Android passent désormais par le pipeline commun; les résultats pertinents peuvent être enregistrés dans le domaine KNOWLEDGE uniquement après pression explicite sur « Enregistrer ».
- L'auto-enregistrement reste désactivé par défaut. Le chemin vocal historique et le serveur Termux historique n'utilisent pas encore cette intégration; ils seront raccordés dans les points 10 et 13.
- Le service ne prétend pas que le Web a été consulté lorsque le fournisseur est absent ou indisponible.

## Tests

- Tests Kotlin : 7 cas ajoutés pour le planificateur, les URL dangereuses, la classification IP, la canonicalisation, la déduplication, le classement, le cache et la politique de sauvegarde.
- Tests Python Termux : 7 cas ajoutés, dont le parsing HTML du fournisseur et ses limites.
- État courant : sources ajoutées; tests **NOT RUN**; Gradle/Android/NDK **NOT RUN**; Infinix **NOT TESTED**.


## Routage conversationnel — état d'intégration

- Android reconnaît désormais explicitement une demande WEB_RESEARCH et ne la transmet plus au modèle local comme si une recherche avait été faite. En l'absence de fournisseur configuré, ORION l'indique clairement et ne fabrique aucune source.
- Le score de pertinence donne un poids distinct au titre et à l'extrait; la canonicalisation conserve les chemins/paramètres utiles sans doubler les encodages URL.
- Tests Kotlin : 5 cas ajoutés. Tests Python : 5 cas ajoutés. Tous **NOT RUN**.
