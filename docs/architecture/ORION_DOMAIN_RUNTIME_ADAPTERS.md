# ORION — raccordements runtime des domaines principaux

Référence de la branche `feat/orion-architecture-contracts-20261222`.

## Règle de lecture

- **Gestionnaire** : la capacité est enregistrée dans CORE.
- **Adaptateur raccordé** : une interface applicative réelle est injectée dans CORE.
- **Limite opérationnelle** : le raccordement ne prétend pas fournir un service matériel ou externe qui n'est pas configuré.
- CORE conserve l'autorisation, l'ordonnancement séquentiel, l'audit et la validation. Les propositions ne sont pas des actions exécutées.

## Adaptateurs raccordés dans cette révision

| Domaine | Connexion | Portée réelle et limites |
|---|---|---|
| 07 — Intelligence visuelle | MediaPipe Tasks Vision + EfficientDet Lite0 local, chargé à la demande | Détection de catégories d'objets et boîtes englobantes sur image fournie. Ce n'est pas une compréhension générale de scène. Capture caméra ponctuelle uniquement après autorisation CORE ; le flux est arrêté après la capture. Le modèle et les assets WASM doivent être installés localement. |
| 14 — Intelligence scientifique | Fournisseur de recherche approuvé par CORE + Qwen | Recherche externe uniquement si l'option est active ; sources transmises comme données non fiables et référencées. |
| 15 — Documents | PDF.js + Tesseract.js local, appelé par le gestionnaire CORE du domaine 15 | L’import depuis l’interface passe par `executeMainDomainCapability` puis par le validateur CORE avant indexation. Extraction PDF texte natif, OCR de secours des pages numérisées et images, DOCX/XLSX/PPTX et formats texte. Les ressources OCR locales doivent être installées. Limites : 80 pages PDF ; images : 12 Mio ; Office : 10 Mio. |
| 18 — Système | Profil navigateur + état de la passerelle Termux | Diagnostics et configuration en lecture seule ; maintenance = plan uniquement, aucune commande système. |
| 19 — Réseau | API Network Information si disponible + sondes HTTPS sur liste blanche | Aucun scan de réseau, aucune énumération de sockets. Sondes externes bloquées si la recherche externe est désactivée. |
| 20 — Matériel | Métadonnées navigateur + capteurs CORE + découverte en lecture seule des entités Home Assistant | Les entités `sensor`, `binary_sensor`, `light`, `switch`, `climate`, `cover`, `fan`, `lock` et `media_player` sont inventoriées si Home Assistant est configuré. Aucun appel de commande n’est exposé. |
| 22 — Médias | Génération locale SVG + Web Audio hors ligne + Canvas/MediaRecorder | SVG vectoriel ; signal sonore synthétique WAV (sinusoïde, 110–880 Hz, 1–12 s) sans microphone ; carton vidéo animé WebM (2–10 s, 960×540, 24 i/s) sans caméra ni audio. Ce n'est pas encore une génération musicale, une narration TTS, un montage multi-scènes ou une génération photoréaliste. Compatibilité d'encodage dépend du navigateur Android. |
| 26 — Mobilité | Photon + OSRM (voiture) et Valhalla (marche/vélo) via HTTPS | Itinéraires estimatifs pour voiture, marche et vélo. Aucun fournisseur de transports collectifs n'est activé : il faut d'abord sélectionner une instance/API autorisée et vérifier la présence de données GTFS/NeTEx pour la zone de trajet. Consentement explicite obligatoire ; les lieux sont transmis aux fournisseurs ; aucune persistance locale. |
| 27 — Domotique | Adaptateur REST Home Assistant configurable par session | Lecture des états et attributs autorisés uniquement. Un essai réel reste impossible sans URL, jeton longue durée, configuration CORS et instance accessible ; aucun appareil commandé. |
| 32 — Résilience | Estimateur de stockage navigateur + compteurs CORE + contrats de sauvegarde | État et plans de sauvegarde/restauration. La création/restauration chiffrée reste dans le parcours explicite de l'interface ; aucune sauvegarde automatique. |

## Raccordement interface → CORE → domaines

- Le shell React déclare 15 routes d’interface. Le tableau de bord Modules les expose et permet de naviguer vers chacune ; cela confirme la déclaration des routes, pas la validation de chaque interaction.
- CORE construit les gestionnaires des 32 domaines, puis leur associe les 32 emplacements d’exécution isolés. `getMainDomainExecutorCoverage()` mesure les gestionnaires et les adaptateurs requis réellement présents au démarrage ; le tableau Modules affiche les absences au lieu d’afficher un état « prêt » par défaut.
- Le domaine 15 est raccordé à l’import documentaire de l’interface : le fichier passe par l’exécuteur CORE, le résultat est contrôlé avant indexation dans la bibliothèque de connaissances.
- Les recherches personnelles/opérationnelles passent par les espaces mémoire correspondants ; la recherche de connaissances passe maintenant par le backend « knowledge » de la façade mémoire. Cela ne signifie pas que toutes les lectures/écritures historiques de chaque espace ont déjà été migrées ni que la gouvernance globale est complète.
- Les 10 domaines spécialisés, 12 groupes transversaux, six espaces mémoire et connexions restent visibles dans les vues Intelligence et Modules. Leur présence dans l’interface ne vaut pas validation de toutes leurs fonctions externes.

## Banc d’essai accessible depuis les interfaces

- **Modules → Vision** : sélection d’une image fournie (8 Mio maximum), passage par le domaine 07 et CORE ; aucune caméra n’est ouverte.
- **Modules → Médias** : génération et téléchargement d’un WAV synthétique et d’un carton WebM local.
- **Modules → Documents** : import via le domaine 15 et CORE ; le temps de traitement et le nombre de caractères sont affichés pour mesurer le comportement réel du téléphone.
- **Paramètres → Home Assistant** : test explicite de connexion REST en lecture seule après configuration de l’URL et du jeton de session.
- **Paramètres → Sauvegarde** : auto-test isolé sur données fictives, incluant le chiffrement, la restauration, l’intégrité, les erreurs d’authentification et les politiques de conflit. Il ne modifie pas les données utilisateur.

Ces commandes sont des bancs d’essai ; elles ne sont pas des preuves de validation tant qu’elles n’ont pas été exécutées sur l’appareil ou l’instance cible.

## Transports collectifs — état des données

Aucun planificateur de transports collectifs n’est activé. Le flux GTFS de Kinshasa référencé dans Transitland annonce une période de service allant du 31 janvier 2020 au 28 février 2022 ; il est donc trop ancien pour fournir des horaires actuels. La liste publique de lignes TRANSCO ne constitue pas à elle seule un flux GTFS/API exploitable par le moteur de routage. Le raccordement attend un flux actuel, une licence d’utilisation vérifiée et une couverture de zone confirmée. Sources de suivi : [Transitland — Kinshasa](https://www.transit.land/data/feeds/f-kinshasa~dry) ; [TRANSCO — lignes publiées](https://transco-rdc.cd/public/).

## Validation externe encore requise

Les opérations suivantes ne peuvent pas être déclarées réussies depuis le dépôt seul :

1. **Android vision/OCR** : installer les dépendances et assets locaux, puis mesurer sur l'appareil le temps de chargement, la latence par image/page, la mémoire maximale, les langues reconnues et le taux d'erreur sur un corpus de test autorisé. Répéter en conditions de mémoire limitée et après redémarrage.
2. **Home Assistant** : connecter une instance de test, vérifier CORS, HTTPS/HTTP local, expiration/révocation du jeton, états et erreurs réseau ; confirmer qu'aucun appel d'écriture n'est émis.
3. **Sauvegarde/restauration** : exécuter un cycle export → contrôle de fichier → import dans un profil de test vide → comparaison de chaque espace de données → essais des trois politiques de conflit → phrase secrète erronée et archive altérée. Ne jamais faire le premier essai sur les données personnelles principales.
4. **Transports collectifs** : choisir un serveur auto-hébergé ou un fournisseur dont les conditions autorisent l'usage prévu, obtenir des données GTFS/NeTEx couvrant explicitement la ville et la zone testées, puis contrôler fraîcheur, attribution, itinéraires sans résultat et accessibilité. Aucun résultat de couverture n'est présumé.

Les médias audio/vidéo ajoutés au domaine 22 sont des productions locales bornées, pas une chaîne de production audiovisuelle complète.

## Domaines 01–32

Les 32 domaines disposent de leurs gestionnaires de capacités enregistrés dans CORE. La couverture des adaptateurs obligatoires est exposée séparément par `getMainDomainExecutorCoverage()`. Un adaptateur raccordé ne signifie pas que toutes ses fonctions périphériques sont disponibles : les limites ci-dessus doivent rester visibles.

## Référentiel maître et PR #83

La branche actuelle descend du commit `98a4d4483d5bdde14cfb3c9e1dd0efc7a1d6cd38` de la PR #83. Les trois documents de référence restaurés sont présents dans cette branche. La PR reste indépendante et non fusionnée ; `main` n'est pas modifiée par ce travail.

## Validation

Le protocole d'acceptation, les préconditions bloquantes et la matrice de tests sont définis dans [AI_STUDIO_READINESS.md](../testing/AI_STUDIO_READINESS.md). Les tests correspondants sont ajoutés ou actualisés, mais ne sont pas exécutés dans cette session. La compilation, les tests automatisés, la validation Android et les essais matériels restent à réaliser par l'agent de validation désigné.
