# ORION V10 — registre des décisions d'architecture et de périmètre

**Statut :** propositions consolidées, validation utilisateur et arbitrages CORE requis.
**Branche :** `audit/orion-v10-paper-readiness-20261225`.
**Objectif :** transformer les questions ouvertes du dossier maître en décisions explicites, sans confondre recommandation technique et approbation utilisateur.

## 1. Décisions à arbitrer

| ID | Décision | Proposition de référence | Responsable d'arbitrage | État |
|---|---|---|---|---|
| D01 | Catalogue V10 des 32 domaines | Accepter le catalogue V1 comme base de travail V10, sous réserve de validation des intitulés et missions. Les fiches restent SPECIFICATION_ONLY. | Utilisateur | À valider |
| D02 | Rattachement 64 → 32 | Conserver les 64 identifiants et approuver ou corriger la proposition actuelle. Elle ne relie le registre historique qu'à 11 domaines ; les 21 autres domaines relèvent du périmètre produit hors registre 64. | Utilisateur + CORE | À valider |
| D03 | 11 regroupements fonctionnels | Conserver les 11 regroupements et leurs contrats ; vérifier que chaque domaine possède un propriétaire et un seul chemin d'escalade CORE. | Utilisateur | À valider |
| D04 | Autorité CORE multiplateforme | Un seul CORE actif décide des permissions, de l'admission et de la validation pour une tâche donnée. APK autonome : CORE Android est autorité locale. Mode serveur : le runtime primaire explicitement désigné porte l'autorité ; les autres runtimes sont fournisseurs/adaptateurs. Aucun double scheduler ni double validation. | Architecture | Proposition recommandée |
| D05 | DATA root partagé | Préférer une racine DATA explicite injectée dans les repositories, tout en conservant le comportement historique root/data par défaut pour compatibilité. L'adaptateur serveur mappe les espaces DataLayout sans créer data/data. Aucune migration ou réorganisation automatique. | Architecture + données | Proposition recommandée |
| D06 | Mémoire privée et migration | Fail-closed : aucune lecture PERSONAL/CONVERSATION tant que l'état de migration et d'intégrité n'est pas confirmé complet. La compatibilité legacy du déchiffreur ne confère jamais le droit de lire du plaintext. | Sécurité | Bloquant |
| D07 | Clés par plateforme | Format de données portable commun ; Android Keystore pour les clés APK, trousseau local avec secret saisi explicitement pour Termux, adaptateur de coffre OS pour Linux PC. Ne jamais prétendre que le Scrypt logiciel Termux est matériellement protégé. | Sécurité | À spécifier |
| D08 | Moteur linguistique | Qwen/GGUF est facultatif, interchangeable et subordonné à CORE. APK autonome doit pouvoir fonctionner sans Termux ; modèle importé/optionnel et repli déterministe si indisponible. | CORE + moteur | Proposition recommandée |
| D09 | Ordonnancement | Un seul travail lourd actif et un seul en attente par autorité CORE ; refus explicite de la troisième demande ; pas de parallélisme lourd. Chaque sous-tâche reçoit une deadline et un budget de ressources. | CORE | Proposition recommandée |
| D10 | Android UI / Accessibility | Actions bornées, permission Android explicite, cible unique, validation d'état et confirmation des effets ; pas de soumission automatique de formulaire ni d'accès à champs sensibles. | Android | Proposition recommandée |
| D11 | Messageries sociales | Priorité aux API officielles et intents OS. Aucune promesse d'accès complet à WhatsApp, Messenger, Instagram ou Telegram sans autorisation et disponibilité officielle ; pas de scraping ni contournement des protections. | Intégrations | Bloquant pour chaque connecteur |
| D12 | Voix et vision | Microphone et caméra OFF par défaut ; activation visible et explicite par session ; arrêt immédiat sur demande ; aucune surveillance continue ou capture silencieuse. | Android/Web | Proposition recommandée |
| D13 | Kiwix et bibliothèque hors ligne | ORION sélectionne les contenus via catalogue/OPDS ; téléchargement volumineux uniquement après confirmation ; sources allowlistées, quota, reprise, SHA-256 et contrôle d'intégrité. Pas de téléchargement implicite. | Connaissances | Proposition recommandée |
| D14 | Support PC initial | Linux x86_64 comme premier profil PC ; Termux ARM64 comme hôte mobile ; Linux ARM64 après preuve de dépendances ; Windows hors premier périmètre tant que l'adaptation n'est pas validée. | Plateforme | Proposition recommandée |
| D15 | Ressources et modèles | Conserver les seuils adaptatifs Termux comme profil existant, pas comme règle universelle. Définir profils Android/Termux/PC avec mesures réelles, budgets par moteur, dégradation sûre et arrêt thermique/batterie. | Ressources | À spécifier |
| D16 | Apprentissage ORION_LEARNING | Par défaut, adaptation limitée à la tâche/session. Tout apprentissage durable nécessite opt-in distinct, révocable, transparence et tests d'effacement/export. | Mémoire/CORE | Bloquant avant toute persistance |
| D17 | Transactions et décisions à effet | ORION peut analyser et préparer ; aucune transaction financière, commande domotique risquée ou action externe irréversible sans permission explicite, résumé des effets et confirmation utilisateur. | Gouvernance | Proposition recommandée |

## 2. Périmètre V10 proposé

### Inclus dans le référentiel
- 8 familles fonctionnelles ;
- 32 domaines principaux ;
- 64 capacités historiques (50 P1 + 14 P2), sans supposer qu'elles couvrent seules toutes les fonctions produit ;
- 10 domaines spécialisés ;
- 12 groupes transversaux ;
- 11 regroupements fonctionnels ;
- 11 rôles internes ;
- 6 espaces mémoire ;
- 12 connexions architecturales ;
- 14 états de cycle de vie ;
- profils APK Android autonome, serveur Termux, serveur Linux PC et client Web/PWA.

### Hors périmètre par défaut
- exécution arbitraire de commandes shell depuis l'API ou le modèle ;
- contrôle Android distant non autorisé par les permissions de l'appareil ;
- écoute ou capture caméra permanente ;
- accès ou automatisation non autorisés de comptes tiers ;
- contournement des API officielles ou protections de plateformes ;
- transactions financières autonomes ;
- diagnostic ou traitement médical ;
- reconnaissance biométrique obligatoire ;
- apprentissage durable ou enregistrement personnel implicite ;
- téléchargement de gros contenus sans confirmation ;
- revendication de disponibilité d'un moteur ou adaptateur absent.

## 3. Contrat d'autorité recommandé

1. L'identité ORION et la politique CORE sont uniques au niveau du produit.
2. Chaque tâche a exactement un CORE autorité désigné pour l'admission, les permissions et la validation finale.
3. L'APK doit fonctionner de manière autonome : si le serveur est absent, le CORE Android conserve l'autorité et utilise ses capacités locales.
4. Quand un serveur est utilisé comme runtime primaire autonome, il porte l'autorité de cette instance ; les autres clients n'élèvent pas leurs permissions.
5. Un serveur complémentaire à l'APK fournit des capacités par contrat ; il ne crée pas une seconde décision contradictoire pour la même tâche.
6. La bascule d'autorité est explicite, versionnée, auditée et ne peut pas produire deux tâches actives pour un même identifiant.
7. Qwen/GGUF, agents, groupes, moteurs et outils ne sont jamais autorités de politique.

## 4. Conditions de gel

Le dossier peut être gelé lorsque :
- les décisions marquées « À valider » ou « Bloquant » ont une résolution écrite ;
- chaque proposition retenue est reflétée dans les contrats 32/64, la matrice plateforme et les scénarios ;
- les divergences entre le catalogue, le registre 64, les runtime contracts et les PR #85/#86 sont réconciliées ;
- les statuts d'implémentation restent strictement fondés sur des preuves ;
- les exclusions et limites sont publiées avec la version V10.

**Important :** les propositions recommandées dans ce document ne sont pas des décisions prises au nom de l'utilisateur. Les décisions utilisateur restent en attente tant qu'elles n'ont pas été explicitement confirmées.

| D18 | Socle cognitif 50 capacités | Ajouter les 50 capacités comme exigences obligatoires distinctes des 32 domaines ; conserver chaque identifiant et test propre même si plusieurs exigences partagent un moteur. Aucun statut VALIDÉ sans preuve E2E par exigence. | CORE cognitif | Proposition recommandée |
| D19 | Façade mémoire unique | Tout accès aux six espaces passe par une façade CORE unique, y compris les adaptateurs de repli. Si l'autorisation ou l'intégrité ne peut être prouvée, désactiver la lecture personnelle et continuer sans mémoire. | Sécurité + mémoire | Code corrigé sur branche de réparation ; tests en attente |
| D20 | Migration mémoire V3 | La lecture personnelle/conversationnelle est conditionnée à une preuve d'intégrité et de migration complète ou à une garantie équivalente strictement bornée aux espaces concernés. Les données legacy en clair ne sont jamais réputées sûres par simple présence d'un déchiffreur. | Sécurité + mémoire | Bloquant |
| D21 | Contrat de contexte commun | Définir un contrat partagé pour le contexte conversationnel, la mémoire et les connaissances transmis à tous les chemins de génération. Tout chemin sans historique doit le déclarer explicitement et ne pas être certifié équivalent au pipeline principal. | CORE + moteurs | Proposition recommandée |
| D22 | Qualification d'intention hybride | Conserver la normalisation/règles déterministes comme voie rapide ; compléter par qualification linguistique bornée, puis validation CORE. Une intention supposée ne déclenche jamais seule une action sensible. | CORE cognitif | Proposition recommandée |
| D23 | Mesures matérielles par plateforme | Séparer mesures physiques, estimations navigateur et valeurs inconnues. Aucun profil de performance Android/Termux/PC ne peut être certifié à partir de valeurs estimées uniquement. | Plateforme + ressources | Bloquant avant validation physique |
| D24 | Contrat Android↔serveur | Résultats typés distinguant succès/indisponibilité/erreur/refus/annulation ; fallback APK local obligatoire si le serveur est indisponible ou ne possède pas la capacité ; contexte versionné, borné et protégé ; autorité CORE explicitement désignée. | Android + serveur + CORE | Proposition recommandée |
| D25 | Context transport profile | Conserver des budgets de transport distincts par plateforme, mais les déclarer dans un contrat commun avec provenance, priorité et troncature signalée. Ne jamais présenter un contexte tronqué comme complet. | Android + serveur | Proposition recommandée |
| D26 | Gouvernance des regroupements et cycle de vie | Conserver les 11 regroupements comme coordination transverse, avec propriétaire de domaine unique par tâche et CORE comme seule autorité. Couvrir les 14 états et transitions par tests ; ne jamais confondre état logiciel avec mesure matérielle confirmée. | Architecture + CORE | Proposition recommandée |

| D27 | Consentement et intégrité personnelle | La lecture/écriture personnelle exige simultanément le consentement explicite et un vérificateur réel de migration/intégrité. Le vérificateur est refusé par défaut et en cas d'erreur ; aucun adaptateur absent ne peut activer la mémoire. | CORE + sécurité mémoire | Code corrigé ; intégration du vérificateur V3 bloquante |
| D28 | Coffre privé honnête | Tant que le chiffrement authentifié au repos, les clés par plateforme et la récupération ne sont pas prouvés, le coffre reste volatil ; export et restauration sont désactivés et aucun statut « chiffré » n'est affiché. | Sécurité + stockage | Bloquant |
| D29 | Santé de la connexion mémoire | `memory-to-core` ne devient `OK` que si la façade unique, le routage CORE, le chiffrement, l'intégrité de migration et la récupération chiffrée sont tous vérifiés. La simple présence de six espaces ne suffit pas. | CORE + gouvernance | Règle codée ; validation en attente |
