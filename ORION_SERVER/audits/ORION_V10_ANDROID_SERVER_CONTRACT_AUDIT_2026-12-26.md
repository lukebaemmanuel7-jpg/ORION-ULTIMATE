# ORION V10 — audit du contrat Android APK ↔ serveur CORE

**Date :** 26 décembre 2026  
**Périmètre :** PR #85 Android gateway / PR #86 serveur  
**Statut des PR :** ouvertes, brouillons, non fusionnées lors du contrôle  
**Statut du présent document :** audit d'interfaces, aucun merge ni lancement d'Actions

## 1. État des PR au moment du contrôle

| PR | Titre | Head vérifié | Base | État |
|---|---|---|---|---|
| #85 | feat(android): connect ORION CORE to shared Termux server | `93e900a27f1def8af19e86681a8dc66317242f2b` | `fix/v10-kotlin-core-test-failures-20261225` | ouverte, brouillon |
| #86 | feat(server): integrate bounded document parsing into ORION CORE | `1069eed20b6f46f45566441abf161d73a01239a8` | `orion-server-foundation` | ouverte, brouillon |

Les deux PR ont des branches de base distinctes au moment de la lecture. Elles ne doivent pas être fusionnées ou traitées comme une seule livraison sans vérifier leur ancêtre commun, les conflits, l'ordre d'intégration et les workflows automatiques. Aucune décision de merge n'est prise ici.

## 2. Contrat serveur observé dans PR #86

Le serveur expose un protocole `orion.server.v1`, une API loopback authentifiée et des opérations bornées :
- `GET /health`, `/v1/handshake`, `/v1/status`, `/v1/resources`, `/v1/capabilities` ;
- `POST /v1/tasks` ;
- `POST /v1/documents/parse`.

Le serveur reçoit une demande `input` et un objet de contexte optionnel limité à `conversation`, `memories` et `knowledge`. Le CORE serveur valide les éléments, compose un prompt linguistique borné et le transmet au moteur local lorsqu'il choisit la route linguistique.

Le serveur possède un ordonnanceur global à une requête active et une en attente. Le service documentaire traite les octets en mémoire, limite l'entrée à 12 Mio et n'active pas l'OCR. Les formats et dépendances optionnelles sont détaillés dans la matrice d'intégration du serveur.

Le serveur ne fournit pas une implémentation complète des 50 capacités cognitives : son classificateur actuel reconnaît surtout calcul simple, recherche Web explicitement formulée, état bibliothèque, quelques demandes explicitement indisponibles, puis route le reste vers le moteur linguistique si disponible. La mémoire privée/conversationnelle, l'exécution d'agents, Kiwix, l'automatisation Termux, la voix et plusieurs autres domaines sont explicitement désactivés ou non raccordés.

## 3. Contrat Android observé dans PR #85

`OrionServerModelGateway` :
- cible par défaut `http://127.0.0.1:8004` et refuse les URL non loopback ;
- exige un jeton conforme, vérifie un challenge nonce et l'identité runtime, puis effectue le handshake `orion.server.v1` ;
- limite l'entrée principale à 1 800 caractères ;
- transmet jusqu'à 6 tours conversationnels de 650 caractères, 3 souvenirs de 350 caractères et 4 connaissances de 450 caractères ;
- limite les documents envoyés au serveur à 10 Mio côté client ;
- borne la réponse et vérifie les statuts de parsing avant de l'accepter.

Ces limites constituent un profil de transport Android→serveur distinct du budget conversationnel local CORE. Elles peuvent tronquer des conversations ou documents de contexte plus grands ; elles doivent être documentées, testées et alignées avec le contrat serveur.

## 4. Gaps et risques d'intégration

### I01 — Couverture cognitive serveur incomplète

Le serveur ne peut pas être présenté comme l'équivalent du pipeline TypeScript complet ou des 50 capacités. Il s'agit d'un CORE serveur initial avec un petit ensemble de routes explicitement connectées. Le statut des autres capacités doit rester indisponible/non raccordé.

### I02 — Routage par préfixes / mots-clés

Le classificateur Web dépend de préfixes explicites et le détecteur des domaines indisponibles dépend de formulations répertoriées. Les synonymes, les demandes implicites, le langage familier, les changements de sujet et les demandes multi-objectifs ne sont pas démontrés par ce routeur.

**Action :** conserver les routes déterministes sûres et ajouter une qualification linguistique structurée, avec validation CORE, sans transformer une inférence en permission d'action.

### I03 — Contexte transporté seulement pour la route linguistique

L'API accepte le contexte, et `OrionServerCore.execute()` construit le prompt contextuel. Mais le contexte n'est utilisé que lorsque la classification aboutit à `language.generate`. Les routes calcul, Web, statut bibliothèque et capacité indisponible traitent le texte brut et ne reçoivent pas le contexte conversationnel.

**Action :** définir explicitement quelles capacités ont besoin du contexte, et transmettre uniquement les éléments autorisés, bornés et pertinents à chacune. Ajouter des tests montrant qu'un contexte non pertinent ou privé n'est pas transmis à une route externe.

### I04 — Statut CAPABILITY_UNAVAILABLE converti en résultat modèle côté client

Le gateway Android transforme certains retours serveur `CAPABILITY_UNAVAILABLE` (autres que `language.local_model`) en un objet `OrionModelResult` contenant un message d'indisponibilité. Le contrat du routeur APK doit garantir qu'un tel résultat n'est pas interprété comme une réponse modèle réussie et ne bloque pas un adaptateur local capable d'exécuter la même capacité.

**Action :** préférer un résultat typé distinguant `SUCCESS`, `UNAVAILABLE`, `ERROR` et `REJECTED`, puis tester explicitement le fallback serveur→GGUF local→autre adaptateur autorisé. Ne jamais transformer un refus ou une indisponibilité en succès.

### I05 — Budget de contexte et troncature

Les limites côté client sont plus petites que le contexte local potentiellement disponible. La troncature `take()` peut couper un élément utile ou un texte au milieu d'une information. Aucun résumé sémantique ou marqueur de troncature n'est démontré dans le gateway examiné.

**Action :** transmettre des éléments structurés avec provenance, priorité, limites par champ et indicateur de troncature. Tester le maintien des derniers tours, les références, les données privées et les contenus Unicode.

### I06 — Documents : limites différentes

Le client limite l'upload à 10 Mio, le serveur à 12 Mio. C'est compatible en pratique côté APK, mais les deux limites doivent être définies dans un contrat versionné unique, avec des erreurs cohérentes et des tests de frontière. Le serveur n'enregistre pas le contenu et n'effectue pas d'OCR.

### I07 — Autorité et identité CORE

Le serveur se présente comme `ORION_SERVER_CORE`, tandis que l'APK dispose de son propre CORE natif. Il faut définir explicitement quand le serveur est fournisseur subordonné et quand il devient runtime primaire autorité, sans deux schedulers ni deux validations contradictoires pour la même tâche.

### I08 — Validation appareil absente

Les sources ne prouvent pas le comportement réel sur l'Infinix cible : installation Termux/Termux:Boot, permission RUN_COMMAND, état du serveur, rotation réseau, mise en veille, pression mémoire, arrêt/reprise, fallback local et confidentialité des données. Aucun APK n'a été compilé dans cet audit.

## 5. Matrice de contrat cible

| Dimension | Contrat exigé |
|---|---|
| Identité | ORION est l'identité ; CORE est l'autorité ; Qwen/GGUF est un moteur subordonné |
| Admission | Une tâche lourde active + une en attente par autorité désignée |
| Authentification | Loopback, challenge anti-rejeu, jeton protégé, runtime épinglé et révocation |
| Contexte | Schéma versionné, champs autorisés, provenance, budgets et indicateurs de troncature |
| Mémoire | Aucun transfert personnel sans consentement et état de chiffrement/migration validé |
| Résultats | Statut typé ; succès distinct de l'indisponibilité, erreur, refus et annulation |
| Fallback | Indisponibilité serveur permet le fallback local lorsque la capacité locale existe |
| Documents | Taille/formats communs, traitement en mémoire, pas de persistance implicite |
| Permissions | Contrôle CORE et contrôle adaptateur ; aucune action sensible sur simple intention |
| Observabilité | Trace de route, moteur, version de contrat, latence, statut, source et avertissements |
| Autonomie APK | Les fonctions obligatoires locales restent disponibles sans Termux ni serveur |
| Tests | Contrats de compatibilité, tests de panne, tests de sécurité et tests E2E sur appareil |

## 6. Scénarios E2E de compatibilité requis

1. Serveur disponible + moteur configuré : réponse contextuelle avec le bon runtime identifié.
2. Serveur indisponible + GGUF local présent : fallback local, sans blocage.
3. Serveur répond `CAPABILITY_UNAVAILABLE` + adaptateur APK local présent : fallback local, pas de faux succès.
4. Serveur répond `CAPABILITY_UNAVAILABLE` + aucun adaptateur local : message explicite d'indisponibilité.
5. Contexte conversationnel autorisé : tours pertinents transmis dans les budgets convenus.
6. Mémoire personnelle désactivée : aucun élément personnel dans la requête réseau.
7. Coffre privé : jamais transmis au serveur, même si l'APK est connecté.
8. Contexte trop grand : réduction déterministe et signalée, ou rejet explicite ; aucune troncature silencieuse.
9. Document juste sous/au-dessus des limites : réponse cohérente côté client et serveur.
10. Serveur non authentifié ou runtime non épinglé : aucun envoi de données ni fallback vers une URL non autorisée.
11. File serveur saturée : statut occupé distinct d'une réponse métier.
12. Redémarrage/arrêt du serveur : APK reste utilisable par ses fonctions locales.

## 7. Recommandation de séquencement

1. Stabiliser le contrat d'état typé du gateway et la sémantique de fallback.
2. Harmoniser le schéma de contexte et ses budgets.
3. Formaliser la sélection de l'autorité CORE et la séparation fournisseur/runtime primaire.
4. Fermer les contrôles mémoire et confidentialité.
5. Exécuter les tests locaux complets et les validations croisées des PR.
6. Déclarer les workflows automatiques éventuels avant tout push ; ne pas lancer manuellement GitHub Actions.
7. Après stabilisation documentaire et autorisations requises, effectuer la validation appareil ; ne pas compiler l'APK avant le jalon de stabilisation complet.

**Conclusion :** PR #85 et #86 forment des briques complémentaires prometteuses, mais ne prouvent pas encore la parité fonctionnelle Android/serveur ni la disponibilité des 50 capacités cognitives. Le statut reste **CANDIDAT D'INTÉGRATION — NON CERTIFIÉ**.
