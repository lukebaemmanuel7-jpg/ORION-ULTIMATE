# Inventaire des sources ORION retrouvées — 20 novembre 2026

## Branches et livrables identifiés

| Famille | Éléments retrouvés | Utilisation retenue |
|---|---|---|
| ORION-Ultime 1.x | Archives 1.0.0 à 1.18.0, nombreuses révisions | Historique; ne pas fusionner directement sans migration |
| ORION ULTIMATE 2.x | 2.0 à 2.4.0 et modules reasoning | Référence pour fonctions Python/Termux |
| ORION 3.x Termux | 3.0 alpha, 3.0 mobile-ready, correctif 3.0.1 | Backend historique; copie source assainie dans `reference/termux_3.0.1` |
| ORION Android | sources 0.6.1, fusion 0.7.x, source 0.8.0 memory-control | Base Android actuelle de travail, portée ici à 0.8.1-dev |
| APK Android | 0.7.3, 0.8.2 à 0.9.22, APK de référence 11 novembre | Binaires de comparaison seulement; source exacte 0.9.22 absente |
| ORION V1.6 | `ORION_V1.6_TEST_COMPLET.zip` | Référence Python historique assainie dans `reference/v1.6` |
| Open Jarvis / Jarvis Android | source Open Jarvis, APK et archive d'artefact Jarvis | Modules explorés dans la fusion 0.7/0.8; ne pas intégrer les fonctions non validées |
| ORION CONTROL | paquets 1.0/2.0, bridge 1.1 à 1.3, collecteur audit | Outils locaux d'administration/diagnostic, distincts du runtime Android |

## Empreintes SHA-256 des principales archives auditées

- `ORION_ULTIMATE_0.8.0_MEMORY_CONTROL.zip` : `e50e6d506a402c88ef228ee166232ee0b9be14d7cd8b2cce5fc74588cb0b3aa0`
- `ORION_ULTIMATE_REFERENCE_2026-11-06.zip` : `47d9332661ad3d6e78b737eb33736d9c5666cde9da90e31324180d24a0fef08f`
- `ORION_CURRENT_SOURCE.tar.gz` : `5d8169d3ddc8793f132753f8373cda8eca390b4d0ea23964764ac063cc7fb40e`
- `ORION_ULTIMATE_2.0_TERMUX.tar.gz` : `5bb87102da770d59024d681626e1f00d261a845cd934ac76cd354eb14720a2cd`
- `ORION-ULTIMATE-3.0.1-TERMUX-CORRECTIF.zip` : `90d200af514e88b8685253d63dcbe2fe3c1f83a17fe8af1599a4bd287d23ef77`
- `ORION_ULTIMATE_3.0_MOBILE_READY.zip` : `8d5350b23cc68cc04ff1e77a0a6df09724c51c3bd79f4fda44eb3b8c7008a2c6`
- `ORION_V1.6_TEST_COMPLET.zip` : `87805b9149bcdecfcbc0e53499455835c50fde55386f782a3dc1a6de71ee25fc`
- `ORION-ULTIMATE-0.9.22.apk` : `242e82f657b463bf8a43c1abd4387ef52f035e01eb49155ecac9b5de0b0cc082`

## Politique d'assainissement

Les bases SQLite, historiques JSON, données personnelles, fichiers de jetons, caches Python, fichiers de compilation et dossiers de sauvegarde de données ont été exclus de cette copie de travail. Les sources historiques et les archives originales restent dans la bibliothèque; cette copie n'en modifie aucune.
