# CORE — coordination des opérations lourdes

Le CORE Android possède maintenant un coordinateur partagé pour les générations du modèle.

- Une seule opération lourde peut être active.
- Une seule opération indépendante peut attendre ; toute demande supplémentaire est rejetée immédiatement.
- Les appels imbriqués du même thread sont réentrants.
- L'annulation d'un appel en attente retire celui-ci sans l'exécuter plus tard.
- Les générations du modèle passent par le coordinateur.
- Les adaptateurs lourds non liés au modèle peuvent utiliser `OrionCore.executeHeavyTask(name) { ... }`.

Cette étape ne prouve pas encore que tous les adaptateurs OCR, synchronisation, restauration et import utilisent le coordinateur. AI Studio devra vérifier les points d'entrée et les appels directs qui resteraient en dehors de cette barrière.
