# ORION BRIDGE — règles de sécurité

- L'outil doit être exécuté localement par le propriétaire du téléphone.
- Ne jamais ajouter de serveur distant, tunnel public ou shell arbitraire.
- Toute lecture de fichier doit rester sous la racine du projet et exclure les liens symboliques.
- Les dossiers de données, bases, modèles, secrets et identifiants sont hors périmètre par défaut.
- Toute future fonction d'écriture devra afficher le diff, créer une sauvegarde et exiger une confirmation explicite.
- Les commandes de test futures devront être prédéfinies et autorisées individuellement ; aucune chaîne de commande fournie par un utilisateur distant ne sera exécutée.
- Ne jamais afficher ni journaliser mots de passe, jetons, clés privées ou contenu de mémoire.
