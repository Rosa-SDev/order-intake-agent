# ADR-0008: Serve a same-origin approval page on this machine

- Status: Accepted
- Date: 2026-12-02
- Amends: [ADR-0007](0007-api-key-for-the-rest-api.md)

## Context

[ADR-0002](0002-human-approval-for-commitments.md) makes the owner the only one who can confirm an
order, but the owner has nowhere to do it except `curl`. The discovery names scattered records as a
pain point: there is no single view of what waits for approval and what reached the inbox. The API
already has that view (`GET /api/approvals`, `GET /api/messages`), for programs only.

A page cannot use the API as it stands. [ADR-0007](0007-api-key-for-the-rest-api.md) refuses every
request that carries an `Origin`, and a browser sends one with every `POST`, including from a page of
this same application. ADR-0007 says so: a web front end needs that decision revisited.

The page would also show text written by customers. A message is untrusted input, like the message
that ordered the model to confirm everything in phase 4. On a page that can approve orders, a message
that runs as script could confirm them.

## Options considered

1. **No page.** Nothing changes, and the human step of the design stays invisible.
2. **Server-rendered pages (Thymeleaf) with a session and a CSRF token.** Forms instead of `fetch`.
   It adds a dependency, and a session is a second way to be the owner next to the key.
3. **A static page served by the application, calling `/api` with `fetch` and the key.** No new
   dependency and no new way to authenticate. The filter has to accept the application's own origin.
4. **A separate front end (React or similar) and Spring Security with users.** Gives the owner an
   identity, but brings a build, a login and CORS for one person on one machine.

## Decision

Option 3.

- One static page under `src/main/resources/static/`, outside `/api`, with no data in it. It lists
  the drafts waiting for approval next to the original message, and the inbox. It can confirm or
  reject a draft and resolve a message. Everything else stays in the API.
- The owner types the key once per tab. It is kept in `sessionStorage` and sent as `X-API-Key`; it is never
  put in a URL or a cookie.
- `/api` accepts an `Origin` only when it equals the request's own scheme and `Host`, and the `Host`
  is still checked to be local. Without `Origin`, nothing changes. `/mcp` keeps its own validator,
  which refuses every origin; the two stop sharing one bean.
- Text from customers reaches the page only through `textContent`. No `innerHTML`, no templates that
  build HTML from strings.
- The page and its script are served with `Content-Security-Policy: default-src 'self';
  frame-ancestors 'none'; base-uri 'none'; form-action 'none'` and no inline script, so an injected
  tag cannot run and the page cannot be framed to trick a click on "approve". `base-uri` and
  `form-action` do not fall back to `default-src`: without them an injected `<base>` could redirect
  the page's relative URLs and an injected `<form>` could send data elsewhere. `form-action` is
  `'none'` because the page sends no form natively; its one form is handled by script.

## Consequences

- Positive: the owner approves from a page that shows the original message next to the draft, which
  is what phase 2 asked of the approval step. No new dependency, and the key is still the only way
  to write.
- Negative / trade-offs: the key now lives in a browser tab, where a script running on the page could
  read it; the policy and `textContent` are what keep a script from running there. A page from
  another origin still cannot write: it needs the key in a custom header, and nothing grants the
  preflight. Still one person on one machine, with no identity in the audit trail. The page is not
  reachable from a phone.
- How we will know if this was wrong: if the owner needs to approve from her phone, the page has to be
  published, and then TLS, a login and option 4 are needed. If a test with a message containing HTML
  or script ever shows it rendered as markup, the rule on `textContent` is not being kept.
