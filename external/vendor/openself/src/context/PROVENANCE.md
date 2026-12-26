# Source provenance

- Upstream: https://github.com/Open-Self/Open-Self
- Pinned upstream ref: `f0650e3` (resolved source blob SHAs recorded below).
- License: MIT; original license copied to `external/vendor/openself/LICENSE`.
- Exact upstream Git blob SHAs:
  - `src/context/access-policy.js`: `52b7fa6e370cff3ef0c3d66f4ee3ac17570550f3`
  - `src/context/schema.js`: `6d82b0a71c2a28d7e79d46e056e1c92e23f117e5`
  - `LICENSE`: `6b0dfaba4c19373c084720b69a718e7572087264`
- Scope: MCP capability allow-list, memory sensitivity checks, requested budget ceilings, source-trust ceilings, and policy-denial behavior. The schema file supplies the sensitivity/trust enums and Zod validation schemas required by the policy.
- Dependencies: Node.js built-ins and `zod` (the upstream project requires Node >=22.13.0). Not a drop-in module for ORION's Python/Termux runtime.
- Status: source intake only. Review policy semantics and port/adapt with ORION-specific tests before use. No runtime wiring or ORION tests performed.
