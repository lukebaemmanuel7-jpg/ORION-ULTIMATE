# ORION — résultat final attendu et critères d'acceptation

## 1. Produit final
Un majordome numérique personnel, cohérent et fiable, qui comprend les demandes, anticipe les besoins raisonnablement, analyse, organise et agit dans les limites des permissions accordées. ORION doit rester une seule identité, avec un CORE souverain sur la politique et des services/facettes spécialisés.

## 2. Expérience utilisateur
- Conversation naturelle en français en priorité, adaptable à la langue et au niveau de détail demandés.
- Réponses simples aux demandes simples ; analyse approfondie seulement lorsqu'elle apporte une réelle valeur.
- Continuité des conversations et rappel des informations autorisées, sans mélanger les espaces privés.
- Explication honnête de ce qui est connu, incertain, indisponible ou non vérifié.
- Interface Android cohérente avec l'identité visuelle ORION et commandes accessibles.
- Fonctionnement dégradé clairement signalé lorsque réseau ou modèle local est indisponible.

## 3. Intelligence et routage
- CORE comprend la demande et choisit le service approprié.
- Qwen local intervient pour le langage, pas pour remplacer les calculs déterministes.
- Mathématiques, physique, électronique et sciences utilisent des moteurs de calcul ou procédures vérifiables lorsque possible.
- Recherche Web bornée, sources identifiables et vérification des contradictions.
- Une seule inférence Qwen lourde à la fois ; contexte et sorties bornés.
- CORE garde la décision finale et vérifie la réponse avant restitution.

## 4. Facettes cohérentes
- ORION : interface et identité générale.
- ATHENA : analyse et stratégie.
- SESHAT : recherche, connaissances et documentation.
- HARMONIA : communication et coordination.
- THOTH : sciences et calculs.
Chaque facette a son périmètre, ses conversations et sa mémoire de travail contrôlés. Aucun agent ne peut se donner des permissions ni déclencher des tâches enfants de sa propre initiative.

## 5. Missions et opérations
- Missions séquentielles avec état durable.
- CORE choisit explicitement de continuer, ajouter une tâche, terminer, suspendre ou échouer.
- Toute nouvelle tâche est validée et persistée avant exécution.
- Reprise fiable après fermeture ou interruption, sans perte de décision ni double exécution.
- Annulation, délais, limites de tentatives et audit des résultats.
- Les opérations sensibles attendent une confirmation humaine.

## 6. Mémoire et savoir
- Mémoire personnelle chiffrée et privée.
- Mémoire de mission distincte.
- Bibliothèque documentaire distincte, consultable et indexable.
- Import de PDF, documents, feuilles de calcul et autres formats pris en charge, avec extraction et recherche du contenu.
- Gestion des sources, déduplication, intégrité, droits, quotas et suppression.
- Kiwix/ZIM : catalogue facultatif, téléchargement approuvé, reprise, vérification et recherche hors ligne sans dépendance obligatoire à l'application Kiwix.

## 7. Plateformes et fonctionnement
- Application Android native stable.
- Runtime Termux stable sur l'Infinix cible, démarrage/arrêt/reprise propres.
- Qwen local fonctionne réellement lorsque le modèle est installé ; diagnostic clair sinon.
- Android et Termux partagent l'identité ORION et des contrats sûrs.
- Offline d'abord lorsque les ressources locales suffisent ; Internet utilisé de façon contrôlée lorsque nécessaire.

## 8. Sécurité et gouvernance
- Chiffrement et séparation des données.
- Permissions minimales et révocables.
- Aucun accès implicite aux fichiers, shell, réseau, comptes ou commandes système.
- Confirmation avant actions externes ou sensibles.
- Journaux utiles, protégés et sans fuite de secrets.
- Contrôles de limites, intégrité et provenance.

## 9. Preuves de livraison exigées
Le projet ne sera déclaré opérationnel qu'après :
1. audit des modules et raccordements ;
2. tests unitaires et d'intégration réussis sur la révision livrée ;
3. compilation Android réussie ;
4. installation et validation réelle sur l'Infinix ;
5. tests Termux et génération Qwen réelle ;
6. tests de reprise, chiffrement, permissions et modes offline ;
7. vérification des fonctions clés de bout en bout ;
8. registre des défauts mis à jour et aucun blocage critique caché.

Une fonctionnalité prévue mais non intégrée doit rester marquée incomplète. Un test ajouté mais non exécuté n'est pas un test réussi. Une compilation réussie ne vaut pas validation appareil.

## 10. Définition de « prêt »
ORION est prêt lorsque les capacités annoncées fonctionnent réellement, sont raccordées au CORE, respectent les permissions, passent les tests applicables et sont stables sur l'appareil cible. Tant que ces preuves ne sont pas réunies, le statut reste « en développement » ou « validation en attente ».