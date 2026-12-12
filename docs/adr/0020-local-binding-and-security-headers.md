# ADR 0020 — Enforce the single-user threat model: loopback binding and security headers

## Status

Accepted.

## Context

Investary is a personal, local, single-user app with no authentication (README: "Local, single-user only"). A review
found that the backend bound to all interfaces (`0.0.0.0:8080`), so the whole unauthenticated API — the document library,
full original emails with personal data, portfolios, research search, briefs, decisions and notebooks — plus `/actuator`
were reachable from the local network. Only credential and personal endpoints were local-only (`LocalOnlyRequestFilter`).
The documented design was not enforced by default.

Adding authentication was considered and rejected: it is a single-user local app, auth adds login/session/credential
storage with its own attack surface, and the real requirement is simply that the app is not exposed.

## Decision

- **Bind to loopback by default.** `server.address` defaults to `127.0.0.1` (`INVESTARY_SERVER_ADDRESS`). The API is not
  on the local network unless the user deliberately sets `0.0.0.0`, which the README documents as "no auth, understand
  the risk".
- **Make costly maintenance endpoints local-only.** `POST /api/v1/knowledge/reindex` joins `allocations/rescan` and the
  Gmail/automation/notes endpoints in `LocalOnlyRequestFilter`. The app calls it same-origin, so its Origin /
  `Sec-Fetch-Site` CSRF checks pass; cross-site POSTs are refused.
- **Baseline security headers on every `/api/**` response** via `common.config.SecurityHeadersFilter`:
  `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, and anti-framing (`X-Frame-Options: DENY` +
  `Content-Security-Policy: frame-ancestors 'none'`). The sanitized email HTML preview is excluded from anti-framing: it
  renders in a sandboxed iframe and sets its own CSP with `frame-ancestors 'self'`. The filter never overwrites a header
  a handler already set.
- **Actuator health only.** No discovery index, no health details, read-only access.

The existing strong controls are unchanged: SSRF defence, path-traversal-safe storage, HTML sanitizing, encrypted Gmail
tokens with PKCE, parameterized SQL, and the DNS-rebinding / CSRF checks in `LocalOnlyRequestFilter`.

## Consequences

- The app is reachable only from the machine it runs on unless reconfigured. Opening it from another device (phone, another
  PC) now needs `INVESTARY_SERVER_ADDRESS=0.0.0.0`, and still has no authentication — the user accepts that risk explicitly.
- These are defence-in-depth measures that enforce, rather than replace, the "do not expose" rule. They are not a substitute
  for authentication; adding real multi-user auth would be a separate, larger decision.

## Alternatives considered

- **Add authentication:** out of proportion for a single-user local app; more code and more attack surface. Rejected.
- **Leave binding at `0.0.0.0` and only document the risk:** keeps the no-auth API one misconfigured firewall away from
  the LAN. Rejected in favour of a safe default.
