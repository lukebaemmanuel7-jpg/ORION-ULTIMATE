# ORION ULTIMATE — Chantier 0.8.0
## Mémoire personnelle évolutive et pilotage numérique contrôlé

### Objectif
Faire évoluer ORION vers un assistant personnel qui apprend progressivement les préférences et informations que l'utilisateur choisit de lui confier, et qui peut piloter les applications Android compatibles avec des autorisations explicites.

### Mémoire personnelle
- Stockage local chiffré AES-GCM avec clé Android Keystore (mécanisme existant conservé).
- Mémorisation d'un fait personnel par commande explicite : « Souviens-toi que… », « Retiens que… » ou « Mémorise que… ».
- Interrupteur de mémorisation personnelle dans l'écran Mémoire; désactivé par défaut et activable explicitement par l'utilisateur.
- Les conversations restent distinctes des souvenirs de profil.
- Les mots de passe, codes PIN/OTP, clés privées, phrases de récupération et données de paiement sont refusés par la politique de mémoire.
- Consultation et suppression depuis l'écran Mémoire.
- Pas d'extraction silencieuse du contenu des applications, notifications, presse-papiers ou documents.

### Pilotage des applications
- Découverte et ouverture des applications disposant d'une activité de lancement.
- Interaction par service Accessibilité uniquement après activation manuelle dans les réglages Android.
- Le service est limité aux événements de changement d'écran/contenu; il ne collecte pas les textes d'écran en arrière-plan.
- Refus de saisir du texte dans un champ identifié comme mot de passe.
- Dans cette version, les boutons d'envoi/publication/suppression/achat/transfert/partage/soumission sont bloqués pour une exécution automatique; les champs de rédaction des applications de messagerie, e-mail, navigateur et paiement ne sont pas remplis automatiquement. L'utilisateur termine ces étapes manuellement. Un véritable dialogue de confirmation avec reprise contrôlée sera une étape ultérieure.
- Les applications bancaires, écrans système, contenus protégés et interfaces qui bloquent l'accessibilité peuvent rester inaccessibles.

### Connexions aux services numériques
Aucune permission Android ne donne un accès universel à tous les comptes. Chaque intégration doit être indépendante et documentée : API officielle/OAuth lorsque disponible, consentement par service, portée minimale, révocation et suppression des jetons. Les identifiants et codes ne sont jamais demandés à l'utilisateur dans le chat ni stockés dans la mémoire personnelle.

### État du chantier
- Ajout de `PersonalMemoryPolicy`.
- Mémorisation explicite des faits dans la catégorie `personal_profile`.
- Ajout du contrôle d'activation/désactivation dans l'écran Mémoire.
- Ajout de la politique de pilotage, du refus de saisie dans les champs mot de passe et des protections contre l'activation automatique des boutons à effet externe.
- Réduction des événements Accessibilité aux changements de fenêtre/contenu.
- Ajout de la déclaration Android `queries` pour découvrir les applications de lancement.

### À terminer avant déclaration de version stable
1. Centraliser les actions de l'agent dans un seul exécuteur et y brancher un écran de confirmation non contournable.
2. Ajouter un catalogue d'applications que l'utilisateur autorise individuellement.
3. Implémenter les intégrations OAuth/API une par une, avec révocation.
4. Ajouter tests unitaires de classification mémoire, migrations et politiques d'action.
5. Vérifier les permissions et règles Google Play si publication envisagée.
6. Compiler sur Android SDK/NDK et tester sur appareil réel.

### Limites connues
Cette livraison est une base d'architecture et de garde-fous, pas la promesse de piloter toutes les applications ni de se connecter automatiquement à tous les services. Android, les éditeurs d'applications et les règles de sécurité limitent volontairement certaines actions.
