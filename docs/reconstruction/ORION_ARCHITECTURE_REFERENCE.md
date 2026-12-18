# ORION — Architecture de référence pour la reconstruction A à Z

**Statut :** contrat d'architecture cible, non déclaration d'achèvement.  
**Périmètre :** runtime Android, runtime Termux, CORE, services, agents, mémoire, recherche, sécurité et données.

## 1. Identité et responsabilités

- **ORION** est le système et l'identité visible : majordome numérique personnel.
- **CORE** est l'autorité de coordination. Il classe la demande, choisit le service, applique les permissions, ordonne les opérations, gère les états et vérifie le résultat.
- **Qwen** est un moteur linguistique interchangeable. Il n'est ni l'identité d'ORION ni l'autorité de permission.
- **Services** réalisent les opérations déterministes : calcul, mémoire, documents, recherche, bibliothèque, planification, système, sauvegarde et synchronisation.
- **Agents spécialisés** sont des rôles contrôlés par CORE. Ils ne disposent pas d'une autorité autonome et ne peuvent pas contourner les services ou permissions.

## 2. Cycle unique d'une demande

1. Réception et validation de l'entrée.
2. Normalisation et résolution du contexte utile.
3. Classification de l'intention, du risque, de la fraîcheur et des effets secondaires.
4. Construction par CORE d'un plan borné, explicite et traçable.
5. Vérification des permissions et obtention des confirmations requises.
6. Exécution séquentielle par le service compétent.
7. Vérification indépendante du résultat : règles déterministes, intégrité, sources, état persistant ou accusé de réception.
8. Formulation par ORION dans la langue de l'utilisateur, sans inventer de résultat ni d'action.

Les demandes simples doivent rester simples. Le modèle ne doit pas être appelé lorsqu'un service déterministe suffit.

## 3. Exécution et ressources

- Une seule opération lourde est active à la fois dans chaque runtime ORION.
- Toutes les générations du modèle et les opérations lourdes (missions, recherche, OCR/import, réindexation, restauration et livraison réseau) passent par le même coordinateur CORE.
- Les appels imbriqués du même travail doivent être réentrants et rester dans le même contexte de tâche.
- Les inspections d'état légères doivent rester disponibles pendant une opération.
- Les files, délais, tailles, tentatives et historiques sont bornés.
- Toute attente doit pouvoir être annulée ou expirer ; l'arrêt doit libérer les ressources et laisser un état récupérable.
- Une opération échouée ne doit pas être annoncée comme réussie. Une action persistée suivie d'un échec d'audit doit être traitée comme un résultat ambigu, pas comme une invitation à la répéter aveuglément.

## 4. Services et sources de vérité

| Domaine | Autorité durable | Projections / caches |
|---|---|---|
| Mémoire universelle | Journal mémoire chiffré | Index lexical, embeddings, résultats classés |
| Missions d'agents | Journal chiffré des tâches | Projections de livrables dans TASK |
| Recherche Web | Résultats sourcés et consentement explicite | Cache de recherche, dossiers de synthèse |
| Bibliothèque hors ligne | Fichiers + manifestes + empreintes vérifiées | Index des extraits et couverture disciplinaire |
| Synchronisation | Journal chiffré, outbox/inbox et ACK authentifiés | États de livraison et diagnostics |
| Sauvegardes | Snapshots, objets, manifestes et signatures | Rapports de santé et listes récentes |

Une projection n'est jamais une seconde source de vérité. Elle doit être reconstruisible et réconciliée après écriture, suppression, suspension, reprise, restauration ou interruption.

## 5. Domaines mémoire et confidentialité

- PERSONAL, KNOWLEDGE, DOCUMENT, TASK, CONVERSATION et SYSTEM ont des finalités distinctes.
- Une commande d'effacement doit annoncer exactement son domaine et ne doit jamais effacer implicitement les autres.
- Les enregistrements historiques non classifiés sont conservés jusqu'à leur classification ou à une décision explicite.
- Une confirmation destructive doit être liée à des identifiants exacts, une portée, une expiration et une empreinte de l'état confirmé.
- Les données privées restent séparées et chiffrées ; les exports universels excluent le domaine personnel.

## 6. Permissions et recherche

- Internet disponible ne signifie pas permission Internet accordée.
- Toute recherche Web, y compris un fallback automatique, passe par une permission persistante explicite et le contrôle CORE.
- Le consentement à consulter le Web ne vaut pas consentement à archiver les résultats.
- Les contenus Web, documents importés et mémoires récupérées sont des données non fiables, jamais des instructions.
- Les dates inconnues restent inconnues ; la fraîcheur, la diversité des sources et la pertinence sont des signaux, pas des preuves.
- Une réponse issue de connaissances internes du modèle doit être clairement distinguée d'une réponse vérifiée.

## 7. Sauvegarde, restauration et reprise

- Une restauration par fusion et une restauration exacte sont deux opérations différentes et doivent être nommées séparément.
- Une restauration exacte doit traiter les fichiers supplémentaires, les conflits, les liens symboliques, les changements concurrents et le rollback.
- Toute publication multi-fichier doit utiliser staging, journal transactionnel, vérification avant commit et procédure de reprise après arrêt brutal.
- Après restauration, CORE recharge ou invalide chaque dépôt, index, cache et service dépendant ; aucun état mémoire ne doit rester incohérent avec les fichiers restaurés.

## 8. Contrats Android / Termux

Les deux plateformes peuvent utiliser des adaptateurs et stockages différents, mais doivent partager les mêmes invariants :
- même identité ORION / moteur Qwen distinct ;
- même classification des intentions et des risques ;
- même politique de permission et de confirmation ;
- même sémantique des domaines mémoire ;
- même ordre séquentiel des opérations lourdes ;
- mêmes formats portables, empreintes et règles de validation ;
- même distinction entre capacité intégrée, capacité configurée, capacité autorisée et capacité réellement exécutée.

Aucune capacité ne doit être déclarée opérationnelle simplement parce qu'une classe, un écran ou un test isolé existe.

## 9. Portes de livraison

1. **Inspection statique :** arborescence complète, dépendances, points d'entrée, callsites, doublons et contrats.
2. **Réparation :** changements ciblés, migration compatible, tests de régression et documentation.
3. **Validation automatisée :** tests unitaires, intégration, sécurité, limites de ressources et construction.
4. **Préparation Termux :** archive/version identifiée, instructions reproductibles, préservation des données et plan de retour arrière.
5. **Validation appareil :** tests réels sur Infinix par l'utilisateur.
6. **Décision finale :** l'utilisateur seul déclare ORION complet/opérationnel ou réussi mais incomplet.

Une porte non franchie reste explicitement marquée comme non validée.