# ORION ULTIMATE

Assistant Android natif — branche de développement `build/orion-1.0-apk`.

## Version en préparation

**0.9.44 — Conversation Intent Fix**

- **Moteur local** : génération GGUF via llama.cpp/JNI, avec profil mobile conservateur et diagnostic des phases d'inférence.
- **Recherche locale** : index SQLite FTS4/BM25 sur les documents importés et les ressources de connaissances intégrées.
- **FAQ hors ligne** : corpus français de questions/réponses de base couvrant l'apprentissage, les mathématiques, les sciences, l'informatique, les réseaux, la programmation, l'IA et la sécurité numérique.
- **Indexation des FAQ** : chaque entrée Q/R est traitée comme un passage distinct pour améliorer le rappel.
- **Raisonnement de requête** : classification d'intention, filtrage des mots-outils français, correspondance morphologique prudente et sélection d'extraits.
- **Confidentialité** : les questions personnelles restent locales et ne sont pas envoyées aux sources web.
- **Mémoire personnelle** : stockage local chiffré AES-GCM via Android Keystore.
- **Documents** : import TXT, Markdown, JSONL et PDF textuels, avec limites de taille et références de pages.
- **Voix** : commandes au premier plan après autorisation du microphone. L'écoute permanente en arrière-plan n'est pas encore garantie.

## Limites connues

- Le moteur de recherche documentaire et le raisonnement symbolique ne sont pas un grand modèle génératif : la génération dépend du modèle GGUF chargé.
- Le modèle compact Qwen2.5 0.5B Instruct Q4_K_M est adapté aux ressources limitées, mais ses réponses peuvent être lentes et moins approfondies.
- La FAQ est un socle de départ, pas une encyclopédie exhaustive. Les faits récents ou spécialisés nécessitent des sources à jour.
- Aucun modèle fondamental ORION n'a été entraîné depuis zéro. La spécialisation éventuelle (LoRA/QLoRA ou distillation) reste un chantier séparé, à réaliser sur du matériel adapté.
- La latence, la consommation mémoire et la stabilité doivent encore être mesurées sur l'Infinix X6725. Une compilation CI réussie ne remplace pas un essai sur le téléphone.

## Validation

La version 0.9.44 doit réussir les tests unitaires, la compilation native Android, la vérification de l'APK et le dépôt de l'artefact GitHub Actions avant d'être considérée comme livrable.
