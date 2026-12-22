# ORION — durcissement de la provenance des preuves

Date : 2026-12-02  
Branche : `integration/orion-foundation-capabilities-20261202`

## Modifications
- Validation des horodatages de source : aucune date négative et aucune publication postérieure à la récupération.
- Refus des URL de source qui embarquent des identifiants utilisateur/mot de passe.
- Normalisation des identifiants de groupes éditoriaux avec `Locale.ROOT`, casse et espaces neutralisés avant déduplication.
- Conservation de la règle de prudence : ce vérificateur comptabilise des affirmations déjà extraites et traçables ; il ne visite pas les pages, ne prouve pas que l'extrait est fidèle et ne constitue pas un oracle de vérité.

## Tests ajoutés
- Deux URL d'un même groupe éditorial ne gonflent plus le nombre de soutiens indépendants si le groupe varie seulement par la casse ou les espaces.
- Rejet d'une date de publication postérieure à la date de récupération.
- Rejet des URL contenant des identifiants intégrés.
- Les tests JUnit ont été ajoutés mais ne sont pas exécutés dans cet environnement ; aucune compilation APK n'est revendiquée.

## Limites
L'extraction automatique d'affirmations depuis les réponses et les pages Web, la vérification sémantique de la fidélité des extraits, l'identification fiable des groupes de propriété éditoriale et les tests end-to-end restent à construire.
