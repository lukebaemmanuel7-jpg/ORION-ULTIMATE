# ORION — durcissement du socle fondateur

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Modifications réalisées

### Référentiel des 64 exigences
- Les 50 exigences de Phase 1 reprennent désormais les libellés exacts du document approuvé `docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md`.
- Les 14 sous-capacités de Phase 2 conservent leurs libellés exacts.
- Les 64 identifiants sont regroupés sous le préfixe stable `intelligence.2_1.`, avec la Phase 2 sous `intelligence.2_1.phase2.NN`.
- La répartition par module est alignée sur les familles fonctionnelles du document.
- Toutes les capacités restent `AUDIT_REQUIRED`. Aucune capacité n'est déclarée testée ou validée sans preuve d'exécution.

### Sauvegarde et restauration DATA
- L'export refuse désormais une destination située dans le dossier DATA. Cela évite qu'une sauvegarde soit réimportée dans son propre périmètre ou qu'un fichier DATA existant soit remplacé par l'archive.
- L'export refuse une destination qui est un lien symbolique.
- Chaque fichier est contrôlé pendant sa lecture : une taille qui dépasse le quota ou diffère de la taille attendue interrompt l'export.
- La publication d'un fichier de restauration utilise successivement le déplacement atomique, le déplacement standard, puis une copie de secours vérifiée et synchronisée.
- La copie de secours ne supprime la source qu'après vérification de la taille et synchronisation du fichier de destination. En cas d'échec, la destination partielle est supprimée afin de préserver les possibilités de rollback.

## Tests ajoutés ou renforcés
- Vérification des libellés de plusieurs exigences Phase 1 contre le référentiel approuvé.
- Vérification du préfixe unique des identifiants des 64 exigences.
- Vérification qu'un export vers un sous-dossier DATA est refusé sans modifier les fichiers source.
- Vérification qu'un lien symbolique dans le DATA source fait échouer l'export sans lire ni modifier la cible extérieure.

## État de validation
- Modifications enregistrées sur la branche dédiée : PASS (commits vérifiés après écriture).
- Tests JUnit ajoutés : PASS (présents dans le dépôt).
- Exécution JUnit : NOT RUN.
- Compilation Gradle / APK : NOT RUN (Gradle et Android SDK indisponibles dans l'environnement).
- Validation sur Infinix X6725 : NOT TESTED.
- CI du nouveau HEAD : à vérifier après ce lot ; aucun résultat vert n'est revendiqué.
- Fusion dans `main` : NOT MERGED.

## Limites qui restent ouvertes
- Ce lot ne termine pas l'audit comportemental des 50 + 14 capacités : leur présence dans le catalogue n'est pas une preuve d'implémentation.
- La détection des contradictions reste lexicale et conservatrice ; elle ne résout pas la vérité entre deux sources.
- L'extraction automatique d'affirmations vérifiables depuis les pages Web n'est pas encore implémentée.
- Les tests de panne en plein commit/restauration, les tests d'interruption et la validation Android/SAF restent nécessaires.
