# ORION — organisation et collaboration des agents

## Principes

ORION conserve une seule identité maîtresse et un seul CORE. Les profils d'agents décrivent une identité et un domaine ; ils ne constituent pas à eux seuls une preuve d'implémentation ou une autorisation d'outil.

Chaque profil prévoit deux modes de sortie :
- écrit : formulation, vocabulaire, structure et ton propres à l'agent ;
- vocal : profil vocal propre, sélection d'une voix TTS installée lorsque disponible, sinon paramètres de repli explicitement signalés.

Le profil vocal est une préférence déclarative. Une voix réellement distincte dépend des voix installées et exposées par le moteur TTS de l'appareil. Une simple variation de hauteur ne doit pas être présentée comme une nouvelle voix neuronale.

## Deux niveaux d'agents

### Principaux — interaction directe fréquente
- ORION : identité maîtresse, arbitrage et synthèse.
- ATHENA : stratégie et décision.
- HEPHAESTUS : développement et ingénierie.
- THOTH : sciences, mathématiques et recherche spécialisée.
- SESHAT : connaissances, structuration et provenance.
- HARMONIA : coordination des missions.
- BES : conversation et convivialité.

### Secondaires — expertise de fond
ARGUS, HYGIEIA, HORUS, PTAH, MNEMOSYNE, SOPHIA, APOLLO, HERMES, IRIS, MAAT, ISIS, KRONOS, DEMETER et TALOS.

Le niveau décrit le mode d'interaction habituel, pas l'importance ni la compétence. Le CORE peut mobiliser un agent secondaire comme responsable direct d'une mission correspondant à son domaine.

## Collaboration inter-agents

OrionMasterAgent fournit désormais à chaque spécialiste une interface de collaboration optionnelle. Un agent peut demander l'aide d'un autre spécialiste enregistré ; le destinataire exécute son véritable adaptateur et renvoie un résultat à l'appelant.

Le bus :
- n'accepte que des identifiants connus et des adaptateurs réellement enregistrés ;
- conserve les échanges dans une mission isolée ;
- donne la priorité aux messages CRITICAL puis HIGH, NORMAL et LOW ;
- interdit les routes qui repassent par un agent déjà consulté ;
- limite le nombre de messages, la longueur des routes, les contenus et le nombre de dispatches ;
- contient les erreurs d'un adaptateur et les expose au demandeur ;
- ne transforme pas une persona du catalogue en agent opérationnel sans adaptateur.

Les requêtes d'aide sont bornées et explicites. L'agent de synthèse demande automatiquement l'aide de MNEMOSYNE ou du spécialiste de recherche uniquement si la demande contient un besoin clair et qu'aucune tâche dépendante ne fournit déjà ces résultats. Une conversation ordinaire ne crée donc pas de requête artificielle. Les agents ne doivent pas lancer de débats circulaires ni dupliquer une tâche sans justification.

## État d'intégration et limites

- Organisation primaire/secondaire et profils de communication : implémentés dans orion-core.
- Profils vocaux des 21 personas : déclarés ; résolution vers une voix installée ou repli TTS implémentée.
- Sortie Android : le sélecteur des 21 identités est ajouté dans la messagerie ; le profil choisi est injecté dans l'instruction système du modèle local et les réponses vocales/aperçus passent par le profil vocal correspondant. La distinction réelle des timbres dépend toujours des voix installées sur l'appareil.
- Collaboration dans le moteur de tâches : raccordée au contexte de OrionMasterAgent ; les tests ciblés doivent confirmer les échanges directs et le rejet des boucles.
- Catalogue de 21 personas : toujours distinct des adaptateurs exécutables. Les 21 identités peuvent converser via le modèle général avec leur style propre, mais leurs outils et expertises spécialisées ne sont disponibles que lorsqu'un adaptateur métier réel est fourni à l'orchestrateur.
- Le partage de mémoire reste soumis aux politiques du CORE ; la communication entre agents ne donne pas un accès libre aux souvenirs personnels ou aux capacités sensibles.

## Validation requise

Tests ciblés ajoutés : NOT RUN. Aucun workflow CI n'a été déclenché sur cette branche afin de préserver le quota GitHub Actions. Avant intégration, exécuter :orion-core:test et :android-app:app:testDebugUnitTest, puis compiler l'APK. Les voix réellement installées, le comportement vocal et les performances doivent ensuite être vérifiés sur un appareil Android cible. Aucun résultat de ces validations n'est présumé par ce document.
