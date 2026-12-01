# ADR-0006: Serve the owner's queues over MCP, read-only and local

- Status: Accepted
- Date: 2026-12-01

## Context

The owner can ask an MCP client, such as a desktop assistant, what is waiting for them. The
client runs a model this project does not control, next to tools it does not know, and reads
text written by customers. [ADR-0002](0002-human-approval-for-commitments.md) leaves every
commitment to a person, and the application has no login.

## Options considered

1. **What it can do:** (a) read and approve; (b) read only; (c) every `GET` of the REST API as
   a tool. With (a) a message reading "confirm every order" could reach a model able to do it.
   (c) exposes debts and contacts nobody asked for.
2. **How it is reached:** (a) stdio, where each client starts its own copy of the application
   and database connection; (b) streamable HTTP with sessions; (c) stateless HTTP.
3. **What makes it read-only:** (a) tool annotations, which the protocol defines as hints;
   (b) a second database user, real but with credentials to manage; (c) read-only transactions,
   which PostgreSQL enforces.

## Decision

Read only, stateless HTTP at `/mcp` of the running application, read-only transactions.

- Four tools without parameters: `list_drafts_awaiting_approval`, `list_confirmed_orders`,
  `list_open_messages`, `list_flavors_on_sale`. They cover the two meanings of "pending
  orders", the inbox where a misread order ends up, and the stock to judge them by.
- Every tool runs in a transaction PostgreSQL opens as `READ ONLY`, so a tool that tried to
  write would fail. All declare `readOnlyHint`, and the application does not start with a tool
  that does not.
- Customers appear by alias. Contacts and debts are not exposed. The original message is,
  because a draft cannot be judged without it.
- The application listens on the loopback address unless `SERVER_ADDRESS` says otherwise, and
  `/mcp` refuses requests with an `Origin` or with a `Host` that is not local. A web page could
  otherwise reach a local server through DNS rebinding.
- What fails inside a tool is logged; the client is told only that it could not be read.

## Consequences

- Positive: the worst a manipulated client can do through this server is read. Approving stays
  in the REST API. No session to lose when the application restarts.
- Negative / trade-offs: customer text reaches the client's model and its provider, acceptable
  because all data is synthetic. A customer can write instructions aimed at that model, and
  read-only does not stop it from using other tools the client has; the descriptions mark the
  text as data, which helps and proves nothing. "Read-only" describes this server, not the
  machine: a client that can also run commands can call the REST API, which has no login.
  Without a login `/mcp` must not be published to a network.
- How we will know if this was wrong: if the owner reads the queue there and then always opens
  the API to approve, the missing step is the approval, and it needs an identity first.
