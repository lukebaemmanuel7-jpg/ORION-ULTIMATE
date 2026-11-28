# ORION optional Termux backend

This directory contains the Python document, task-planning, and security modules ported from the archived `reference/termux_3.0.1` source tree.

## Scope

- Optional Termux-side service components only; they are not packaged into the Android APK.
- The Android app remains independently usable and is not made dependent on Termux.
- These modules are not yet connected to the Android Bridge or the existing server API.
- They must not be described as production-ready until the device-side integration and tests pass.

## Layout

- `modules/documents`: PDF, DOCX, TXT, HTML and CSV extraction; SQLite registry; import, search and response helpers.
- `modules/task_engine`: persistent task planning and explicit approval tracking. It does not execute external actions.
- `modules/security_gateway`: password/session helpers and AES-GCM encrypted storage.

The modules resolve their data directory relative to this folder, so runtime data is stored under `termux/server/data`.

## Setup in Termux

Use Python 3.11+ and install dependencies from this directory:

```sh
cd ~/ORION_ULTIMATE_3.0_MOBILE_READY/termux/server
python -m venv .venv
. .venv/bin/activate
python -m pip install --upgrade pip
pip install -r requirements.txt
```

Do not copy live databases or encryption keys into Git. Keep `data/`, virtual environments, logs, model files and secrets out of version control.

## Current integration limits

1. No HTTP Bridge is started by these modules.
2. No Android-to-Termux API contract has been connected or verified.
3. The document registry and the Android document store are separate until an explicit export/import migration is implemented.
4. The Task Engine records plans and approvals only; approved steps remain `approved_not_executed`.
5. The Python security key store is separate from Android Keystore and must not be assumed to share keys with the APK.

## Smoke checks

From this directory, after installing requirements:

```sh
python -m compileall -q modules
python -c "from modules.documents.registre_documents import statistiques; print(statistiques())"
python -c "from modules.task_engine.engine import health; print(health())"
python -c "from modules.security_gateway.gateway import health; print(health())"
```

These checks validate imports and basic initialization only; they do not replace integration, security or device testing.


## Android document engine status

The Android app maintains its own document originals and passage index under its private `ORION_DATA/documents` directory. It currently indexes TXT, Markdown, CSV, JSON, XML, HTML and DOCX. PDF files may be archived, but PDF text extraction is not yet wired into the Android app. The Termux Python backend has a separate SQLite registry and supports PDF extraction through `pypdf`; these stores are not synchronized.

Do not copy the Termux database over the Android JSON index or assume their identifiers are interchangeable. A versioned export/import bridge and migration tests are required before unifying them.
