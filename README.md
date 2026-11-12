# ORION ULTIMATE

Assistant Android natif — branche de développement `build/orion-1.0-apk`.

## État technique suivi

Version Android en cours : **0.9.30-orion-training-pipeline**.

- **ORION Neural Engine** : façade d'orchestration qui isole l'application des détails du backend d'inférence. Le contrat `OrionInferenceBackend` permettra de remplacer progressivement le backend actuel.
- **Backend actuel** : llama.cpp via JNI. ORION n'est donc pas encore un runtime neuronal autonome ; cette abstraction est la première étape.
- **Modèles** : chargement local GGUF. Le modèle compact Qwen2.5 0.5B Instruct Q4_K_M est proposé en option, avec vérification SHA-256.
- **Génération locale** : échantillonnage top-k/top-p/température et pénalité de répétition au lieu du décodage glouton.
- **Diagnostic natif** : phase, nombre de tokens du prompt/de la réponse, durée de préremplissage et durée de génération, sans enregistrer le texte des prompts.
- **Réglages mobiles actuels** : contexte 384 tokens, batch logique 384, micro-batch 32, deux threads CPU. Le batch logique couvre maintenant tout le contexte autorisé, tandis que le micro-batch borne la mémoire de calcul. Ces valeurs restent à mesurer sur les appareils cibles.
- **Correctif 0.9.25** : évite qu'un prompt valide de plus de 128 tokens soit refusé par une capacité de batch inférieure au contexte. Le contexte reste plafonné à 384 tokens sur le profil mobile.
- **Tests de non-régression** : validation du dernier tour utilisateur, de l'inclusion de la mémoire et des références documentaires, et du rejet des questions vides.
- **Mémoire personnelle** : souvenirs explicites chiffrés AES-GCM via Android Keystore.
- **Profil utilisateur** : stockage local chiffré.
- **Connaissances** : bibliothèque documentaire locale, index FTS, extraction PDF textuelle et références de pages.
- **Mode local strict** : aucune bascule automatique vers une API distante lorsque le mode local est sélectionné.

## Chantiers restant à valider ou développer

1. Mesurer la génération réelle sur le téléphone cible (latence de préremplissage, tokens/s, mémoire et stabilité).
2. Corriger les limites de contexte et améliorer le rappel de mémoire/profil dans les réponses.
3. Développer le runtime ORION par étapes, puis comparer un second backend avant toute suppression de llama.cpp.
4. Construire un corpus de qualité et étudier une spécialisation du modèle (fine-tuning/LoRA ou distillation sur matériel adapté).
5. Renforcer les tests automatisés, la reprise après erreur, la voix, l'interface et les fonctions système.

**Important :** aucun modèle fondamental ORION n'a encore été entraîné depuis zéro. La qualité des réponses dépend encore principalement des poids du modèle GGUF chargé.

- **Validation 0.9.25** : la CI doit confirmer la compilation native et l'APK avant toute diffusion de cette révision.

- **Version 0.9.26** : phrase d'activation vocale configurable (« ORION, réveille-toi »), fenêtre d'écoute de 12 secondes pour la commande suivante, tests unitaires dédiés, et deux nouveaux thèmes de tableau de bord (AURORA et CRIMSON). Le micro continu reste limité au premier plan et n'est activé qu'après autorisation explicite.


## Atelier de spécialisation

Le dossier `training/` fournit un pipeline QLoRA pour spécialiser Qwen2.5 0.5B Instruct sur un poste Linux/GPU CUDA, fusionner l'adaptateur et préparer une conversion GGUF. Aucun poids n'a encore été entraîné : le corpus doit être constitué et validé séparément. Le téléphone sert à l'inférence, pas à l'entraînement. Voir `training/README.md`.
