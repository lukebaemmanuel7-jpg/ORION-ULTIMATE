# ORION — modèle multi-fournisseurs et bascule résiliente

Date : 2026-12-02  
Branche : `audit/foundation-0.5.0-integration-status-20261201`

## Changement réalisé

Ajout de `OrionModelGatewayRouter` dans le CORE Kotlin.

Le routeur :
- accepte une liste ordonnée de passerelles de modèles identifiées ;
- tente les modèles dans l'ordre de priorité ;
- passe au candidat suivant lorsqu'un fournisseur renvoie `null`, une réponse vide ou déclenche une exception ;
- applique un délai de refroidissement après un nombre configurable d'échecs consécutifs ;
- retente automatiquement un fournisseur après expiration du délai ;
- remet son compteur d'échecs à zéro après une réponse valide ;
- expose un instantané immuable de l'état de santé des fournisseurs.

Le routeur ne crée pas de thread et n'effectue aucun téléchargement. L'appel doit rester hors du thread UI, comme le pipeline ORION existant.

## Tests ajoutés

`OrionModelGatewayRouterTest.kt` contient quatre tests JUnit :
1. bascule vers le fournisseur secondaire si le principal est indisponible ;
2. refroidissement après échecs répétés, maintien du fournisseur secondaire, puis nouvelle tentative après expiration ;
3. isolation des exceptions et réponses vides ;
4. attribution de l'identifiant du candidat lorsque le fournisseur ne renseigne pas son nom.

## Vérification exécutée

- Compilation Kotlin 1.9 d'un harnais isolé reprenant le routeur et ses contrats minimaux : **PASS**.
- Exécution du harnais : **PASS** — bascule, refroidissement, reprise et isolation d'exception.
- Exécution des tests JUnit du projet : **NOT RUN** — Gradle et Gradle Wrapper restent absents de l'environnement.
- Compilation Android/APK : **BLOCKED** — contrainte de quota/environnement déjà signalée.
- Validation sur Infinix X6725 : **NOT TESTED**.

## Limite d'intégration à ne pas masquer

Le dépôt ne présente actuellement qu'une passerelle concrète identifiée dans l'application : Termux/llama.cpp (Qwen). Le routeur est donc ajouté comme mécanisme CORE réutilisable, mais il n'est pas encore activé dans `MainActivity` : le brancher avec une seule passerelle ne fournirait aucun véritable basculement et pourrait même retarder les nouvelles tentatives après une panne.

Il deviendra opérationnel dans le pipeline applicatif dès qu'une seconde passerelle réelle, configurée et autorisée sera raccordée. Aucun fournisseur fictif ni accès cloud non configuré n'a été ajouté.

## Historique Git

- `456336f736ef52a9ec901cd9c4da058cc433b33a` — ajout du routeur de passerelles.
- `38141ef9816f34a6b705a8faa9aa0688f13992cd` — ajout des tests JUnit.

La compilation Android, les tests JUnit du projet et l'essai sur appareil restent explicitement non validés.
