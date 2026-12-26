# External projects — pinned source references

This branch keeps upstream projects isolated from ORION's core.

## Linked repositories

These are Git submodule references pinned to upstream commits. Their source trees are NOT vendored into this repository by this commit.

| Project | Upstream | Pinned commit | License status | Handling |
|---|---|---|---|---|
| CowAgent | https://github.com/zhayujie/CowAgent | d174b6c5be77666b5433b650ad324803958062ca | MIT | Linked as submodule; compatibility review still required |
| PersonalClaw | https://github.com/PersonalClaw/PersonalClaw | 240ed3ea875452b6961424b0609a4730e8cae34a | MIT | Linked as submodule; current Python runtime compatibility remains unverified |
| OpenSarthi | https://github.com/OpenSarthi/opensarthi | 4891204d8041fbcbc5d6d87b0c15b788b168a501 | Apache-2.0 | Linked as submodule; Android/Chaquopy integration requires separate review |

## Not copied

- Mimir (https://github.com/mimir-foundation/mimir): repository metadata currently reports no recognized license; no source code is copied pending license verification.
- “voice-assistant/Mayros”: exact upstream repository has not been identified; no source code is copied.

## Important

A submodule is a pointer to an upstream repository and commit, not a self-contained copy of its files. To obtain its contents, clone this repository with submodules enabled. No upstream project is merged into ORION's application or core runtime.
