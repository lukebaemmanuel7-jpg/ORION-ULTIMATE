# ORION — dossier de préparation aux tests externes / AI Studio

## Objet

Ce dossier définit les critères à satisfaire avant de remettre cette branche à une campagne de tests externe. Il ne constitue pas un rapport de réussite : aucune ligne ne doit être cochée sans preuve d'exécution, résultat conservé et environnement identifié.

**Périmètre testé :** client React/Vite, CORE web, adaptateurs injectés, passerelle Qwen/Termux lorsqu'elle est disponible, ressources locales et services externes configurés.

**Hors périmètre automatique :** la simple présence d'un domaine, d'une route, d'un bouton ou d'un contrat n'est pas une preuve d'exécution.

## 1. Préconditions bloquantes

| Contrôle | Preuve attendue | État initial |
|---|---|---|
| Installation reproductible | installation npm terminée sans erreur, versions Node/npm consignées | À exécuter |
| TypeScript | \`npm run lint\` terminé avec code 0 | À exécuter |
| Tests unitaires/intégration | \`npm test\` terminé avec code 0 et rapport archivé | À exécuter |
| Build production | \`npm run build\` terminé avec code 0 ; bundle et taille consignés | À exécuter |
| Ressources de vision | modèle et WASM présents, empreintes/tailles relevées, chargement confirmé | À installer/vérifier |
| Ressources OCR | worker, core et langues Tesseract présents et testés | À installer/vérifier |
| Runtime cible | navigateur/appareil, version OS, mémoire disponible et résolution consignés | À relever |
| Services externes | URL, version, disponibilité, droits et limites documentés sans exposer les secrets | Selon besoin |

Ne pas lancer la campagne AI Studio tant que les quatre premiers contrôles ne sont pas verts. Les validations matérielles restent en plus nécessaires pour les fonctions qui dépendent d'Android ou de ressources locales.

## 2. Matrice fonctionnelle

### CORE et architecture
- Vérifier que les 32 domaines ont un gestionnaire et que les emplacements d'exécution correspondent aux contrats.
- Vérifier séparément les domaines disposant de leurs adaptateurs obligatoires ; aucun domaine ne doit être déclaré opérationnel par défaut.
- Vérifier les 10 domaines spécialisés : activation seulement à la demande, refus des capacités non autorisées et retour à l'état inactif après la tâche.
- Vérifier les 12 groupes transversaux, les six espaces mémoire et les contrats de connexion sans confondre visibilité et exécution.
- Vérifier que les requêtes sont séquencées par CORE, qu'une opération inconnue est refusée et que les résultats sont validés avant restitution.
- Vérifier qu'une réponse Qwen ne peut ni se substituer à l'identité ORION ni contourner les contrôles CORE.

### Interfaces
- Ouvrir chacune des 15 routes déclarées depuis la navigation.
- Contrôler affichage mobile, navigation retour, état vide, erreurs, chargement, clavier et débordements.
- Pour chaque action visible, vérifier qu'elle appelle le handler attendu et affiche un succès seulement après retour effectif.
- Vérifier que les permissions caméra/microphone ne sont pas demandées au chargement et que les sessions s'arrêtent à la demande.

### Qwen / Termux
- Vérifier séparément la passerelle, le serveur de modèle et une vraie génération.
- Tester serveur arrêté, délai dépassé, réponse invalide, modèle indisponible et récupération après redémarrage.
- Une réponse \`/health\` seule ne constitue pas un succès d'inférence.
- Vérifier les origines CORS et les adresses autorisées. Ne jamais inscrire un jeton ou une clé dans le rapport.

### Documents, OCR et vision
- Tester TXT, MD, CSV, JSON, XML, DOCX, XLSX, PPTX, PDF texte, PDF scanné et image.
- Tester fichiers vides, extension incohérente, UTF-8 invalide, archives trop volumineuses, PDF dépassant la limite et OCR sans texte.
- Mesurer temps total, temps par page, mémoire maximale, langue reconnue et taux d'erreur sur un corpus non sensible.
- Vision : images valides, image trop grande, format non pris en charge, modèle absent, WASM absent et résultat sans détection.
- Vérifier que le test de vision utilise l'image fournie et n'ouvre pas la caméra.

### Médias
- Vérifier génération et lecture du WAV, durée, fréquence et fichier téléchargé.
- Vérifier génération et lecture du WebM, durée, dimensions, fréquence d'images et compatibilité navigateur.
- Tester MediaRecorder indisponible, format non pris en charge et permission refusée.
- Ne pas qualifier ces fonctions de studio audiovisuel complet : le périmètre actuel est synthétique et borné.

### Mémoire et sauvegardes
- Vérifier séparation KNOWLEDGE / mémoire personnelle / mémoire de mission / coffre PRIVATE.
- Vérifier consentement explicite pour toute écriture durable et absence d'enregistrement implicite.
- Exécuter l'auto-test de sauvegarde sur données fictives : aller-retour, mauvaise phrase secrète, archive altérée et trois politiques de conflit.
- Faire ensuite un essai de restauration dans un profil de test vide, jamais directement sur les données personnelles principales.
- Vérifier l'absence de secret dans logs, exports non chiffrés et messages d'erreur.

### Services externes
- Home Assistant : instance de test, jeton à privilèges minimaux, états en lecture seule, CORS, panne, expiration et révocation. Vérifier qu'aucune requête d'écriture n'est envoyée.
- Mobilité : voiture, marche et vélo ; vérifier erreurs de géocodage, absence d'itinéraire et attribution des fournisseurs.
- Transports collectifs : non testable tant qu'un flux GTFS/NeTEx actuel, sa licence et sa couverture ne sont pas validés.
- Kiwix : vérifier disponibilité catalogue, budget, consentement de téléchargement, reprise, hash, corruption et espace disque sur le runtime qui possède réellement la bibliothèque.

## 3. Données de test et sécurité

- Employer des documents, images et données domotiques synthétiques ou dont l'utilisation est autorisée.
- Ne pas fournir de données personnelles, jetons, mots de passe, clés privées ou archives personnelles à un service de test tiers.
- Utiliser des identifiants temporaires à privilèges minimaux et les révoquer après la campagne.
- Ne pas tester une restauration destructive sur le profil réel.
- Ne pas activer microphone, caméra, géolocalisation ou domotique sans action explicite et visible.
- Enregistrer pour chaque test : identifiant, version/commit, environnement, préconditions, résultat attendu, résultat observé, durée, preuve et anomalie.

## 4. Règle de décision

La branche est **prête à être remise aux tests externes** uniquement lorsque :
1. lint, tests automatisés et build production réussissent sur le commit candidat ;
2. les ressources locales nécessaires sont installées et vérifiées ;
3. aucune régression bloquante n'est ouverte sur CORE, interfaces, mémoire, permissions ou sécurité ;
4. les limites et dépendances non disponibles sont explicitement listées ;
5. un paquet de test reproductible est identifié par son commit exact.

La branche est **validée pour usage réel** seulement après les tests matériels et services externes correspondants. La validation AI Studio ne remplace pas les tests Android/Termux.

## 5. Rapport de campagne

À compléter par l'exécutant, sans estimation inventée :

- Commit testé :
- Date / environnement :
- Node / npm / navigateur / Android :
- \`npm run lint\` :
- \`npm test\` :
- \`npm run build\` :
- Tests CORE / domaines :
- Tests des 15 routes :
- Qwen / Termux :
- Documents / OCR / vision :
- Médias :
- Mémoire / sauvegarde :
- Home Assistant :
- Mobilité / transports collectifs :
- Kiwix :
- Anomalies bloquantes :
- Décision : NON PRÊT / PRÊT POUR TESTS EXTERNES / VALIDÉ SUR ENVIRONNEMENT CIBLE

## 6. État au moment de la rédaction

Ce dossier et le README ont été alignés sur les raccordements présents dans la branche. Aucun lint, test, build, workflow GitHub Actions, test Android ou test réel de service externe n'est déclaré comme exécuté dans cette session. Le statut reste donc **NON PRÊT — validation technique requise**.
