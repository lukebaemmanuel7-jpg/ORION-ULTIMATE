# Bibliothèque hors ligne Kiwix / ZIM — ORION v0.4.1

## État réel

Le catalogue OPDS, le gestionnaire de téléchargement et l'adaptateur de lecture natif sont intégrés dans termux-widget/server/ et raccordés à la passerelle CORE.

Les archives .zim ne sont pas fournies dans le dépôt et ne sont pas téléchargées automatiquement. Le lecteur python-libzim est facultatif. En son absence, le catalogue et l'acquisition peuvent rester disponibles, mais la recherche et la lecture locales sont signalées comme indisponibles.

## Composants

- orion_knowledge_library.py : espace documentaire local et manifeste des ressources.
- orion_kiwix_catalog.py : découverte OPDS, liste blanche HTTPS, acquisition ouverte uniquement, reprise, contrôle de taille, SHA-256 et signature ZIM.
- orion_kiwix_native.py : lecture et recherche locale avec python-libzim, sans exécuter le HTML embarqué.
- orion_termux_bridge.py : routes authentifiées /v1/kiwix/*.
- KiwixLibraryPanel.tsx : interface de recherche, acquisition, consultation et confirmation.

## Règles d'acquisition

1. La découverte du catalogue est déclenchée par une action explicite dans l'interface.
2. Seules les entrées OPDS autorisées et les acquisitions ouvertes sont acceptées.
3. Aucun téléchargement automatique ou en arrière-plan n'est déclenché.
4. Chaque acquisition exige l'approbation utilisateur.
5. Au-delà de 256 Mio, une seconde confirmation portant sur la taille exacte est exigée.
6. Les tailles inconnues sont bloquées par l'interface.
7. La taille maximale par archive, le budget cumulé, l'espace libre, la reprise, la validation HTTP Range, le SHA-256 et l'en-tête ZIM sont contrôlés par le catalogue.
8. Les archives sont stockées dans ~/.orion/data/library/KNOWLEDGE/Books/kiwix, jamais dans le coffre privé.

Les valeurs de budget et de taille sont celles du catalogue versionné ; elles doivent être lues depuis son code et le manifeste plutôt que dupliquées dans une configuration indépendante.

## Lecture locale

Le lecteur python-libzim ouvre les archives vérifiées et extrait le texte à la demande, avec des limites de taille. L'interface n'exécute pas le HTML des articles.

Installation facultative depuis Termux, lorsque les roues sont compatibles avec l'ABI et la version de Python :

```bash
python -m pip install -r termux-widget/requirements-kiwix.txt
```

Cette installation n'est pas exécutée automatiquement. Vérifier ensuite l'état du lecteur dans le panneau Kiwix.

kiwix-serve n'est pas requis par le lecteur natif intégré.

## Routes CORE

- GET /v1/kiwix/status
- POST /v1/kiwix/catalogue
- POST /v1/kiwix/download
- POST /v1/kiwix/search
- POST /v1/kiwix/open
- POST /v1/kiwix/article

Toutes les routes passent par la passerelle locale authentifiée. Les recherches de catalogue et téléchargements exigent user_approved: true. Les recherches et lectures locales ne déclenchent aucun accès Internet.

## Limites actuelles

- Aucune archive ZIM n'est incluse ou préinstallée.
- La lecture et la recherche réelles restent à tester sur Termux / Infinix.
- La disponibilité de python-libzim dépend de l'ABI ARM64 et de la version de CPython installée.
- L'interface signale explicitement l'absence du lecteur au lieu de prétendre que les archives sont consultables.
