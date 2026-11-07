# ORION — Plan de diagnostic du moteur GGUF

Statut : préparation uniquement. Aucun fichier de l'application n'est modifié par ce document.

## Constat confirmé
- Application testée : ORION 0.7.1.
- Modèle importé : Qwen2.5-0.5B-Instruct GGUF Q4_K_M.
- Fichier interne affiché : active-model.gguf, environ 468 Mo.
- Bibliothèque native : « disponible ».
- Le mode local peut être coché et enregistré.
- Après l'envoi d'un message, l'interface reste utilisable mais demeure sur « ORION analyse votre demande… ».

## Ce que cela indique
Le traitement semble rester dans le worker en arrière-plan plutôt que bloquer l'interface Android. Le code actuel n'affiche pas d'étapes détaillées entre le début du traitement, le chargement llama.cpp, la tokenisation, le décodage et la génération. La cause exacte n'est donc pas encore établie.

## Correctifs à préparer
1. Ajouter des états visibles distincts : préparation, vérification RAM, chargement GGUF, modèle prêt, génération, réponse terminée.
2. Ajouter des journaux Android structurés autour du chargement natif, de l'initialisation du contexte, de la tokenisation et de chaque étape de décodage.
3. Afficher les erreurs complètes dans une zone de diagnostic accessible, sans laisser l'écran bloqué sur un état générique.
4. Vérifier la mémoire réellement disponible juste avant le chargement et relever le pic de mémoire si possible.
5. Réduire les paramètres initiaux pour ce téléphone : contexte de départ 384 tokens, batch/ubatch modestes et 2 threads, puis mesurer avant d'augmenter.
6. Vérifier que le modèle est bien un GGUF Qwen2.5 Instruct compatible et que le chargement retourne effectivement true.
7. Vérifier le format de prompt Qwen2.5 Instruct/ChatML, les tokens de fin et le décodage UTF-8.
8. Ajouter une limite de génération raisonnable et une gestion d'erreur contrôlée.
9. Tester séparément le chargement du modèle et la génération d'une réponse très courte.
10. Vérifier l'APK final : ABI arm64-v8a, présence de la bibliothèque native, signature GGUF et logs sur l'appareil.

## Précaution technique
Un simple délai d'attente Kotlin ne doit pas prétendre annuler un appel JNI bloqué. Il faut éviter de libérer le modèle pendant qu'un thread natif l'utilise. La correction doit gérer proprement l'annulation et le déchargement, ou signaler qu'un redémarrage du moteur est nécessaire.

## Critères d'acceptation
- Le chargement réussit ou retourne une erreur lisible.
- Une demande de test courte obtient une réponse.
- L'interface indique l'étape exacte et reste réactive.
- Une erreur ne bloque pas les demandes suivantes.
- Le mode connecté reste intact.
- Aucun secret/API key n'est inscrit dans les logs.

## Ordre de travail
Diagnostic instrumenté → correction native → test sur appareil → APK de test séparée. Ne pas remplacer la version installée avant validation.
