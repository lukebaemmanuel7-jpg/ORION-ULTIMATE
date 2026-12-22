# ORION — Extension des commandes explicites de mémorisation

Date : 2026-12-01  
Branche : `audit/foundation-0.5.0-integration-status-20261201`  
Commit du code : `8ab1f8e563c54b6a0247128202244ba652412ea9`

## Objectif

Améliorer la capture de mémoire explicite selon un comportement conversationnel naturel : accepter plusieurs formulations françaises sans enregistrer automatiquement toute phrase qui mentionne la mémoire.

## Changement effectué

Fichier modifié :
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`

Les formulations reconnues incluent désormais :
- « mémorise que… » / « mémorise : … »
- « souviens-toi que… » / « souviens-toi de… »
- « rappelle-toi que… »
- « retiens que… »
- « garde en mémoire que… » (avec ou sans accent sur « mémoire »)
- « mets en mémoire que… » (avec ou sans accent)
- « enregistre que… »
- « note que… »

La sauvegarde reste déclenchée uniquement par ces préfixes explicites. Le contenu est enregistré dans le dépôt mémoire DATA existant, avec la source `conversation:user-explicit`. Aucun second système de mémoire n'a été ajouté.

## Vérifications

- ✅ Source récupérée depuis la branche de travail avant modification.
- ✅ Remplacement effectué uniquement si le bloc attendu était présent.
- ✅ Commit GitHub créé : `8ab1f8e563c54b6a0247128202244ba652412ea9`.
- ✅ Fichier relu après commit ; blob vérifié : `8ef61049436b3f61646947092da60657afa88b4c`.
- ✅ Vérification statique : les nouvelles variantes aboutissent au même appel `orionDataStore.remember(...)`.
- ✅ Vérification statique : les conversations qui ne commencent pas par une commande explicite continuent vers le pipeline CORE.
- ❌ Tests automatisés d'exécution non lancés : aucun environnement de build/test du dépôt n'a été ouvert dans cette étape.
- ❌ Compilation APK et validation sur Infinix : non réalisées, quota de compilation précédemment signalé comme épuisé.

## Limites

- La détection est fondée sur des préfixes textuels, pas sur une classification sémantique par modèle.
- Les formulations non listées, les commandes précédées d'une introduction (« ORION, peux-tu… ») et les paraphrases restent non reconnues.
- Les accents et la casse sont tolérés uniquement dans les variantes explicitement listées.
- La suppression ou la modification ciblée d'une mémoire existante n'est pas ajoutée ici.

## Résultat

La capture de mémoire explicite couvre davantage de formulations françaises tout en conservant le stockage DATA commun existant. L'intégration est committée et vérifiée au niveau source ; elle n'est pas encore validée par compilation ni sur appareil.
