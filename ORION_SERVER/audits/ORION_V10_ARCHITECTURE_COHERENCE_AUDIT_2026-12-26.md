# ORION V10 — audit de cohérence de l'architecture transversale

**Date :** 26 décembre 2026  
**Révision source :** `feat/orion-architecture-contracts-20261222`  
**Statut :** audit documentaire ; contrats non approuvés définitivement

## 1. Résultat de cohérence structurelle

Les éléments suivants sont présents dans les sources auditées :

| Élément | Volume observé | Résultat structurel |
|---|---:|---|
| Familles fonctionnelles | 8 | Contrats définis |
| Domaines principaux | 32 | 4 domaines par famille dans l'index |
| Regroupements fonctionnels | 11 | 11 contrats définis |
| Affectations domaine→regroupement | 47 | Les 32 domaines sont couverts ; chevauchements assumés |
| Rôles internes | 11 | 11 contrats détaillés |
| Groupes transversaux | 12 | 4 classe A, 5 classe B, 3 classe C |
| Espaces mémoire | 6 | 6 politiques, raccordement backend partiel |
| États de cycle de vie | 14 | Transitions autorisées explicites |
| Entités de données | 35 | Contrats et sensibilité déclarés |
| Règles de gouvernance | 12 | Contrats définis |
| Scénarios d'architecture | 10 | Contrats définis |
| Politiques de cas exceptionnels | 12 | Contrats définis |

La fonction `validateOrionArchitectureContracts()` contrôle explicitement plusieurs invariants : 11 rôles uniques, 8 familles, 4 sous-domaines par famille, 11 regroupements uniques, 35 entités, 32 entrées d'index famille/domaine, 12 règles de gouvernance, 10 scénarios et 12 politiques exceptionnelles. Ce code définit les assertions ; le présent audit n'a pas exécuté la suite TypeScript.

## 2. Répartition et chevauchements

L'index famille/sous-domaines est construit à partir du catalogue des 32 domaines, avec leur famille d'origine. Le contrôle de cohérence exige quatre domaines par famille.

La carte des regroupements contient 47 affectations pour 32 domaines uniques. Cela signifie que certains domaines contribuent à plusieurs regroupements. Ce chevauchement est cohérent avec une architecture transversale, à condition que :
- chaque tâche conserve un propriétaire de domaine unique ;
- les regroupements coordonnent et ne deviennent pas des autorités concurrentes ;
- CORE conserve le routage, les permissions, l'arbitrage et la validation finale ;
- les dépendances et conflits entre regroupements soient explicitement signalés.

Aucun domaine principal ne reste hors de la carte des 11 regroupements dans la source examinée. Cette couverture structurelle ne prouve pas que chaque regroupement est raccordé à des services opérationnels.

## 3. Rôles et autorité

Les 11 rôles sont distincts : CORE, responsable de famille, responsable de domaine, groupe transversal, agent spécialisé, moteur, outil, adaptateur, gestionnaire, interface et superviseur.

Le contrat CORE lui attribue l'identité, l'orchestration, les permissions, l'arbitrage et la validation finale. Les autres rôles disposent de périmètres, permissions, interdictions, données lisibles/écrites, limites de délégation et événements d'audit. Le validateur rejette une duplication de l'autorité centrale et les contrats de rôle sans permission ou action interdite.

**Point à maintenir :** les moteurs linguistiques, agents, groupes, outils et adaptateurs peuvent exécuter une tâche déléguée, mais ne peuvent pas devenir une autorité de permission ni valider seuls une mission inter-domaines.

## 4. Groupes transversaux et capteurs

Le gestionnaire définit les 12 groupes dans les états initiaux :
- classe A : AVAILABLE et non suspendable ;
- classe B : IDLE ;
- classe C : SUSPENDED.

Les groupes A sont protégés contre la suspension. Les capteurs caméra et microphone sont initialisés à `false`. Leur activation exige un consentement explicite ; un groupe sensible ne peut pas être activé sans autorisation.

La répartition 4/5/3 est cohérente avec la règle actuelle de ressources : groupes A 1–4 protégés, groupes C 7/8/11 suspendables en premier, groupes B différables. Cette cohérence structurelle doit être complétée par des tests sur toutes les transitions et sur les appels directs des adaptateurs.

## 5. Cycle de vie

Les 14 états couvrent absence, disponibilité, installation, configuration, préparation, activité, occupation, attente, suspension, erreur, indisponibilité, récupération et arrêt. Les transitions sont explicitement énumérées et le gestionnaire refuse une transition non autorisée.

Limite : un gestionnaire d'état et un tableau de transitions ne démontrent pas que tous les composants, adaptateurs, domaines et vues y sont réellement enregistrés ni que chaque changement d'état reflète un état matériel vérifié. Le raccordement global du cycle de vie reste à prouver.

## 6. Gaps d'intégration confirmés

1. **Contrats ≠ exécution :** les 32 domaines restent `SPECIFICATION_ONLY` dans les contrats runtime audités ; leur présence dans les catalogues ne signifie pas qu'ils sont tous opérationnels.
2. **Raccordement des groupes :** le registre signale que les invocations spécialisées activent temporairement le groupe 9 ; la sélection du groupe réellement requis par chaque domaine n'est pas encore généralisée.
3. **Pipeline principal :** CORE assemble des handlers pour les 32 domaines et un exécuteur générique sait les appeler avec autorisation. Cependant, aucun test E2E complet du chemin CORE→autorisation→handler→adaptateur→validation finale n'a été identifié dans l'audit antérieur.
4. **Couverture d'exécuteur :** la fonction de couverture du module générique `OrionMainDomainExecutors` retourne zéro handler parce que les handlers sont fournis séparément par CORE. Il ne faut donc pas l'interpréter seule comme « aucun handler n'existe ». Le calcul de couverture dans `OrionCore.getMainDomainExecutorCoverage()` compte la map réellement assemblée.
5. **Mémoire :** la façade, les politiques et les espaces existent, mais le routage de tous les chemins et l'intégrité/chiffrement de migration ne sont pas certifiés (voir audit mémoire).
6. **Groupements :** les contrats sont générés et validables structurellement ; le statut `CONTRACT_DEFINED` n'est pas un statut d'exécution.
7. **États matériels :** les mesures estimées du navigateur ne peuvent pas alimenter un statut physique Android ou Termux sans sonde native confirmée.

## 7. Tests E2E à ajouter au plan V10

- Chaque tâche est attribuée à un domaine propriétaire et un seul CORE autorité.
- Les regroupements multiples ne créent pas de double exécution ni de double validation.
- Une demande traverse au minimum CORE→autorisation→handler→adaptateur simulé/contrôlé→validation CORE.
- Un refus d'autorisation empêche l'appel du handler.
- Un adaptateur absent retourne `UNAVAILABLE` sans prétendre à une exécution.
- Une erreur de domaine ne suspend pas les groupes A et ne bloque pas CORE.
- Les groupes B/C suivent la politique de ressources ; A reste disponible.
- Caméra/micro restent OFF après démarrage, redémarrage, erreur et récupération.
- Les transitions lifecycle invalides sont refusées ; les états matériels inconnus restent UNKNOWN.
- Les 35 entités respectent propriétaire, champs obligatoires et sensibilité.
- Les 12 règles de gouvernance et 12 politiques exceptionnelles sont testées par cas positif et négatif.

## 8. Conclusion

La cohérence structurelle du catalogue transversal est bien avancée : les volumes et les invariants sont explicités, les 32 domaines sont répartis dans les huit familles et couverts par les regroupements, et les rôles/permissions/capteurs/lifecycle possèdent des contrats.

La principale dette n'est plus le manque de métadonnées : c'est la preuve d'exécution réelle, le raccordement uniforme des contrôles, la validation E2E et l'observation matérielle par plateforme. Le statut reste **STRUCTURE COHÉRENTE — INTÉGRATION ET VALIDATION INCOMPLÈTES**.
