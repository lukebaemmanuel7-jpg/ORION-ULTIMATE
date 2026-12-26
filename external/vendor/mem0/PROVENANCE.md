# Mem0 selective intake

Upstream: `mem0ai/mem0`
Commit: `01e71093f862b7a76d83384433f7be3a955da06e`
Apache-2.0 LICENSE copied byte-for-byte (blob `d20d5102c3cf97ecbee54afd65893de4a11d26fe`).

- `mem0_cli_utils/redact_key.py` extracts the original `redact_key` function from `cli/python/src/mem0_cli/config.py` (blob `cc513ce4d084c06bd470defb498fc3fe3816ed77`).
- `mem0_cli_utils/sanitize_agent_data.py` extracts the original `sanitize_agent_data` projection from `cli/python/src/mem0_cli/output.py` (blob `dc1524d330eedb943cf49db8aa47f99b02195cdb`), with only the `Any` typing import added. It is a command-specific field projection, not general data-loss prevention; pass-through branches remain pass-through.
- `tests/test_selected_helpers.py` is an ORION intake test, not upstream tests.
- The Mem0 CLI modules were not copied because they include configuration/CLI and Rich dependencies.

Tests have not been run. Source remains isolated.
