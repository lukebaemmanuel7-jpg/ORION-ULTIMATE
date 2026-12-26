# Memind context compiler provenance

Imported source: `memind-integrations/claude-code/scripts/lib/context_compiler.py`
Vendored path: `external/vendor/memind/memind-integrations/claude-code/scripts/lib/context_compiler.py`
Original repository: https://github.com/openmemind/memind
Pinned source commit: `7536460664228a7b48e41c4ed61f2a75af244b17`
Original Git blob SHA: `6785c24c70092b266d020f8ffc474f44b67a21a0`
Original license: Apache License 2.0; full notice retained at `external/vendor/memind/LICENSE`.

The module is copied byte-for-byte. It is a standard-library-only context compiler that normalizes, deduplicates, prioritizes and renders session, memory-retrieval and tool-context sections under configurable per-section, per-entry and total character budgets. It includes explicit ordering/priority policies and truncation notices. It performs no network access or filesystem writes.

The upstream unit test file `memind-integrations/claude-code/tests/test_context_compiler.py` is also copied byte-for-byte to the corresponding vendored test path. It exercises context ordering, deduplication, priority and budget behavior. Tests have not been executed in ORION; the original test imports the source through its upstream `scripts.lib` layout, which is preserved under this vendored subtree.

This is a candidate context-formatting utility, not an ORION memory policy. Its category priorities, character budgets, XML-like wrapper tags and metadata assumptions are Memind-specific and must be mapped to ORION's own CORE/memory contract before any integration. No runtime wiring performed.
