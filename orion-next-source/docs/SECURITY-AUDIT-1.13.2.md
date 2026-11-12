# Audit de sécurité et de consentement — ORION 1.13.2

Date : 10 novembre 2026. Périmètre : revue statique de la source locale 1.13.2 (WebView, pont JavaScript, réseau, import de connaissances, stockage, travailleurs, manifeste et Gradle).

## Résumé

Protections observées dans la source auditée : WebViewAssetLoader, hôte d'assets vérifié, navigation WebView bloquée, accès fichiers/contenu désactivé, contenu mixte refusé, Safe Browsing activé, géolocalisation WebView désactivée, allowBackup=false, HTTPS obligatoire, redirections non suivies, tailles/délais réseau bornés, secrets API masqués dans les réponses au JavaScript, chiffrement Android Keystore et import GGUF privé avec contrôle de taille/signature.

## Défaut de consentement corrigé dans la copie locale auditée

Les préférences `proactive` et `learning` utilisaient auparavant `getBoolean(..., true)`. Sur une installation neuve, les tâches proactives et l'apprentissage automatique démarraient donc sans choix explicite. La copie locale de travail a été corrigée :

```kotlin
var proactive: Boolean
    get() = prefs.getBoolean("proactive", false)
    set(v) { prefs.edit().putBoolean("proactive", v).apply() }

var learning: Boolean
    get() = prefs.getBoolean("learning", false)
    set(v) { prefs.edit().putBoolean("learning", v).apply() }
```

Les choix déjà enregistrés sont conservés ; seules les installations sans valeur définie passent à false. **Important :** ce correctif est présent dans la copie locale de l'archive auditée. Il n'est pas encore intégré au code Android versionné de cette branche, car la source 1.13.2 complète n'y est pas encore portée. Le patch est documenté séparément ci-dessous.

## Risques résiduels prioritaires

1. SSRF/DNS rebinding : la résolution DNS de contrôle et l'ouverture de connexion sont séparées ; une variation DNS entre les deux peut contourner le contrôle. Exiger un DNS pinning vérifiable et bloquer explicitement toutes les plages IPv4/IPv6 non publiques.
2. Pont JavaScript : réduire la surface des méthodes exposées et tester appels malformés, volumineux et appels après destruction d'activité.
3. CSP : `script-src 'unsafe-inline'` et `style-src 'unsafe-inline'` sont encore permissifs ; migrer les scripts inline vers nonce/hash.
4. Keystore : tester migration, clé indisponible, restauration et corruption sans effacer silencieusement les données.
5. Données : tests de consentement distinct, export, suppression complète et rétention.
6. Dépendances : verrouillage et vérification des checksums, analyse de vulnérabilités.
7. Gradle : `lint.abortOnError=false` et `checkReleaseBuilds=false` doivent être retirés après traitement des alertes.
8. Voix et services système : tester permissions, accessibilité et accès aux notifications sur appareil ; activation uniquement par l'utilisateur.

## Contrôles statiques de la copie locale

- 18 assertions de sécurité/consentement dans `scripts/audit-security-basics.sh`.
- Tests Kotlin isolés de ResponseProfile.
- Syntaxe des trois principaux scripts JavaScript.
- Cinq scénarios DOM simulés du Studio.

Ces contrôles ne constituent ni un build Android/NDK, ni un test sur téléphone, ni un audit indépendant.
