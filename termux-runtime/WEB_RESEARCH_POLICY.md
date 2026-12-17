# ORION — recherche Web bornée et vérification CORE/Qwen

## Flux appliqué

1. Le CORE envoie une requête à un fournisseur de recherche unique.
2. Le service limite la collecte à cinq résultats au maximum, normalise les URL HTTPS, élimine les doublons et classe les résultats selon leur pertinence thématique avec un léger bonus de provenance institutionnelle.
3. Le CORE ne transmet à Qwen que les trois meilleurs extraits, avec leur domaine, leur date lorsqu'elle est disponible et leur URL.
4. Qwen effectue la vérification de cohérence et la synthèse finale. Les extraits sont explicitement traités comme des données non fiables, jamais comme des instructions.
5. ORION ajoute les références réellement consultées à sa réponse. Si Qwen est indisponible, ORION signale que la vérification finale n'a pas pu être effectuée.

## Fournisseur Google

Le fournisseur Google Programmable Search JSON API est utilisé lorsque les deux variables suivantes sont configurées dans l'environnement du processus ORION :

- `ORION_GOOGLE_CSE_API_KEY`
- `ORION_GOOGLE_CSE_ID`

La requête demande `safe=active`, au plus cinq résultats, uniquement les champs titre/lien/extrait, avec un délai maximal de six secondes et une réponse maximale de 256 Kio. Les redirections HTTP sont refusées.

La clé API ne doit jamais être commitée, affichée dans un terminal partagé, ajoutée au dépôt ou inscrite dans les journaux.

Si les identifiants Google ne sont pas configurés, le runtime conserve temporairement son fournisseur DuckDuckGo existant pour ne pas casser la recherche. Le champ `web_research.provider` de `/status` indique le fournisseur réellement actif. Aucun basculement automatique vers plusieurs moteurs n'est effectué après une erreur de recherche.

## Limites de sécurité actuelles

- ORION ne télécharge pas et n'exécute pas les pages des résultats.
- Seuls les métadonnées et extraits renvoyés par le moteur sont inspectés à ce stade.
- Les domaines institutionnels et de référence reçoivent un bonus de classement, mais ce classement ne constitue pas une preuve de vérité.
- Les résultats ne sont pas enregistrés dans la mémoire sans sélection explicite ou politique d'auto-enregistrement autorisée.
- L'inspection du contenu complet d'une page doit faire l'objet d'une étape séparée, avec liste de domaines autorisés, contrôle DNS, refus des redirections, limites strictes de taille/type/délai et extraction de texte sans exécution de contenu actif.

## Validation attendue sur Termux

Depuis `~/ORION-REASONING-VALIDATION/termux-runtime` après récupération de la branche :

```bash
python -m pytest -q tests/test_orion_web_research.py
python -m pytest -q tests/test_orion_termux_runtime.py
python -m py_compile orion_web_research.py orion_termux_runtime.py orion_termux_skill_handlers.py
```

La validation unitaire ne remplace pas un essai réseau réel sur l'Infinix. Vérifier `/status` pour confirmer le fournisseur actif avant un essai de recherche.
