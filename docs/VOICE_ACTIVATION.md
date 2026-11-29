# ORION — point 10 : voix et activation intelligente

## Périmètre livré dans cette tranche
- Politique déterministe de réveil/sommeil dans le CORE partagé : accents, ponctuation, espaces, variantes françaises, préfixe ORION facultatif et conservation d'une commande prononcée après la phrase de réveil.
- Module Python Termux correspondant, sans accès microphone implicite. Il traite uniquement le texte fourni par un adaptateur STT explicitement autorisé.
- Politique de confidentialité Termux : microphone désactivé par défaut; activation explicite; toute action externe doit passer par une confirmation séparée, explicite et limitée dans le temps.
- Adaptateur optionnel `termux-runtime/orion_voice_adapter.py` pour Termux:API : capture ponctuelle `termux-speech-to-text` après consentement, synthèse `termux-tts-speak`, commandes sans shell, délais bornés et sorties tronquées. Il ne démarre pas d'écoute continue.
- `VoiceActionConfirmationGate` dans le CORE Kotlin et `VoicePrivacyPolicy` Python : confirmation affirmative exacte, refus explicite, maintien en attente si la phrase est ambiguë, expiration après 30 secondes et identifiant d'action renvoyé sans exécution automatique.
- Les alias de réveil supplémentaires peuvent être fournis au CORE via `additionalWakePhrases`; ils sont normalisés, limités en taille et en nombre de mots.
- Le service Android existant reste le propriétaire de la capture vocale Android et de la synthèse vocale; il utilise la politique du CORE plutôt qu'une liste de phrases locale.
- L'écoute continue reste optionnelle, visible via le service de premier plan et sa notification persistante. L'activation par bouton/dictée reste le mode de repli recommandé.

## Phrases prises en charge
- Réveil : « ORION, réveille-toi », « réveille-toi », « ORION démarre », « démarre ORION », « ORION écoute », « écoute ORION », « ORION active-toi », « active-toi ORION », « bonjour ORION », « salut ORION ».
- Veille : « ORION, mets-toi en veille », « mets-toi en veille », « ORION passe en veille », « passe en veille », « ORION endors-toi », « endors-toi », « ORION veille ».
- Les commandes de veille ne sont reconnues que pendant une session active. Une parole sans phrase de réveil ne déclenche pas de réponse en veille.

## Sécurité et confidentialité
- Aucun enregistrement permanent, téléversement audio ou sauvegarde automatique de transcription n'est ajouté.
- Le service Android ne démarre qu'à la suite d'une action explicite depuis l'écran d'accueil ORION au premier plan et après autorisation RECORD_AUDIO. Android 13+ demande également l'autorisation de notification pour que l'état du service soit plus clairement visible; si elle est refusée, l'application avertit l'utilisateur.
- Les commandes d'activation/désactivation du microphone ont été déplacées vers le HUD d'accueil; aucun bouton micro/dictée n'est affiché dans l'écran Conversation. La conversation conserve uniquement le contrôle de lecture vocale de la dernière réponse.
- La session de dialogue passe automatiquement en veille après 60 secondes sans nouvelle demande; le service de veille reste visible et peut écouter une phrase de réveil tant que l'utilisateur ne l'arrête pas. L'interface lit l'état réel publié par le service, au lieu de conserver uniquement un état optimiste après le clic.
- La synthèse vocale est sérialisée avec la reconnaissance : ORION attend la fin de sa réponse parlée avant de reprendre l'écoute, afin de limiter la retranscription de sa propre voix.
- Android peut interrompre la reconnaissance selon les politiques micro, batterie, disponibilité du moteur français hors ligne ou constructeur. Une notification indique l'état; l'écoute permanente n'est jamais garantie.
- Les actions sensibles, externes ou destructrices ne sont pas exécutées par le moteur vocal : elles doivent passer par les confirmations et autorisations du CORE.
- Aucun mot-clé n'est présenté comme une détection acoustique spécialisée : il s'agit d'une reconnaissance STT standard suivie d'une classification de texte, avec risques de faux positifs/faux négatifs. Ce n'est pas un modèle neuronal de wake-word à faible consommation.

## Limites et validations
- Les tests JUnit couvrent les alias personnalisés, les limites de détection, la confirmation explicite, le refus, l'ambiguïté et l'expiration; ils sont ajoutés mais non exécutés.
- Les tests Python couvrent le consentement microphone, l'adaptateur Termux:API, l'absence d'exécution shell, les confirmations et l'expiration; ils sont ajoutés mais non exécutés.
- Compilation Android/Gradle/NDK, exécution sur Infinix X6725, latence, consommation batterie, disponibilité du pack français et comportement écran verrouillé : NOT TESTED.
- L'adaptateur Termux:API est implémenté mais reste optionnel et non raccordé au `brain.py` historique; le raccordement complet à l'expérience Termux est réservé au point 13. Il nécessite Termux:API installé et autorisé sur l'appareil.
