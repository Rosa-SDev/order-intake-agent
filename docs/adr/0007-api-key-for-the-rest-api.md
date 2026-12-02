# ADR-0007: Require an API key and a local caller on the REST API

- Status: Accepted, amended by [ADR-0008](0008-same-origin-approval-page.md)
- Date: 2026-12-01

## Context

Phase 4 left a hole in writing: a web page open on the owner's machine can send a `POST` without
a body to `localhost`, and `/api/reservations/{id}/confirm` needs none. Listening on loopback does
not prevent it, because the browser is on that machine too. Any other local program could do the
same. That breaks [ADR-0002](0002-human-approval-for-commitments.md), and
[ADR-0006](0006-read-only-mcp-server-on-the-local-machine.md) checks the caller only on `/mcp`.

## Options considered

1. **Only the origin check of `/mcp`.** Stops web pages, not a local program without credentials.
2. **Only a key in a header.** A page cannot send a custom header to another origin without a
   CORS preflight that nothing here grants. It depends on nobody ever enabling CORS, and after
   DNS rebinding the page is of the same origin, so only the secrecy of the key is left.
3. **Both, in one servlet filter.**
4. **Spring Security with users, or OAuth.** Gives an identity, which the audit trail lacks. It is
   a dependency and a login for one person on one machine.

## Decision

Option 3.

- Every path under `/api` needs `X-API-Key` with the value of `ORDER_INTAKE_API_KEY`. Without it,
  or with another value, the answer is `401`.
- Before the key, the request passes the same check as `/mcp`, the same bean: no `Origin` (`403`)
  and a local `Host` (`421`).
- There is no default key. Without one of at least 32 characters the application does not start,
  so a forgotten variable cannot leave the API open.
- It is a filter mapped to `/api/*`, not an interceptor, so it also answers for paths that do not
  exist and before any body is read. A test walks every endpoint of the application.
- Keys are compared in constant time and never logged.

`/mcp` does not ask for the key: it is read-only, and its clients are configured with a URL.
`/actuator/health` and `/actuator/info` stay open; they show no business data.

## Consequences

- Positive: a page cannot confirm an order, and neither can a program that only knows the port.
  No new dependency.
- Negative / trade-offs: the key says that the caller knows it, not who they are, so the audit
  trail still says `OWNER`. One key means no revoking a single caller; changing it takes a
  restart. A program running as the owner can read the variable: a key is no defence against the
  owner's own account. It travels in clear text, which loopback makes acceptable and a network
  would not. There is no limit on attempts; the length of the key is what makes guessing useless.
  A web front end on another origin would be refused and need this decision revisited.
- How we will know if this was wrong: if a second person approves orders, or the API has to be
  reached from another machine, a shared key is not enough and option 4 is.
