# ORION V10 — matrice de couverture par plateforme (32 domaines)

**Statut :** audit documentaire initial — à compléter par preuves de code et validations de plateforme  
**Base :** dossier maître V10, PR #85 Android, PR #86 serveur et contrats d'architecture du 22/12/2026.

## 1. Légende

- **A** : source/implémentation candidate présente dans le client Android ; ne signifie pas validation sur appareil.
- **S** : fonction intégrée au serveur candidat PR #86 ; ne signifie pas validation Termux/PC.
- **P** : couverture partielle, limitée ou dépendante de configuration.
- **R** : code source conservé, mais non raccordé au CORE serveur de référence.
- **N** : non connecté ou non démontré dans le runtime considéré.
- **S*** : même service serveur candidat destiné à être portable ; installation et exécution PC non validées.

Les statuts sont volontairement prudents. « Non démontré » n'est pas une affirmation que le code n'existe nulle part. La matrice décrit les preuves actuellement disponibles dans les sources examinées.

## 2. Couverture initiale

| Domaine | Mission courte | Android APK autonome | Termux / serveur candidat | Linux PC | Web/PWA |
|---:|---|---|---|---|---|
| 01 | Compréhension linguistique | A — CORE/routeur et moteurs locaux candidats | P — Qwen optionnel, pas moteur de politique | Même code serveur visé ; installation PC non validée | UI cliente ; dépend de CORE |
| 02 | Raisonnement et résolution | A — CORE/MasterAgent candidats | P — CORE serveur limité au premier routage | Même code serveur visé ; preuves PC absentes | Restitution cliente ; pas autorité |
| 03 | Analyse décisionnelle | A/P — domaines spécialisés et calculs présents | R — sources conservées, non raccordées au CORE serveur | R — intégration portable non démontrée | P — dépend des moteurs exposés |
| 04 | Contexte et adaptation | P — mémoire chiffrée candidate, chemins à tester | N — mémoire serveur désactivée | N — dépôt mémoire portable non intégré | P — contexte de session, persistance non présumée |
| 05 | Conversation | A — ChatView et CORE local | P — API/console ; conversations durables non connectées | P — console serveur ; installation PC non validée | A — interface conversationnelle |
| 06 | Voix | A/P — SpeechRecognizer/TTS présents, activation à valider | N — service vocal serveur non connecté | N — intégration PC non spécifiée | P — Web Speech selon navigateur |
| 07 | Vision | A/P — moteur Android source, test appareil requis | N — adaptateur vision serveur non connecté | N — backend vision PC non validé | P — MediaPipe/EfficientDet local, assets requis |
| 08 | Multimodal | P — chemins texte/document/image partiels | N — pas de pipeline multimodal serveur complet | N — non démontré | P — capacités navigateur bornées |
| 09 | Tâches personnelles | A — TaskManager et journal candidat | P — admission serveur ; gestionnaire de tâches durable absent | P — ordonnanceur serveur, tâches persistantes non validées | A/P — vue tâches et API cliente |
| 10 | Planification/calendrier | P — planification locale ; connecteur calendrier non prouvé | N — non connecté | N — non connecté | P — interface de planification, sources à connecter |
| 11 | Projets et workflows | A — orchestrateur/agents candidats | N — agents non connectés au serveur CORE | N — non connecté | P — vues projets/agents, exécution limitée |
| 12 | Assistance personnelle | P — composition CORE et services locaux | P — serveur général, effets personnels non connectés | P — serveur général, effets non connectés | P — interface, actions autorisées limitées |
| 13 | Recherche Web/documentaire | A — fournisseurs locaux candidats | S — recherche Web bornée intégrée, pas de récupération page complète | S* — même API prévue ; déploiement PC non testé | P — moteur client et résultats bornés |
| 14 | Recherche scientifique | A — Thoth et fournisseurs recherche présents | N — moteurs scientifiques non connectés | N — non connecté | P — recherche/Thoth selon modules Web |
| 15 | Documents | A — parseurs Office/PDF/image/texte et OCR candidats | S — parseur serveur en mémoire ; PDF optionnel, OCR OFF | S* — parseur serveur candidat ; install PC non validée | A/P — import CORE, OCR local et assets requis |
| 16 | Connaissances/Kiwix | P — RAG local ; Kiwix non intégré à l'APK actif | P — statut bibliothèque ; Kiwix/acquisition non connectés | P — sources conservées ; indexation serveur non connectée | P — RAG local ; ZIM non connecté |
| 17 | Ingénierie logicielle | A/P — module spécialisé source, portée à auditer | N — service spécialisé non connecté | N — non connecté | P — atelier/outils de développement |
| 18 | Administration système | P — permissions et diagnostics bornés | S — télémétrie hôte en lecture seule | S* — télémétrie prévue ; installation PC non validée | P — diagnostics navigateur/bridge en lecture seule |
| 19 | Réseaux/connectivité | P — APIs réseau limitées | P — recherche fixe et loopback ; pas d'outils réseau généraux | P — mêmes limites serveur, déploiement non testé | P — Network Information/sondes HTTPS whitelist |
| 20 | Matériel/capteurs/IoT | P — capteurs Android et permissions à valider | N — contrôle matériel non connecté | N — adaptateur matériel PC non validé | P — découverte Home Assistant lecture seule |
| 21 | Création rédactionnelle | A — génération locale si modèle chargé | P — Qwen facultatif, sinon indisponible | P — modèle/backend à installer | A/P — atelier rédactionnel et modèle selon configuration |
| 22 | Médias visuels/audio | P — parité native à établir | N — service médias serveur non connecté | N — non connecté | P — SVG, WAV synthétique et carton WebM bornés |
| 23 | Simulation/modélisation | P — calculs présents, simulation spécialisée non démontrée | N — moteur simulation non connecté | N — non connecté | P — outils déterministes limités |
| 24 | Robotique/automatisation | P — Accessibility bornée candidate ; pas de robotique physique | N — automatisation serveur non connectée | N — non connecté | P — planification/outils ; aucun pilotage physique prouvé |
| 25 | Santé/bien-être | P — informations générales/sport, sans diagnostic | N — intégration santé serveur non connectée | N — non connecté | P — module informatif, limites médicales |
| 26 | Mobilité/déplacements | P — fournisseur/API à vérifier sur Android | N — routeur mobilité non connecté au serveur | N — non connecté | P — Photon/OSRM/Valhalla ; pas de transports collectifs actifs |
| 27 | Maison intelligente | P — client/permission à établir | N — domotique serveur non connectée | N — non connecté | P — Home Assistant REST lecture seule |
| 28 | Environnement/agriculture/alimentation | A — spécialiste agriculture/énergie présent en source | R — modules spécialisés conservés, non connectés | R — non connecté au serveur | P — calculs et vues selon modules Web |
| 29 | Finance/économie | A — moteur décision économique candidat | R — pas de moteur financier serveur connecté | R — non connecté | P — calculs/analyses, aucune transaction |
| 30 | Commerce/entrepreneuriat | A — spécialiste business présent en source | R — non connecté au serveur CORE | R — non connecté | P — module business présent dans l'application source |
| 31 | Gouvernance données/analytique | P — repositories et analytics candidats | P — DATA fabric prêt, analytics métier non connecté | P — DATA fabric prévu ; PC non validé | P — RAG/index et diagnostics partiels |
| 32 | Continuité/sauvegarde/résilience | A/P — sauvegarde chiffrée candidate, device test requis | P — DATA fabric et lifecycle ; backup complet non connecté | P — persistance et recovery à valider | P — contrats et flux backup explicite |

## 3. Constats transversaux

### Android autonome
- Le candidat Android garde un CORE local, un moteur GGUF natif, la mémoire chiffrée, les tâches, les agents, la recherche et les parseurs/OCR locaux.
- Aucun modèle GGUF n'est fourni automatiquement dans l'APK ; import d'un modèle compatible et essais RAM/thermiques sont requis.
- Le service Accessibility de PR #85 couvre un ensemble borné d'actions UI, pas un contrôle illimité des applications.
- La parité Kiwix/ZIM et les intégrations sociales dédiées ne sont pas présentes dans la composition Android active examinée.
- La tête actuelle de PR #85 est `93e900a27f1def8af19e86681a8dc66317242f2b`. Aucun workflow `pull_request` n'a été retourné pour ce SHA lors de l'audit. Le succès antérieur sur `337b998a7c141c332234514ba5e8d8bc82f2b0ff` ne prouve donc pas la validation de la tête actuelle. Aucun APK n'a été construit et aucun test appareil n'est revendiqué.

### Termux / serveur
- PR #86 fournit un CORE serveur, API locale authentifiée, admission bornée, télémétrie, calculatrice simple, état de bibliothèque, recherche Web bornée et parsing documentaire en mémoire.
- La validation GitHub Actions associée à la tête actuelle PR #86 `1069eed20b6f46f45566441abf161d73a01239a8` est terminée avec succès (run `51858210242`).
- Cette réussite valide le workflow serveur, pas le fonctionnement sur le téléphone, l'installation PC ni les capacités non connectées.
- Mémoire privée, conversations durables, Kiwix/acquisition, export documentaire, science avancée, agents/skills, automatisation, voix, fédération et vision restent non connectés au CORE serveur.

### Linux PC
- Le contrat de portabilité vise Linux x86_64 en premier.
- Le code serveur est conçu pour externaliser chemins et paramètres et isoler les adaptateurs hôte.
- Aucune installation propre PC, aucun démarrage/arrêt/reprise PC et aucune matrice de dépendances verrouillées n'est démontré dans les preuves examinées.
- Linux ARM64 dépend de la disponibilité des dépendances natives ; Windows est hors du premier profil de support.

### Web/PWA
- Le Web/PWA est une interface cliente et peut héberger des adaptateurs navigateur locaux ; il ne devient pas l'autorité système.
- Les adaptateurs visuels, documents, réseau, médias, mobilité et Home Assistant ont des limites propres et ne doivent pas être confondus avec des services universels.

## 4. Règles de parité à compléter

Pour chaque domaine, la fiche détaillée doit répondre à ces questions :
1. Le domaine doit-il fonctionner entièrement hors ligne ?
2. Doit-il fonctionner dans l'APK sans Termux ?
3. Quelles fonctions nécessitent un serveur Termux/PC ?
4. Quels moteurs et adaptateurs sont obligatoires ou facultatifs ?
5. Que se passe-t-il si le réseau, le serveur ou le modèle est absent ?
6. Quelles données sont locales, chiffrées, synchronisées ou exclues ?
7. Quelles permissions Android ou OS sont requises ?
8. Quels tests prouvent la parité fonctionnelle et la sécurité ?
9. Quelle fonction est explicitement absente sur chaque plateforme ?
10. Quelle capacité doit rester disponible en mode dégradé ?

## 5. Gates de validation par plateforme

### APK
- Build autorisé uniquement après stabilisation complète et gel explicite.
- Tests JVM, permissions, migrations, chiffrement, mode sans Termux, mode serveur présent/absent, import modèle et ressources.
- Validation physique : installation, démarrage, mémoire, chauffe, batterie, arrêt/reprise, Accessibility, OCR, documents et sauvegarde.

### Termux
- Installation propre et mise à jour sans altérer DATA utilisateur.
- Démarrage/arrêt, verrouillage, reprise, Termux:Boot opt-in, wake lock, processus tué, stockage faible, RAM faible, logs et récupération.
- Tests des modules conservés contre le CORE serveur réellement utilisé.

### Linux PC
- Installation propre x86_64, configuration externe, démarrage/arrêt, permissions fichiers, dépendances verrouillées, sauvegarde/restauration, charge et récupération.
- Validation distincte des capacités accélérées et des modèles plus grands.

### Web/PWA
- Tests navigateurs pris en charge, permissions, CORS, assets locaux, quotas, timeouts, données non fiables et refus lorsque l'adaptateur n'est pas disponible.

## 6. Limites de cette matrice

Cette matrice est un premier tri documentaire. Les statuts A/P/R ne remplacent pas une revue ligne par ligne des appels, des imports, des permissions et des tests. Chaque statut doit ensuite être relié à un fichier, une fonction, un commit, un test exécuté et une plateforme précise. Toute ligne sans preuve doit rester « à auditer » plutôt que recevoir un statut positif.

**Conclusion :** la cible de parité est désormais explicitée pour les 32 domaines, mais aucune parité complète Android/Termux/PC n'est revendiquée. Les priorités de conception sont l'APK autonome, le serveur portable Linux/Termux, et des adaptateurs Web qui restent subordonnés à CORE.
