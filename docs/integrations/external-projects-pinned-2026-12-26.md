# ORION external project intake — expanded scan (2026-12-26)

## Scope and safety boundary

This branch is an isolated external-project intake area. No upstream project is merged into ORION CORE, and no upstream code is imported into ORION's own source files.

**Important Git semantics:** entries below are Git submodules. They pin upstream commits; they are not vendored source copies inside ORION's Git object database. Use `git clone --recurse-submodules` or `git submodule update --init --recursive` to retrieve their independent source trees. ORION stores the submodule pointers and this inventory only.

## Linked projects — permissive licenses observed

| Project | Upstream | Pinned commit | License | Placement / note |
|---|---|---|---|---|
| CowAgent | https://github.com/zhayujie/CowAgent | d174b6c5be77666b5433b650ad324803958062ca | MIT | Existing candidate. |
| PersonalClaw | https://github.com/PersonalClaw/PersonalClaw | 240ed3ea875452b6961424b0609a4730e8cae34a | MIT | Existing candidate; upstream documents Python 3.12–3.13; Python 3.14 compatibility unproven. |
| OpenSarthi | https://github.com/OpenSarthi/opensarthi | 4891204d8041fbcbc5d6d87b0c15b788b168a501 | Apache-2.0 | Existing candidate; Android uses Capacitor + Chaquopy; Termux fit unproven. |
| Mayros | https://github.com/ApiliumCode/mayros | 70bca5868ecde3f7ad516f22882cb665b6e88d3b | MIT | Existing candidate; upstream requires Node.js 22+. |
| OpenSelf | https://github.com/Open-Self/Open-Self | f0650e302615f368fb769cb949e0f9bf3b4953ee | MIT | Personal context OS, source-attributed memory and MCP context compiler. |
| Waku Agent | https://github.com/ShenSeanChen/waku-agent | 0cc6303311491a36f84a662304b30acfcf658c51 | MIT | Agent harness, persistent event inbox, memory, evaluations and approval gates. |
| SenClaw | https://github.com/SenClaw/senclaw | 37105cdca9a6ca6416a8c84e1a0f1578250aacf7 | MIT | Rust agent runtime, permissions, memory, scheduling, MCP and desktop supervision. |
| MagicPhone | https://github.com/fazakis/magicphone | a3a02933e1eb214396261b5124c53c3369cb821f | MIT | Android Accessibility automation; early implementation; inspect approval and screen-data boundaries. |
| Omni | https://github.com/stevancarlon/omni | c2c4dfa710ae00fdbef6dcd93f0d02dd4183b426 | Apache-2.0 | Experimental Android accessibility agent with Kotlin app and Elixir backend. |
| PhonePilot | https://github.com/gotogrub/PhonePilot | 99cf074da7b30143a363ad08132397db27cd5bde | MIT | Local VLM + ADB Android control; Docker/Ollama host requirements make direct Termux fit unlikely. |
| Termux MCP Bridge | https://github.com/belacorc/termux-mcp-bridge | a034f9e3ed1be2f414a504696ef9a40deedc50c6 | MIT | Termux MCP bridge; high-risk command/device surface. Do not expose remotely or execute without separate security review and strict authorization. |
| Docling | https://github.com/docling-project/docling | 97a0c7a8d44d70c7a57103433ed3e74f0e2aa81a | MIT | Document parsing and structured extraction; likely PC/server-side due dependency footprint. |
| LiteRT-LM | https://github.com/google-ai-edge/LiteRT-LM | fc17a81321127fa4c75e377980af1991c6f475a2 | Apache-2.0 | On-device inference runtime; evaluate native Android integration and hardware support. |

## Isolated copyleft submodules

Kept in a separate directory because reciprocal licensing obligations require review before combining, modifying, redistributing, or exposing these projects as network services. They remain independent upstream submodules.

| Project | Upstream | Pinned commit | License | Note |
|---|---|---|---|---|
| NovaPersonalAgent | https://github.com/deepnovacore/NovaPersonalAgent | 1b2e795e505bd426d8fbc76b3bc13d5f01ceccd7 | GPL-3.0 | Mobile/PC personal agent; separate license review required. |
| MIRA | https://github.com/Vexillon-ai/MIRA | c3deabc4fd28697f652bb1664b3e6d01edd8d82b | AGPL-3.0 | Network-service copyleft obligations require separate review. |
| Dagu | https://github.com/dagucloud/dagu | 8741834363539e26589ade04e8ff2434ea87a153 | GPL-3.0 | Workflow engine; separate license review required. |
| Khoj | https://github.com/khoj-ai/khoj | df727c9994dabfe12139b5bbcb55bf05280306e9 | AGPL-3.0 | Knowledge/RAG system; maintenance and runtime requirements need review. |

## Archived reference

| Project | Upstream | Pinned commit | License | Note |
|---|---|---|---|---|
| OpenJarvis | https://github.com/Danush-Aries/OpenJarvis | c7a5ce0a3321d12c391800e8293dfe0e584e308f | MIT | GitHub repository metadata reports archived; retained as historical reference, not active integration candidate. |

## Quarantine — no source submodule added

| Project | Upstream | Reason |
|---|---|---|
| Chandra | https://github.com/jrimmer/chandra | No root LICENSE file found in this scan; obtain explicit license confirmation before importing source. |
| DroidLlama | https://github.com/rdiazjr/droid-llama | No root LICENSE file found in this scan; obtain explicit license confirmation before importing source. |
| Autonion Automation Companion | https://github.com/Autonion/Automation-Companion | PolyForm Noncommercial 1.0.0; not suitable for unrestricted incorporation or commercial distribution. |
| Mimir | https://github.com/mimir-foundation/mimir | Previously inspected; no recognized repository license or root LICENSE found. |
| Unverified voice-assistant search hits | Various | Search results were not resolved to unique repositories and are intentionally not imported. |

## Verification limits

- Repository identity, default branch, selected upstream HEAD SHA and root license text were checked for the linked projects where stated.
- Pins are snapshots of observed upstream default-branch heads at intake time, not endorsements or compatibility claims.
- No full transitive dependency license audit, vulnerability scan, source review, Android build, Termux execution, performance test or PC installation test has been completed.
- No upstream code was merged into ORION CORE.
- No GitHub Actions, APK build or Termux command was run.
- Before activation, review source, dependencies, permissions, network behavior, data handling, update policy and resource requirements.
