# Fusion sélective du portage React — 2026-12-19

## Décision d'intégration

Cette branche est créée depuis `fix/orion-systematic-stabilization-20261218`. Le socle Android/Termux et les travaux de stabilisation restent la base de référence. Le portage React de `main` est traité comme une source de composants et de comportements à adapter, pas comme une seconde implémentation souveraine d'ORION.

Aucune fusion directe de `main` dans le socle natif n'est autorisée : le commit de réécriture de `main` a supprimé de son arbre les répertoires natifs Android et Termux. Les deux lignées restent préservées.

## Éléments React à récupérer après adaptation

- Présentation du centre de commande, navigation latérale et vues Accueil, Messagerie, Voix, Intelligence, Mémoire, Modules, Agent et Paramètres.
- Système de thèmes et composants visuels, en respectant la palette et l'identité visuelle ORION déjà validées.
- Modèle d'affichage des conversations et de leurs états, sans imposer son stockage navigateur.
- Composants d'import et de prévisualisation des documents, en déléguant le parsing et les opérations sensibles aux services autorisés du runtime.
- Contrôles de dictée et de synthèse vocale comme adaptateurs d'interface, avec repli selon les capacités de la plateforme.
- Affichage des diagnostics du routeur, des sources et des résultats de mission, alimenté par des états fournis par le CORE.

## Éléments à ne pas reprendre tels quels

- `OrionCore.ts` et `OrionMasterAgent.ts` comme autorités concurrentes : le CORE canonique doit rester unique.
- L'exécution parallèle des tâches indépendantes (`Promise.all`) : l'architecture ORION impose une exécution séquentielle par défaut, sous contrôle du CORE.
- `OrionStorage.ts` pour les données personnelles : les préférences, conversations et mémoires sensibles ne doivent pas être stockées en clair dans `localStorage`.
- La mémoire React comme seconde base de vérité : toute lecture/écriture doit passer par le service mémoire autorisé.
- Les accès directs du navigateur au modèle, au réseau ou à Termux lorsqu'ils contournent les contrôles de permission, les limites de charge ou l'audit du CORE.

## Contrat cible d'intégration

1. L'interface React est un client de présentation : elle envoie une demande et affiche les événements/résultats.
2. Le CORE est l'unique autorité de classification, de routage, d'autorisation, d'orchestration et de validation.
3. Les adaptateurs Web, Android et Termux exposent des capacités bornées ; ils ne décident pas de la stratégie globale.
4. Le service mémoire canonique distingue mémoire personnelle, journal/checkpoints de mission et bibliothèque documentaire.
5. Les tâches sont exécutées séquentiellement par défaut. Toute exception future doit être explicite, justifiée, bornée et autorisée par l'architecture.
6. Les sauvegardes exportées peuvent être chiffrées côté client, mais cela ne rend pas le stockage local courant chiffré au repos. Ne jamais confondre les deux garanties.
7. Chaque capacité doit déclarer ses permissions, ses limites, son état réel et son résultat ; aucune interface ne doit afficher une opération comme réussie avant confirmation du runtime.

## Constats vérifiés dans le portage React de `main`

- Application React 18 / TypeScript / Vite, avec vues séparées et navigation.
- `OrionMasterAgent.ts` décrit un DAG et exécute les tâches prêtes en parallèle.
- `OrionStorage.ts` persiste préférences, faits mémoire, connaissances et historique en JSON dans `localStorage`.
- `OrionDataBackup.ts` fournit un format d'export/restauration chiffré distinct du stockage courant.
- `useOrionVoice.ts` utilise les API vocales du navigateur ; leur disponibilité dépend du navigateur et de la plateforme.
- `OrionUnifiedSearchEngine.ts` contient un fournisseur Wikipédia FR et une agrégation de fournisseurs ; les fournisseurs navigateur restent soumis à CORS et aux limites réseau.
- Le README indique que le lancement direct des commandes Termux et l'OCR ML Kit sont spécifiques au natif Android.

## Ordre de travail

### Phase 1 — Préserver et cadrer
- Conserver cette branche comme chantier isolé.
- Maintenir `main` et la branche native source inchangés.
- Ne pas effectuer de merge global ni de remplacement de fichiers natifs.

### Phase 2 — Extraire la couche de présentation
- Repérer les composants purement visuels réutilisables.
- Retirer leurs dépendances aux stockages et orchestrateurs React.
- Introduire des interfaces client pour conversation, mémoire, recherche, missions, voix et diagnostics.
- Ne pas importer les secrets, jetons ou données utilisateur depuis le portage.

### Phase 3 — Relier au CORE canonique
- Implémenter un adaptateur vers le contrat d'API réellement exposé par le runtime.
- Vérifier les schémas, limites, permissions, erreurs et délais avant connexion.
- Ne pas inventer d'endpoint ni prétendre que le pont Termux navigateur est déjà opérationnel.

### Phase 4 — Vérifier
- Ajouter des tests de contrat et de non-régression.
- Vérifier l'absence de stockage sensible en clair dans la nouvelle interface.
- Vérifier que l'interface ne lance aucune orchestration parallèle.
- Exécuter les vérifications disponibles, puis réserver les validations natives à Termux et à l'appareil.

## État

- Branche d'intégration créée depuis la branche native de stabilisation.
- Audit initial du portage React effectué sur les fichiers de cœur, de stockage, de sauvegarde, de recherche, de mémoire, de voix et de types.
- Aucun code natif supprimé ou remplacé.
- Aucune compilation, aucun test automatisé et aucune validation sur Infinix n'ont encore été exécutés pour cette fusion.


## Vérification complémentaire — sauvegardes portables

Le portage React et le runtime Android partagent les paramètres déclarés du conteneur ORIONBK1 : marqueur, version, PBKDF2-HMAC-SHA256, 210 000 itérations, sel 16 octets, nonce 12 octets et AES-256-GCM avec en-tête authentifié. C'est une piste utile pour la portabilité multiplateforme, mais l'interopérabilité cryptographique exacte n'est pas encore démontrée par un vecteur de test commun.

Les formats ZIP internes ne sont pas identiques : le client React construit des chemins/fichiers JSON normalisés, tandis que le gestionnaire Android sauvegarde l'arborescence DATA réelle. Le gestionnaire Android apporte en outre une restauration staged/transactionnelle, des limites d'entrées et de taille, des contrôles de chemins et une stratégie de conflit au niveau fichier. Le gestionnaire d'import React ne doit donc pas remplacer le gestionnaire Android.

Décision : conserver le gestionnaire natif comme autorité de sauvegarde/restauration ; ajouter ultérieurement des vecteurs d'interopérabilité Android/Web et un adaptateur de format seulement après tests croisés. Ne jamais déclarer les archives compatibles sur la seule base de paramètres semblables.

## État mis à jour de l'intégration

- Client Web isolé ajouté sous `web-client/` : Vite, React, TypeScript, navigation responsive, emblème, thèmes, modal et toast.
- L'interface ne dépend d'aucun stockage navigateur métier, ne possède pas d'orchestrateur et ne lance aucune opération réseau.
- Polices distantes supprimées : l'interface n'effectue pas de requête Google Fonts et reste cohérente avec une approche local-first.
- L'écran indique explicitement que le CORE n'est pas connecté.
- Les composants métier React (conversation, mémoire, recherche, import et sauvegarde) ne sont pas encore raccordés. Leur logique ne doit pas être copiée avant adaptation au contrat du CORE.


## Vérification du runtime Web existant

Le socle natif possède déjà `termux-runtime/orion_termux_web.py`, une console Web servie en loopback et des routes authentifiées pour l'état, le chat, l'historique, les compétences, les missions, la voix, les documents, la mémoire et les automatisations. Le serveur vérifie l'hôte et l'origine locale, exige un jeton bridge, borne les tailles de requêtes et n'expose pas de shell arbitraire.

Conséquence : le client React doit devenir un autre rendu de cette API locale, et non créer son propre backend. Le serveur actuel ne sert cependant que sa page HTML embarquée et les routes API ; il ne sert pas encore le bundle Vite. En développement, le serveur valide aussi l'origine sur son propre port : un client Vite lancé sur un port distinct ne peut donc pas être raccordé en supposant que CORS fonctionnera.

Étape préalable à la connexion : concevoir et tester un service de fichiers statiques même origine pour le bundle React, conserver les contrôles loopback/bridge/CSP, puis brancher un client API typé sur les routes réellement existantes. Aucun proxy permissif ni ouverture CORS générale ne doit être ajouté.

## Réutilisations natives déjà présentes

- Recherche Wikipédia FR : le natif possède déjà `WikipediaSearchProvider.kt`; la classe React n'est donc pas à recopier comme nouveau fournisseur.
- Extraction DOCX/PPTX/XLSX : le natif possède déjà `OrionOfficeDocumentParser.kt`, avec limites d'archive et protections XML ; le parseur navigateur React ne doit pas devenir une voie parallèle.
- Sauvegarde : le natif possède déjà le chiffrement ORIONBK1 et un gestionnaire de restauration transactionnel plus complet. La similarité du conteneur Web n'est pas une preuve d'interopérabilité ; les tests croisés restent obligatoires.
