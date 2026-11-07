# ORION ULTIMATE — Architecture cible du prototype

> Document de référence du prototype complet. Il décrit la cible fonctionnelle avant les essais sur téléphone. Il ne prétend pas que les fonctions non encore intégrées sont déjà opérationnelles.

## Vision

ORION ULTIMATE est une application Android native, centrée sur un assistant personnel multimodal. L'expérience doit évoquer un centre de commande holographique de science-fiction — identité visuelle originale, sans reproduire à l'identique les éléments protégés de JARVIS/Marvel.

Principes non négociables :
- Le cœur de l'application fonctionne dans l'APK ; Termux, Python et un serveur personnel ne sont pas requis à l'exécution.
- Le mode local reste le mode de base. Une connexion distante est facultative, désactivable et clairement signalée.
- Aucune action externe ou sensible n'est lancée silencieusement : permissions Android, confirmation et aperçu selon le niveau de risque.
- Les données personnelles restent sur l'appareil par défaut ; toute synchronisation ou transmission réseau doit être explicite.
- L'interface doit rester lisible et utilisable sur un téléphone Android d'entrée/milieu de gamme.

## Expérience et navigation

### Écran principal — Command Center
- Noyau IA animé au centre, avec états distincts : veille, écoute, réflexion, génération, action, erreur.
- Bandeau de statut réel : moteur, modèle, mémoire disponible, réseau, batterie si autorisé.
- Zone de conversation intégrée au tableau de bord ; aucune barre d'applications Android simulée.
- Raccourcis contextuels vers les modules, pas une collection de boutons décoratifs.
- Panneau d'activité montrant ce qu'ORION fait, ce qu'il attend et ce qui a échoué.

### Modules
1. **Assistant** — conversation, contexte de session, réponses locales ou fournisseur connecté choisi par l'utilisateur.
2. **Mémoire** — préférences et faits explicitement conservés, aperçu/édition/effacement, stockage local chiffré.
3. **Voix** — dictée à la demande, lecture vocale, sélection de langue et test micro. L'écoute permanente n'est pas activée par défaut.
4. **Connaissances** — recherche locale dans les contenus importés, index de documents et recherche Internet facultative.
5. **Actions Android** — ouverture de panneaux système et d'applications par intents autorisés ; aucune modification cachée de réglages.
6. **Automatisations** — routines visibles, planification explicite, aperçu avant exécution et journal d'exécution.
7. **Personnalisation** — thèmes, densité d'affichage, animation réduite et préférences.
8. **Confidentialité & sécurité** — permissions, stockage, réseau, export/suppression, verrouillage et journal de sécurité.
9. **Diagnostic** — état du moteur GGUF, chemin/poids du modèle, mémoire disponible, temps de chargement/génération et erreurs lisibles.

## Architecture technique cible

- Présentation : MainActivity, tableau de bord Canvas léger, écrans/modules indépendants.
- Orchestration : routeur de demandes qui distingue conversation, recherche, action et automatisation.
- IA locale : LlamaCppBridge + modèle GGUF choisi par l'utilisateur. Chargement paresseux, contrôle mémoire, génération annulable, erreurs remontées.
- IA distante facultative : client fournisseur derrière une interface commune ; secrets dans Android Keystore, jamais dans le code ni les journaux.
- Mémoire : politique de conservation + stockage chiffré ; pas de sauvegarde implicite de données sensibles.
- Voix : Android SpeechRecognizer et TextToSpeech, déclenchés par l'utilisateur.
- Actions : allowlist d'intents Android, permissions minimales et confirmation.
- Tâches : WorkManager uniquement pour les tâches que l'utilisateur a explicitement programmées.
- Persistance : préférences locales, historique limité, stockage chiffré des éléments de mémoire.
- Observabilité : événements structurés sans contenu privé par défaut ; diagnostics exportables après validation de l'utilisateur.

## Contraintes matérielles et performances

Appareil de référence actuel : Infinix X6725, Android 15, architecture arm64, environ 3,7 Gio de RAM physique. Le modèle GGUF Qwen2.5-0.5B-Instruct Q4_K_M (~468 Mo) est le modèle de test connu.

Conséquences :
- Chargement du modèle à la demande, jamais au démarrage de l'application.
- Vérifier la mémoire disponible avant chargement et refuser proprement si le seuil de sécurité n'est pas atteint.
- Limiter le contexte, les lots et le nombre de fils CPU ; rendre la génération annulable.
- Ne pas promettre un assistant « toujours à l'écoute » si Android ne permet pas une exécution fiable en arrière-plan.
- Les fonctions lourdes (indexation, téléchargement) doivent être explicites et afficher leur progression.

## États fonctionnels et critères d'acceptation

Chaque module expose un état parmi DISABLED, READY, RUNNING, NEEDS_PERMISSION, NEEDS_CONFIGURATION, ERROR. L'interface doit refléter l'état réel, jamais une étiquette générique.

- IA locale : modèle absent, importé, chargé, en génération et erreur sont distingués ; une demande se termine par une réponse ou un diagnostic visible.
- Conversation : envoi bloqué pendant une requête, annulation possible, historique cohérent.
- Voix : permission demandée au premier usage, état micro visible, retour texte si la reconnaissance n'est pas disponible.
- Actions : chaque action affiche sa destination et exige un geste de l'utilisateur lorsque nécessaire.
- Mémoire : l'utilisateur peut consulter, modifier et supprimer ce qui est retenu.
- Réseau : mode hors ligne clairement identifiable ; aucun appel distant sans choix explicite.
- Sécurité : aucune clé API dans les sources, aucune permission superflue, aucune action arbitraire interprétée comme commande.

## Plan d'intégration

Les étapes sont des jalons internes d'un seul produit, pas des APK séparées :
1. Stabiliser le socle existant (moteur local, diagnostic, conversation).
2. Installer la navigation et le registre de modules communs.
3. Construire le tableau de bord et les écrans de modules.
4. Relier mémoire, voix, connaissances et actions Android.
5. Ajouter les routines explicites et l'IA distante facultative.
6. Vérifier permissions, confidentialité, performances et accessibilité.
7. Compiler une APK intégrée de validation et effectuer les essais réels.

La branche principale reste protégée. Le prototype évolue sur prototype/orion-ultimate-complete ; aucun merge n'est effectué sans décision explicite.
