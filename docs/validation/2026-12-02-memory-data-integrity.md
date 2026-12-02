# ORION — intégrité et récupération de la mémoire DATA

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Risque corrigé
Les anciens décodeurs de mémoire utilisaient `mapNotNull` / `getOrNull` pour ignorer les lignes invalides. Un journal partiellement corrompu pouvait donc être chargé sans signalement, puis réécrit sans les faits écartés : perte silencieuse de données.

## Modifications réalisées
- Ajout de `OrionMemoryJournalCodec`, codec commun aux journaux structurés et à la mémoire chiffrée Android.
- Décodage strict : une ligne non vide invalide fait échouer le chargement complet au lieu d'être ignorée.
- Vérification du nombre exact de champs, des encodages Base64, de l'UTF-8 strict, des identifiants uniques et de la limite de 100 000 faits.
- Limite de taille de journal fixée à 32 Mio avant décodage.
- Refus des horodatages négatifs au niveau du modèle `OrionMemoryFact`.
- Les adaptateurs décodent l'ensemble du journal avant de remplacer l'état mémoire.
- Le format des neuf champs et leur encodage restent compatibles avec les journaux précédents valides.

## Tests ajoutés
- Aller-retour de sérialisation avec accents et caractères Unicode.
- Rejet d'une ligne corrompue.
- Rejet d'identifiants vides ou dupliqués.
- Rejet d'horodatages négatifs.
- Rejet des journaux dépassant la limite à la lecture comme à l'écriture.
- Vérification qu'un dépôt ne restaure pas une partie seulement d'un journal corrompu.

Les tests sont présents dans le source Android, mais n'ont pas été exécutés dans cet environnement. Aucune compilation APK ni validation sur téléphone n'est revendiquée.

## Limites restantes
- Pas de test sur Android Keystore réel, notamment après redémarrage, changement de verrouillage ou restauration d'appareil.
- Pas encore de réparation assistée d'un journal endommagé : le comportement est volontairement fail-closed afin de préserver les données au lieu de supprimer les lignes douteuses.
- Le chiffrement de toutes les catégories DATA doit encore être audité séparément ; ce lot ne prouve pas que chaque fichier de l'application est chiffré.
- La synchronisation transactionnelle et la migration portable restent à valider de bout en bout.
