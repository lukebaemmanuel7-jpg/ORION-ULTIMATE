# Audit technique de Jarvis Android — référence de portage

Date : 2026-11-10  
Dépôt examiné : https://github.com/alwin123098/jarvis-android  
Révision examinée : branche main au moment de l'audit  
Périmètre : README, arborescence, manifest, Gradle, Kotlin LLM/STT/modèles/RAG/ViewModel, ponts JNI et C++.

> Cet audit est une inspection statique du code publié. Il ne constitue pas un benchmark ni une validation sur appareil.

## 1. Capacités réellement présentes dans le code

| Domaine | Éléments constatés |
|---|---|
| Runtime LLM | llama.cpp natif, modèle GGUF, session opaque JNI |
| Chat | template natif du modèle avec repli ChatML |
| Streaming | callback Kotlin token par token depuis JNI |
| Contrôle | mutex de session, arrêt coopératif par indicateur atomique |
| Sampling | greedy ou chaîne top-k/top-p/température |
| Modèles | catalogue Qwen 0.5B/1.5B, Whisper Tiny/Base anglais et Tiny multilingue |
| Téléchargement | OkHttp, fichier partiel et requête Range |
| STT | whisper.cpp, PCM mono 16 kHz |
| TTS | Android TTS intégré |
| RAG | base locale texte/Markdown/JSONL et classement BM25 |
| Interface | Jetpack Compose, ViewModel et flux d'état |
| Compilation | workflow GitHub Actions, récupération séparée des moteurs natifs |

## 2. Problèmes de portage et défauts observés

### P0 — reprise des téléchargements non sûre

Dans `ModelRepository.download`, la requête Range est envoyée si un fichier partiel existe, mais la réponse n'est pas vérifiée pour s'assurer qu'elle est HTTP 206 avec un `Content-Range` commençant exactement à l'offset attendu. Si le serveur renvoie HTTP 200 avec le fichier complet, le code ouvre le fichier partiel en mode append à l'offset existant et risque de produire un fichier corrompu. La longueur totale est calculée par addition de l'offset et de la longueur du corps sans validation de l'en-tête Content-Range. Le renommage final n'est pas contrôlé et aucun hash SHA-256 n'est vérifié.

**Décision :** ne pas reprendre ce code tel quel. Porter seulement le concept, avec validations strictes, checksum lorsque disponible, limites de taille, annulation et finalisation atomique.

### P0 — annulation / durée de génération

Jarvis expose un arrêt coopératif par drapeau atomique. Il ne suffit pas à lui seul à garantir un délai maximal pendant un appel natif bloqué. Le cycle de vie Kotlin doit aussi empêcher la destruction d'une session pendant une génération active. Le ViewModel annule le Job et demande l'arrêt, mais le chemin de retour, la sauvegarde et l'état UI doivent être testés dans les cas d'erreur et d'annulation.

**Décision :** adapter les idées de streaming et d'arrêt au callback d'abandon du runtime ORION b5600, avec délai monotone, état de génération toujours libéré et diagnostic explicite.

### P1 — paramètres par défaut inadaptés à la cible

Le code charge par défaut un contexte de 2048, batch 512 et entre 2 et 6 threads. Ce profil peut être coûteux pour l'Infinix X6725 (~3,7 Gio de RAM totale). Il ne doit pas être repris sans benchmark. La configuration doit être adaptative, commencer prudemment et tenir compte de la mémoire disponible.

### P1 — langue STT par défaut

Le catalogue et le moteur sélectionnent Whisper Tiny anglais par défaut et `WhisperEngine.transcribe` utilise `language = "en"`. Le modèle Tiny multilingue existe, mais n'est pas le défaut. Pour ORION, le défaut doit être multilingue et la langue française explicitement configurable/détectable.

### P1 — index documentaire et français

Le récupérateur BM25 est léger et sans dépendance externe, mais son tokenizer utilise une expression régulière qui ne couvre pas correctement toutes les lettres accentuées françaises. Il accepte TXT, MD et JSONL ; ce n'est pas un pipeline complet PDF/DOCX/OCR. Les passages sont découpés par fenêtres de caractères, sans métadonnées de page détaillées.

### P1 — mémoire conversationnelle

Les conversations sont enregistrées en JSON dans le stockage privé. Ce mécanisme est utile pour l'historique, mais ne remplace pas la mémoire personnelle structurée et chiffrée d'ORION. Il faut garder les deux responsabilités séparées : historique de dialogue d'un côté, souvenirs explicites chiffrés de l'autre.

### P2 — cycle de vie et robustesse

- Le chargement du modèle et le déchargement doivent être sérialisés avec génération et arrêt.
- La capture audio doit vérifier les permissions et les erreurs d'initialisation/lecture.
- Les erreurs JNI ne doivent pas être converties silencieusement en chaîne vide.
- Les modèles téléchargés doivent être validés avant d'être proposés comme prêts.
- La base RAG doit limiter les tailles et nombres de documents afin d'éviter une consommation mémoire incontrôlée.

## 3. Compatibilité native

Jarvis récupère llama.cpp `b4211` et whisper.cpp `v1.7.4`. ORION utilise llama.cpp `b5600`. Les symboles et structures C/C++ de ces versions ne doivent pas être mélangés.

Le portage doit conserver un seul runtime llama.cpp dans l'APK ORION. Les abstractions Kotlin et les comportements de Jarvis peuvent être adaptés ; les fichiers natifs doivent être réécrits/portés contre les headers de la version ORION et compilés ensemble.

## 4. Opportunités à forte valeur pour ORION

1. Streaming natif progressif plutôt que réponse complète à la fin.
2. Application du template de chat intégré au modèle, avec repli contrôlé.
3. Catalogue et gestionnaire de modèles unifiés.
4. Pipeline STT/TTS séparé de l'interface.
5. RAG BM25 comme source supplémentaire, combiné aux outils documentaires ORION.
6. Tests de cycle de vie du modèle et de l'état UI.
7. Indicateurs de progression et diagnostics exploitables.

## 5. Décision de non-régression

Aucun module Jarvis ne sera copié en bloc. Chaque portage doit être isolé, adapté à l'architecture Android d'ORION, licencié, testé et compilé. ORION garde ses fonctionnalités existantes et sa mémoire chiffrée.
