# ORION V1–V10 — matrice de validation et critères de sortie

Cette matrice distingue systématiquement quatre états :
- **Présent** : une implémentation a été localisée dans la branche cible.
- **Testé** : les tests correspondants ont réellement été exécutés sur un commit identifié.
- **Intégré** : le chemin d'exécution du CORE et les adaptateurs de plateforme sont raccordés.
- **Validé** : les tests requis et les essais de plateforme correspondants ont réussi.

Un état « Présent » ou un test écrit ne vaut jamais validation. Les preuves d'un commit ne sont pas transférées automatiquement à ses descendants après modification des fichiers concernés.
Les anciens journaux et leurs limites d'environnement sont classés dans `LEGACY_EVIDENCE_INDEX.md`; ils restent des archives et ne remplacent pas les preuves du candidat courant.

## État global du registre des capacités

Le registre maître contient 111 capacités : **66 `SOURCE_REPÉRÉE`**, **36 `RACCORDEMENT_À_VÉRIFIER`**, **2 `NON_IDENTIFIÉ`** et **7 `EXTERNE/CONDITIONNEL`**. Ces états indiquent le niveau d'identification documentaire, pas le fonctionnement : une source repérée n'est ni une intégration ni une validation. Les 36 raccordements à vérifier et les 2 capacités non identifiées restent des écarts explicites de l'audit V10 global.

## État des versions

| Version | Domaine | État de l'audit du code | Blocage / porte de sortie |
|---|---|---|---|
| V1 | Fondation, CORE, permissions, audit | Registre CORE partagé repéré; permissions revérifiées à l'exécution, confirmation destructive à usage unique, audit fail-closed. Tests unitaires du registre présents. | Vérifier les raccordements Android/Termux et exécuter les tests JVM pertinents après toute modification du CORE. |
| V2 | Intelligence et raisonnement | Version produit déclarée stable par l'utilisateur; routeur local avec repli et broker adaptatif présents. | Ne pas rouvrir la stabilité produit sans régression concrète. Les tests de routeur/broker ne sont requis que si ces composants changent. |
| V3 | Mémoire et connaissances | Protection de lecture personnelle renforcée dans Android, CORE universel et Termux; contrôle d'opt-in Android ajouté; documents, notes et calculs Termux sauvegardés uniquement avec consentement et chiffrement; import ZIP durci. | Exécuter les nouveaux tests Kotlin et Python. Backend durable chiffré du coffre privé toujours non raccordé : la restauration reste refusée. Vérifier ensuite Android/Termux E2E. |
| V4 | Recherche et information | Normalisation des accents, déduplication/canonicalisation d'URL et filtrage des résultats non pertinents présents; tests ciblés TypeScript présents. | Vérifier les fournisseurs réels, erreurs réseau, provenance et comportement hors ligne. |
| V5 | Sciences, calcul et données | Moteur TypeScript borné avec détection des débordements; moteur Kotlin de statistiques en BigDecimal/DECIMAL128 avec médiane et quartiles; tests ciblés présents. | Maintenir des contrats numériques distincts et documentés; exécuter les suites TypeScript et Kotlin après changement. |
| V6 | Programmation et ingénierie | Passerelle GitHub CORE avec listes de chemins, branches bornées, approbation humaine et audit; tests présents. Domaine d'ingénierie TypeScript limité à des propositions. | Le gateway Android n'est pas raccordé au CORE Kotlin comme outil agent. Ne pas contourner l'écran d'approbation humaine. Exécuter les tests du gateway et du domaine avant toute intégration. |
| V7 | Documents et productivité | Extraction OOXML bornée; parcours de texte DOCX profondément imbriqué rendu itératif; tests DOCX/PPTX/XLSX et cas adverses présents. | Exécuter les tests JVM, dont le cas profondément imbriqué, et vérifier les formats réels/corrompus sur Android. |
| V8 | Création, voix et multimodalité | Activation microphone Termux strictement booléenne et opt-in; adaptateurs voix présents. Pipeline vidéo complet non identifié dans la feuille de route. | Exécuter les tests Python et Android de permission/activation/arrêt. Ne pas revendiquer un studio vidéo complet sans pipeline validé. |
| V9 | Android, communications et autonomie | Automatisations Termux limitées à des compétences de statut en lecture seule; validation stricte des horodatages; invitations fédérées durcies. | Exécuter les suites automation/federation et les tests Android de rappels/scheduler. Connecteurs sociaux restent conditionnels aux API et autorisations officielles. |
| V10 | Écosystème hybride et multiplateforme | Composants de fédération/synchronisation, transport HTTPS local, épinglage TLS, outbox et révocation contrôlée présents dans plusieurs runtimes. Le bridge local Android–Termux utilise séparément une identité HMAC sur HTTP loopback. ORION SERVER V2 possède sa propre preuve Termux. | Aucun parcours E2E Android↔Termux↔serveur n'est démontré. La branche `orion-server-foundation` reste une tranche serveur distincte : CORE serveur limité au calcul déterministe, au statut de la bibliothèque de connaissances et à Qwen local facultatif; aucun contrat API versionné ni raccordement APK/Web, mémoire chiffrée, documents, recherche, Kiwix, agents ou synchronisation. Appairage/provisionnement et activation restent manuels; portabilité PC à valider. Aucun envoi réel de révocation avant preuve de confiance, endpoint et provisioning. |

## Preuves déjà acquises — périmètre strict

- **V2 produit :** stabilité confirmée par l'utilisateur. Cette confirmation est conservée; elle n'est pas remplacée par le statut distinct du serveur.
- **V3 TypeScript :** sur le commit `ce6a24df589b81643f1d68a1b8c70e1472b18f84`, `npm run lint` et Vitest ont réussi : 43/43 fichiers, 270/270 tests. Ce résultat précède les derniers correctifs Kotlin/Python et ne les couvre pas.
- **V3 Python mémoire :** 47/47 tests ont réussi sur le snapshot `88acf75b346dad5693f32837c7529c9b11a2b362`. Les changements récents du service mémoire ajoutent de nouveaux tests non exécutés.
- **ORION SERVER V2 :** preuve distincte documentée dans `ORION_SERVER/VALIDATION.md` : commit `681a4fa0940658a1e5a3a2eb8899c28c1cc45b27`, 30 tests réussis et smoke HTTP/authentification/calcul/persistance exécuté sur Termux.
- **ORION SERVER V1 :** preuve historique seulement, documentée dans `ORION_SERVER/VALIDATION.md`; elle ne valide pas V2.

## Bloqueurs transversaux de reproductibilité et sécurité

- **Dépendances Web/TypeScript :** aucun `package-lock.json` n'est versionné dans le candidat. Une installation isolée antérieure a signalé 10 vulnérabilités (6 modérées, 1 élevée, 3 critiques); les avis précis n'ont pas encore été triés. Ne pas considérer une installation ou un `npm test` comme une validation de sécurité des dépendances. Avant gel, récupérer le rapport `npm audit --json`, corriger les dépendances réellement vulnérables, puis versionner un lockfile reproductible et vérifier `npm ci`.
- **Dépendances Python :** aucun manifeste complet ni lockfile Python du runtime n'est versionné; seuls `requirements-sync.txt` et `requirements-kiwix.txt` définissent des plages de versions optionnelles. Avant gel, inventorier les imports externes, déclarer les dépendances obligatoires/facultatives et vérifier la compatibilité avec Python 3.14.10 sans installation implicite au démarrage.
- **Builds JVM/Android :** le dépôt ne contient ni `gradlew` ni `gradle/wrapper/gradle-wrapper.properties`. Les tests Kotlin ne sont donc pas reproductibles avec un wrapper embarqué et dépendent actuellement d'une installation Gradle externe non consignée. Avant le gel, ajouter le wrapper Gradle officiel avec version/distribution épinglée, puis exécuter les tests JVM sans lancer de tâche APK.
- **Tests non exécutés après correctifs :** les nouveaux tests Kotlin Android, les tests Termux de consentement mémoire, voix et fédération, ainsi que les tests DOCX profondément imbriqués restent en attente d'exécution sur le candidat exact.
- **Coffre privé V3 :** l'absence de backend durable chiffré raccordé est un blocage fonctionnel déclaré; ne pas le masquer par des tests de staging d'archive.
- **Séparation ORION SERVER / V10 produit :** la preuve serveur V2 (30 tests et smoke Termux) porte uniquement sur sa tranche exécutable. La documentation de `orion-server-foundation` confirme que le CORE serveur n'expose pas encore la mémoire chiffrée, l'historique durable, les documents, la recherche, Kiwix, les agents, la synchronisation ni les clients APK/Web. Ne pas présenter cette branche comme le serveur complet d'ORION V10.
- **Transport Android–Termux :** le bridge de cycle de vie local utilise HTTP sur loopback avec preuve d'identité HMAC; la classe de confiance TLS épinglée est un composant distinct. L'existence de ces deux éléments ne prouve pas un transport de synchronisation fédérée opérationnel de bout en bout.

## Séquence obligatoire avant chaque validation future

1. Auditer le diff complet depuis le dernier commit validé; vérifier que les fichiers et tests concernés sont bien dans le commit candidat.
2. Exécuter les tests ciblés des composants modifiés, puis les suites complètes de chaque runtime affecté.
3. Exécuter les contrôles statiques pertinents : compilation bytecode Python, lint TypeScript, tests JVM Kotlin, vérification de syntaxe des scripts et contrôle de diff.
4. Vérifier les contrats inter-runtimes, les permissions, le consentement, les erreurs, les limites de taille, les reprises et les chemins de repli.
5. Synchroniser vers Termux uniquement le commit exact candidat, dans un espace isolé; ne jamais développer directement dans le workspace de validation.
6. Ne demander un essai appareil qu'après réussite des contrôles dépôt; collecter les codes de sortie, versions et SHA du commit testé.
7. Geler une version uniquement après réussite de toutes ses portes de sortie. Une version incomplète reste explicitement en préparation.

## Interdictions de validation

- Ne jamais déclencher GitHub Actions pour ORION.
- Ne pas compiler l'APK avant la fin du développement, de l'intégration, des tests, de la stabilisation et du gel.
- Ne pas lancer de révocation réelle, de synchronisation destructive ou d'action externe sans confiance provisionnée et approbation requise.
- Ne pas répéter des tests déjà réussis si leurs fichiers et dépendances n'ont pas changé; conserver leur preuve et exécuter seulement les suites affectées.
- Ne jamais déclarer un test réussi sur la base de son existence dans le dépôt.
