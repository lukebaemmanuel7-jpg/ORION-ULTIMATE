# Patch d'intégration native — ORION 1.13.2

Cette note conserve le delta natif de la source de livraison 1.13.2. Les fichiers Android de cette génération restent dans l'archive locale de référence ; la branche GitHub est encore un staging et n'est pas le build Android historique complet.

## 1. OrionBridge.kt

Ajouter dans la classe OrionBridge :

```kotlin
@JavascriptInterface
fun getResponsePreferences(): String = JSONObject().apply {
    put("depth", settings.responseDepth)
    put("appellations", JSONObject(settings.allAppellations()))
}.toString()

@JavascriptInterface
fun saveResponsePreferences(json: String): Boolean = runCatching {
    require(json.length <= 4000) { "Paramètres trop volumineux." }
    val input = JSONObject(json)
    val depth = input.optString("depth", settings.responseDepth)
    require(depth in setOf("concis", "developpe", "approfondi")) { "Niveau de réponse invalide." }
    val values = input.optJSONObject("appellations") ?: JSONObject()
    val allowed = settings.allAppellations().keys
    val updates = allowed.filter { values.has(it) }.associateWith { values.optString(it).trim() }
    updates.forEach { (key, value) ->
        require(value.isNotBlank() && value.length <= 30 &&
            value.all { it.isLetter() || it == '\'' || it == '’' || it == '-' || it == ' ' }) {
            "Appellation invalide pour $key."
        }
    }
    settings.responseDepth = depth
    updates.forEach { (key, value) -> check(settings.setAppellation(key, value)) }
    true
}.getOrDefault(false)
```

La validation de toutes les valeurs précède les écritures afin d'éviter un état partiellement modifié.

## 2. index.html — Paramètres

La vue Paramètres expose :
- sélecteur de profondeur : `concis`, `developpe`, `approfondi` ;
- sélecteur de domaine : technologie, sciences, éducation, langues, histoire, géographie, stratégie, projet ORION, création, économie, santé ;
- champ d'appellation limité à 30 caractères ;
- sauvegarde via `OrionNative.saveResponsePreferences(JSON.stringify(payload))` ;
- confirmation visuelle du résultat d'enregistrement.

Les sélecteurs utilisent les styles locaux et ne chargent aucune ressource distante.

## 3. Version

- Gradle : `versionCode = 40`, `versionName = "1.13.2"`.
- Panneau À propos : `1.13.2`.

## 4. Vérification

La source locale 1.13.2 contient les modifications intégrées. Contrôles effectués : 10 assertions Kotlin isolées, syntaxe JS, 5 scénarios UI Studio et XML du manifeste. La compilation Android/NDK et l'essai physique restent à faire.

Ne pas copier isolément ces extraits dans la branche historique : porter les dépendances OrionSettings/ResponseProfile et vérifier l'ensemble du module.
