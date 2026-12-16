# Décision technique — Wake Word ORION (Android)

Date : 16 décembre 2026  
Statut : **moteur candidat retenu; modèle français examiné mais non approuvé; service non intégré**.

## Décision

Retenir **sherpa-onnx Keyword Spotting (KWS)** comme moteur candidat pour le détecteur local ORION, plutôt que d'utiliser Android SpeechRecognizer en écoute continue.

Motifs vérifiables :
- sherpa-onnx documente le keyword spotting et un mécanisme open-vocabulary qui permet de définir des mots-clés personnalisés sans réentraîner le système à chaque expression.
- Le projet annonce le support Android et ARM64.
- Le dépôt sherpa-onnx est sous licence Apache-2.0.

Références :
- Projet et licence : https://github.com/k2-fsa/sherpa-onnx
- Documentation KWS : https://github.com/k2-fsa/sherpa/blob/master/docs/source/onnx/kws/index.rst
- Application Android KWS de référence : https://k2-fsa.github.io/sherpa/onnx/kws/apk.html

## Limite de la décision

Le moteur logiciel est retenu comme candidat, mais **aucun modèle acoustique n'est encore approuvé**. Les licences des modèles sont indépendantes de la licence du moteur. Aucun modèle ne doit être téléchargé ou embarqué avant vérification de sa licence, de son empreinte, de sa taille, de sa compatibilité ARM64 et de sa capacité à détecter « ORION » en français, y compris dans un environnement bruyant.

Un modèle multilingue ne sera pas présumé compatible simplement parce que le moteur supporte le KWS. Le modèle doit réussir une évaluation sur l'appareil cible avant intégration.

## Politique d'activation et de confidentialité

- Désactivé par défaut; aucun microphone ouvert au démarrage de l'application.
- Activation uniquement après action explicite dans l'application visible, explication claire et permission Android RECORD_AUDIO accordée.
- Pour une écoute en arrière-plan, service de premier plan de type microphone, notification persistante visible, action d'arrêt immédiat et état ON/OFF clairement affiché.
- Sur Android 14+ ciblé par l'application, démarrer le service microphone pendant que l'activité est visible; respecter les restrictions while-in-use et les permissions spécifiques au type de service.
- Traitement local uniquement; pas d'envoi de flux audio au réseau et pas d'enregistrement audio persistant.
- Le mot-clé ne fait que réveiller le flux vocal existant. Il ne déclenche ni commande sensible ni action métier sans confirmation adaptée.
- Arrêt immédiat en cas de retrait de permission, d'erreur du moteur, de manque de mémoire ou de demande utilisateur.
- Le mode à la demande actuel reste disponible si KWS est indisponible.

Références Android :
- https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- https://developer.android.com/about/versions/14/changes/fgs-types-required

## Critères avant activation

1. Sélection d'un modèle et vérification séparée de sa licence.
2. Test de détection du mot ORION en français et faux positifs/faux négatifs.
3. Mesure CPU, RAM, batterie et température sur l'appareil cible.
4. Vérification du comportement permission, notification, verrouillage écran, arrêt et redémarrage.
5. Tests confirmant qu'aucun audio brut n'est persisté ou transmis.
6. Approbation utilisateur explicite avant toute activation permanente.

## État actuel

- Moteur candidat choisi : sherpa-onnx KWS.
- Modèle ORION français : candidat communautaire repéré mais non adapté/validé pour ce mot-clé; non téléchargé.
- Service Android `OrionWakeWordService` : squelette de cycle de vie présent; il vérifie RECORD_AUDIO, crée le canal/notification foreground, puis s'arrête immédiatement en l'absence d'adaptateur KWS validé.
- Déclaration du service microphone et permissions foreground : présentes dans le manifeste (à confirmer par compilation et exécution).
- Capture audio, adaptateur KWS, détection et déclenchement depuis l'interface : absents.
- Écoute permanente : non activée.
- Voix à la demande existante : conservée.

**Ne pas marquer le Wake Word comme implémenté tant que les six critères ne sont pas prouvés.**


## Évaluation du candidat français repéré — 16 décembre 2026

La fiche publique du modèle sherpa-onnx-kws-zipformer-fr-3M-2026-08-08 le décrit comme un détecteur streaming de phrases françaises courtes orientées sécurité/détresse et déclare Apache-2.0. Cette fiche n'établit pas une validation du mot « ORION », de l'accent congolais/français, des bruits ambiants, ni de la consommation sur l'Infinix X6725.

Conclusion : **candidat de recherche seulement, rejeté comme modèle de production à ce stade**. Ne pas intégrer un service microphone autour d'un modèle non validé. Il faut d'abord un corpus d'évaluation autorisé et non sensible, des tests positifs/négatifs, des mesures de faux réveils par heure, de latence, RAM, CPU, batterie et température. Aucun audio de l'utilisateur ne doit être collecté pour ce développement sans consentement explicite.


## Squelette de service Android — 16 décembre 2026

Le service `OrionWakeWordService` et sa déclaration Android de type microphone sont ajoutés. Il exige que RECORD_AUDIO soit déjà accordée, démarre son cycle foreground visible, puis s'arrête immédiatement car aucun adaptateur KWS validé n'est embarqué. Il n'ouvre pas AudioRecord, ne conserve aucun audio et n'affiche pas un faux état actif.

**Statut :** cycle de vie et garde-fous du service présents; moteur/adaptateur, déclenchement depuis l'interface, capture audio et détection restent non implémentés. Ne pas considérer le Wake Word comme opérationnel.


## Rectification de statut du service — 16 décembre 2026

Le service `OrionWakeWordService` est désormais présent dans le code source. Il ne réalise aucune capture et ne détecte aucun mot-clé : en l'absence d'un moteur/adaptateur acoustique validé, il se termine volontairement après son contrôle de permission et son cycle foreground. Le service est donc une infrastructure défensive, pas une fonctionnalité Wake Word utilisable.


## État source après intégration du backend — 16 décembre 2026

Le service Android OrionWakeWordService est présent comme infrastructure de cycle de vie, mais le Wake Word reste non implémenté : aucun modèle adapté au mot ORION, adaptateur KWS, capture acoustique, détection ni déclenchement CORE ne sont disponibles. Le service s'arrête sans ouvrir le microphone. Cette limitation est volontaire et protège la confidentialité; la voix à la demande reste la voie utilisable.

Aucun modèle ne sera choisi uniquement parce qu'il est en français ou compatible avec sherpa-onnx. Il doit être autorisé, licencié, évalué pour le mot-clé et mesuré sur l'appareil cible. Aucun audio n'a été collecté.
