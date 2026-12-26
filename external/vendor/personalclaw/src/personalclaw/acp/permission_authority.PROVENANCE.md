# Source provenance

- Upstream: https://github.com/PersonalClaw/PersonalClaw/blob/240ed3ea875452b6961424b0609a4730e8cae34a/src/personalclaw/acp/permission_authority.py
- Upstream commit: `240ed3ea875452b6961424b0609a4730e8cae34a`
- Upstream Git blob SHA: `3e9a0cdcfe1aa12dedb437570e836a9ba2acfee8`
- License: MIT; see the vendor-root `LICENSE` file.
- Intake: copied byte-for-byte; no ORION runtime integration or adaptation.
- Scope: ACP host-side permission mode sanitization, tool-call screening and explicit reporting of provider operations the host cannot gate.
- Status: source intake only; ACP-specific; not yet covered by ORION tests or approved for runtime use. Review its 606-line behavior and upstream tests before adapting it to ORION's permission model.
