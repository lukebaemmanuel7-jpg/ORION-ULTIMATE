# ORION — Documents, extraction et traduction (Point 9)

## Objectif et architecture

Le point 9 fournit une chaîne d'import documentaire bornée, portable et hors ligne par défaut, ainsi qu'une traduction FR/EN qui distingue explicitement la traduction lexicale locale d'une traduction fluide produite par un fournisseur.

### Noyau Kotlin/JVM
- `OrionDocumentProcessor` : TXT, Markdown, HTML, CSV et JSON (contenu JSON conservé comme texte UTF-8, sans exécution); détection du format, décodage UTF-8 strict, normalisation, limites d'octets/caractères et découpage avec chevauchement.
- HTML : les blocs script/style/noscript/iframe ne sont pas importés comme texte. Les documents ne sont jamais exécutés.
- PDF : `OrionPdfTextExtractor` est un adaptateur injectable; le CORE ne prétend pas extraire un PDF lorsqu'aucun moteur n'est configuré.
- OCR : `OrionOcrExtractor` est optionnel et appelé uniquement si `allowOcr=true`. Aucun modèle n'est téléchargé en arrière-plan.
- Chaque chunk reçoit un identifiant dérivé de son empreinte SHA-256; le nom de fichier est réduit à un nom de base, sans chemin fourni par l'archive.
- `OrionDocumentKnowledgeCoordinator` ne transmet que les chunks explicitement sélectionnés.
- `OrionTranslationService` : fournisseur de traduction injectable, appelé uniquement lorsque `allowExternalProvider=true`; limites de texte et de taille des segments.
- `OfflineBilingualDictionary` : petit dictionnaire bidirectionnel FR/EN intégré. Les résultats sont marqués `DICTIONARY_PARTIAL`, avec un taux de couverture et un avertissement; ce n'est pas un traducteur neuronal ni une traduction grammaticale complète.

### Android
- `AndroidDocumentImportBridge` ouvre uniquement l'URI SAF choisie explicitement par l'utilisateur; aucune exploration globale du stockage.
- Lecture bornée à 12 Mio par défaut, fermeture systématique des flux et traitement des erreurs de permission.
- Le bridge connecte les chunks sélectionnés au `UniversalMemoryCoordinator`, dans le domaine DOCUMENT, avec provenance et empreinte.
- L'écran Android configure les adaptateurs de plateforme réutilisant PDFBox pour le texte PDF et ML Kit pour l'OCR local. L'OCR reste désactivé par défaut et exige l'activation explicite.
- L'écran Compose DOCUMENTS est raccordé au parcours principal : sélection SAF, aperçu des extraits, sélection individuelle, OCR optionnel et sauvegarde chiffrée.

### Termux/Python
- `orion_documents.py` fournit les mêmes limites et états, le parsing HTML sans exécuter scripts, TXT/MD/CSV/HTML/JSON/DOCX/ODT, chunking déterministe, détection linguistique heuristique et interfaces PDF/OCR injectables.
- `TranslationService` est hors ligne par défaut; un fournisseur externe n'est appelé qu'avec `allow_external_provider=True`.
- `DocumentKnowledgeCoordinator` exige la sélection explicite des identifiants de chunks.
- `OrionMemoryService.remember_document_chunk` vérifie le SHA-256, l'identifiant dérivé, la taille et la langue avant d'enregistrer dans le domaine DOCUMENT. Les chunks altérés sont rejetés.
- Le module est prêt à être appelé par un runtime Termux; le serveur historique `brain.py` n'est pas modifié avant le point 13.

## Limites et sécurité
- La détection de langue est heuristique; elle ne remplace pas un modèle linguistique.
- Le dictionnaire hors ligne est volontairement modeste. Il conserve les mots inconnus et annonce une couverture partielle au lieu d'inventer une traduction.
- Les fournisseurs distants peuvent recevoir le texte intégral envoyé. Le choix d'autoriser le fournisseur externe appartient à l'appelant et doit être présenté clairement à l'utilisateur.
- Aucun document n'est envoyé à un fournisseur distant par défaut.
- Les macros, scripts, liens, formulaires, pièces jointes et contenus actifs ne sont jamais exécutés.
- Pas de scan périodique du téléphone, pas d'import massif automatique, pas d'auto-enregistrement intégral.
- Les fichiers PDF chiffrés, les tableaux complexes, les images intégrées et les mises en page complexes nécessitent des adaptateurs dédiés.
- Les quotas Android et Termux sont indépendants et configurables; le bridge Android refuse les flux supérieurs à 12 Mio avant de les transmettre au CORE.

## Tests source ajoutés
- Kotlin/JVM : chunking et empreintes stables, suppression du contenu actif HTML, PDF/OCR par adaptateurs explicites, limites et UTF-8 invalide, consentement fournisseur et sélection de chunks.
- Python : mêmes scénarios, plus persistance DOCUMENT par empreinte et sélection explicite.
- Statut : tests ajoutés, mais **NOT RUN** tant que le runner CI GitHub n'a pas démarré une étape de compilation/test.

## État d'intégration
- CORE Kotlin/JVM : API prête.
- Android SAF : bridge et écran DOCUMENTS raccordés; sauvegarde des extraits sélectionnés dans le domaine DOCUMENT chiffré.
- Termux : modules d'extraction/traduction et service mémoire disponibles; raccordement au serveur historique `brain.py` conservé pour le point 13.
- Build, tests, extraction PDF réelle, OCR réel, fournisseur de traduction réel et test appareil : **NOT RUN / NOT TESTED**.


## Extension de formats et traduction locale — 29/11/2026
- Formats de documents étendus : DOCX et ODT en plus de TXT, Markdown, HTML, CSV et JSON (JSON pris en charge par le runtime Termux).
- DOCX/ODT : lecture en mémoire des seules parties XML autorisées, sans extraction de chemins sur disque; nombre d'entrées limité à 256, partie XML limitée à 4 Mio, expansion totale limitée à 8 Mio. Les macros, relations, pièces jointes et objets incorporés ne sont pas exécutés ni importés.
- Dictionnaire hors ligne enrichi de quelques expressions FR/EN fréquentes; une correspondance de phrase est renvoyée telle quelle, mais la qualité reste étiquetée comme dictionnaire et ne remplace pas une traduction contextuelle complète.
- Tests supplémentaires : extraction DOCX bornée et expressions hors ligne. **ADDED / NOT RUN**.


## Raccordement de l'interface Android — 29/11/2026
- L'écran DOCUMENTS est maintenant relié au pont SAF : l'utilisateur choisit un document, ORION l'analyse sur IO, affiche le statut, le format, la langue estimée et les extraits avec empreintes.
- L'OCR PDF est désactivé par défaut et nécessite l'activation explicite du commutateur dans l'écran. Le chemin Android réutilise le PDFBox et ML Kit déjà présents dans `DocumentStore`; l'extraction textuelle PDF est appelée séparément de l'OCR, afin de ne pas lancer l'OCR sans autorisation.
- Les chunks ne sont pas sauvegardés en bloc. L'utilisateur sélectionne chaque extrait puis le bouton d'enregistrement les écrit dans le domaine DOCUMENT via `UniversalMemoryCoordinator` et le dépôt Android chiffré. Le contexte conversationnel partagé interroge déjà le domaine DOCUMENT.
- Les anciens documents importés restent dans le magasin documentaire existant; le nouveau parcours ne duplique pas le document complet dans ce magasin non-chiffré, il conserve seulement les extraits explicitement sélectionnés dans la mémoire universelle.
- L'écran TRADUCTEUR conserve le traducteur neuronal ML Kit existant (téléchargement initial à la demande de l'utilisateur) et expose en plus le dictionnaire FR/EN hors ligne, sans accès réseau; le résultat lexical affiche le taux de couverture et son caractère partiel.
- L'interface Android est donc raccordée pour l'import, l'aperçu, la sélection et la mémorisation; la vérification sur appareil et l'intégration du serveur Termux historique restent à faire.


## État consolidé du point 9
- Import Android : parcours SAF effectivement raccordé; JSON, TXT, Markdown, CSV, HTML, DOCX, ODT et PDF avec adaptateurs Android. OCR explicitement opt-in.
- Persistance : seuls les extraits sélectionnés sont transmis au domaine DOCUMENT de la mémoire universelle chiffrée; aucune sauvegarde intégrale automatique.
- Termux : processeur, traduction lexicale, adaptateurs PDF/OCR injectables et sink de mémoire; `brain.py` sera raccordé dans le point 13 pour éviter une intégration parallèle prématurée.
- Identifiants : chaque occurrence de chunk a un ID distinct même si deux passages ont le même SHA-256 de contenu; l'empreinte de contenu reste la preuve d'intégrité.
- Les tests Kotlin et Python sont présents mais **NOT RUN**; compilation Android, exécution sur Infinix et essais Termux restent **NOT TESTED** faute de runner de build disponible.
