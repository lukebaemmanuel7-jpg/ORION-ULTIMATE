# ORION ULTIMATE 0.8.4-dev — Android + adaptive runtime foundation

Cette version fusionne les composants Android de Open Jarvis et le moteur ORION 0.6.2.

- Application Android autonome visée : `com.orion.assistant`.
- Interface HUD ORION en Compose, thème JARVIS par défaut.
- Modules hérités Open Jarvis disponibles dans `com.openjarvis.*`.
- Moteur local ORION : mémoire, documents, import GGUF, JNI/llama.cpp, rappels et service vocal.
- Aucun besoin de Termux/Python à l'exécution.
- Les fonctions d'accessibilité, notifications et overlay restent facultatives.

Lire `docs/FUSION_OPEN_JARVIS_ORION_0.7.0.md` avant la compilation. La compilation et les tests sur appareil restent à effectuer; cette archive ne constitue pas un APK validé.


## Règle obligatoire — architecture adaptative multiplateforme

ORION doit s'adapter à presque tout environnement compatible : Android, Windows et Linux, sur téléphone, PC portable, PC fixe ou serveur. Il détecte les capacités réelles, sélectionne les modèles et fonctionnalités compatibles, ajuste sa consommation et reste autonome lorsque les autres appareils ou Internet sont indisponibles.

La spécification, les exigences de sécurité et les portes de validation sont définies dans [docs/ADAPTIVE_MULTIPLATFORM_ARCHITECTURE.md](docs/ADAPTIVE_MULTIPLATFORM_ARCHITECTURE.md). Cette règle s'applique à chaque nouvelle fonctionnalité, intégration, modèle et correction. Elle ne signifie pas que toutes les plateformes sont déjà implémentées ou validées : chacune doit réussir ses tests avant d'être annoncée comme prise en charge.

Une première fondation est maintenant ajoutée : noyau Kotlin/JVM partagé `orion-core` (profil, politique, Broker de modèles et planificateur de nœuds), adaptateur Android, profileur JVM Windows/Linux et package Python de compatibilité Windows/Linux/Termux. Le chargement GGUF Android est protégé par un budget mémoire et thermique adaptatif. Le planificateur distant ne transfère rien : un nœud doit être joignable, appairé et soumis à une approbation explicite. Le suivi exact des composants livrés et des validations restantes est dans [docs/ADAPTIVE_IMPLEMENTATION_STATUS.md](docs/ADAPTIVE_IMPLEMENTATION_STATUS.md). Les tests sont ajoutés mais pas encore exécutés; Windows/Linux ne disposent pas encore d'une application, d'installateurs ni de services ORION complets. Les instructions d'utilisation et de test du package Python sont dans [desktop-runtime/README.md](desktop-runtime/README.md).

## Chantier 0.8.0 — mémoire personnelle et contrôle applicatif

La mémoire personnelle conserve les faits explicitement confiés à ORION (« Souviens-toi que… »), dans le stockage local chiffré. La mémorisation personnelle est désactivée par défaut et doit être activée dans l’écran Mémoire. Les mots de passe, codes de validation, clés privées, phrases de récupération, données de paiement/médicales et identifiants personnels sensibles sont refusés. La mémorisation peut être désactivée dans l'écran Mémoire.

Le pilotage d'applications utilise le service Accessibilité Android activé manuellement. Les champs de mot de passe et les zones de rédaction des applications de messagerie/e-mail/navigateur/paiement ne sont pas remplis automatiquement; les boutons d'envoi, publication, suppression, achat, transfert et soumission sont bloqués dans cette version. Les connexions à des comptes tiers devront être ajoutées individuellement via des mécanismes officiels avec consentement et révocation.


## Révision 0.8.2-dev — intégration de la recherche Web

- La recherche Web HTTPS est désormais accessible depuis le tableau de bord principal Compose, et non uniquement depuis l'ancienne activité de compatibilité.
- La requête n'est envoyée qu'après action explicite sur « RECHERCHER »; les résultats sont affichés dans ORION et seuls les liens HTTPS validés peuvent être ouverts.
- Version source portée à `0.8.2-dev` (`versionCode=15`).
- Historique de la branche de référence : 44 tests Python et 4 sous-tests avaient été rapportés comme réussis à cette étape antérieure. Ce résultat ne valide pas les nouveaux modules ajoutés ensuite; consulter les rapports CI du commit courant.
- La compilation Android/NDK et le test sur Infinix restent des portes de validation obligatoires.


## Durcissements 0.8.2-dev

- Import GGUF limité à 2 Go, avec contrôle continu de l'espace libre et conservation d'une réserve minimale de 512 Mo.
- Paramètres llama.cpp ajustés : batch logique de 1024 tokens et micro-batch de 128 pour éviter de rejeter les prompts dépassant 128 tokens.
- Nom de l'artefact GitHub Actions aligné sur la version 0.8.2-dev.
- Cette version reste une version de développement : compilation Android complète et essais sur appareil requis.


## Point 14 — intégration et validation de livraison

Le registre de clôture, la matrice des points 1 à 13, les commandes de validation, les portes Android/Termux/fédération et les critères de fusion sont définis dans [docs/POINT_14_INTEGRATION_AND_RELEASE_VALIDATION.md](docs/POINT_14_INTEGRATION_AND_RELEASE_VALIDATION.md). Le complément d’outillage (audit structurel en lecture seule et workflow Android sans APK) est documenté dans [docs/POINT_14_CI_AND_STATIC_AUDIT.md](docs/POINT_14_CI_AND_STATIC_AUDIT.md). Ce document distingue strictement les sources présentes des tests réellement exécutés. À ce stade, les builds complets, les tests et la validation sur Infinix restent en attente; la PR demeure en brouillon.

## Phase 2 — finalisation opérationnelle

Le plan détaillé, les dépendances, les critères d'acceptation et la matrice PASS/BLOCKED/NOT TESTED sont définis dans [`docs/PHASE_2_FINALISATION_OPERATIONNELLE.md`](docs/PHASE_2_FINALISATION_OPERATIONNELLE.md). Ce document ne prétend pas que les validations matérielles ou les tests CI sont déjà réussis.
