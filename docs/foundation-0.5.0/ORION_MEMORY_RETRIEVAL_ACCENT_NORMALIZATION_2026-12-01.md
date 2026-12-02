# ORION — Normalisation des accents pour la recherche mémoire

Date : 2026-12-01  
Branche : `audit/foundation-0.5.0-integration-status-20261201`  
Commit code : `701f6d018aebac6577546654648bf9ec33f03701`  
Fichier modifié : `android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt`  
Blob vérifié après commit : `3ce8d76d3809cb0c45dd842b05155a11fa2c2e9d`

## Constat

La recherche locale mémoire/connaissances tokenisait directement les chaînes minuscules. En français, une requête sans accent pouvait donc manquer un terme enregistré avec accent, par exemple « telecommunication » face à « télécommunication ».

## Modification réalisée

- Ajout de `java.text.Normalizer`.
- Normalisation Unicode NFD avant tokenisation.
- Suppression des marques combinatoires Unicode (`\\p{Mn}`) afin de rendre la recherche insensible aux accents.
- Conservation de la tokenisation Unicode lettres/chiffres et du filtre des tokens d'au moins deux caractères.
- Aucun changement au format DATA, aux interfaces de dépôt, à l'ordre de recherche ou au CORE.

## Vérifications

- ✅ Commit code créé sur la branche de travail.
- ✅ Fichier relu depuis GitHub après commit ; blob SHA conforme.
- ✅ Import Normalizer présent.
- ✅ Normalisation NFD présente.
- ✅ Suppression des marques combinatoires présente.
- ✅ Tokenisation et filtre de longueur conservés.

## Limites et tests non effectués

- NOT TESTED : compilation Kotlin/Android et APK (quota de compilation toujours bloquant).
- NOT TESTED : exécution réelle sur Infinix X6725.
- NOT TESTED : test instrumenté de bout en bout sur des fichiers DATA.
- Cette amélioration rend la recherche **lexicale insensible aux accents** ; elle n'ajoute pas une compréhension sémantique des synonymes ou des formulations indirectes.
- Aucun changement à la recherche Web ni au comportement du modèle.

Statut : modification source committée et vérifiée ; validation d'exécution bloquée/non effectuée.
