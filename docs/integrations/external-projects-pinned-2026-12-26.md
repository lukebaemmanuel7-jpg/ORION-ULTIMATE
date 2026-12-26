# External project intake and verification — 2026-12-26

This branch isolates upstream repositories from ORION core. Git submodules pin upstream commits; they are references, not vendored source copies. Clone with `git clone --recurse-submodules` to materialize the linked working trees.

## Pinned repositories

| Project | Upstream | Pinned commit | License | Verification / disposition |
|---|---|---|---|---|
| CowAgent | https://github.com/zhayujie/CowAgent | d174b6c5be77666b5433b650ad324803958062ca | MIT | Public repo metadata confirms MIT. Android/Termux runtime compatibility not yet tested. |
| PersonalClaw | https://github.com/PersonalClaw/PersonalClaw | 240ed3ea875452b6961424b0609a4730e8cae34a | MIT | Public repo metadata confirms MIT. Upstream documents Python 3.12–3.13; this environment's Python 3.14.10 is outside that range. |
| OpenSarthi | https://github.com/OpenSarthi/opensarthi | 4891204d8041fbcbc5d6d87b0c15b788b168a501 | Apache-2.0 | Public repo metadata confirms Apache-2.0. Android app uses Capacitor + Chaquopy; Termux compatibility is not established. |
| Mayros | https://github.com/ApiliumCode/mayros | 70bca5868ecde3f7ad516f22882cb665b6e88d3b | MIT | Exact project identified; public repo metadata confirms MIT. Upstream requires Node.js 22+; Android/Termux compatibility still needs testing. |

## Quarantined / not copied

- Mimir: https://github.com/mimir-foundation/mimir, pinned upstream HEAD observed as `8cf47552c51ccbc27de3a87d20e73554338d5784`. Repository metadata does not declare a recognized license and no LICENSE file was found at the repository root. No source is copied or linked until licensing is clarified.
- No other project named “voice-assistant” was identified beyond Mayros in the available context.

## Verification limits

- This commit verifies repository identity, upstream branch commit IDs, and license metadata for the four linked projects.
- It does not claim that upstream source trees have been copied into ORION's Git object database: the submodule entries only pin upstream commits.
- No Android/Termux installation, runtime execution, dependency build, or security audit was performed.
- No upstream project has been merged into ORION core. No GitHub Actions or APK build was launched.
