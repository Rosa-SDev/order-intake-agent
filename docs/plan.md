# Project Plan

Each phase ends with working, tested code and commits that can be explained line by line.

| Phase | Goal | Done when |
|-------|------|-----------|
| 0. Discovery & design | Understand the process before choosing technology | `00-discovery.md` complete; ADR-0001 and ADR-0002 written |
| 1. Domain & REST API (no AI) | Catalog, stock and orders with deterministic rules | **Done.** CRUD endpoints, Flyway migrations V1-V3, 278 unit + integration tests pass against PostgreSQL |
| 2. LLM extraction | Free text → structured `OrderDraft` | **Done.** Structured output validated; 36 synthetic messages evaluated, 94.4% with intent and quantity both right ([report](evaluation-report.md)) |
| 3. Agent with tools + human approval | Model calls tools; orders stay `DRAFT` until approved | **In progress.** Tools validated with Bean Validation, clarification flow, approvals with the original message and audit trail (done); one run of the agent against the real model (pending: needs an API key) |
| 4. MCP server | Expose read-only tools to MCP clients | Pending orders queryable from an MCP client |
| 5. Delivery | Make it easy to run and evaluate | Docker Compose, GitHub Actions CI, README with diagram, eval results, limitations, demo GIF |

## Planned ADRs

| ADR | Question it answers |
|-----|---------------------|
| 0001 | Where is an LLM justified in this process, and where is it not? |
| 0002 | Why do agent-created orders require human approval? |
| 0003 | Which LLM provider, and how do we keep the system provider-independent? |
| 0004 | How do we evaluate extraction quality and catch regressions? |

## Phase 1 outcome

Every business rule in [the domain model](domain-model.md) is implemented and covered by
tests, with no AI involved. Worth recording for later phases:

- Rules that one entity can decide live in the entity; rules needing the clock, another
  aggregate or the reservations live in a service. No rule lives in a controller.
- Stock holds take an optimistic lock on the batch, because inserting a reservation does
  not touch the batch row and two concurrent drafts would otherwise both pass the
  availability check.
- "Today" comes from an injected `Clock` in `America/Bogota`, never from
  `LocalDate.now()`, so the date rules stay testable.
- The API refuses any way to create a reservation that is not a `DRAFT`, which is ADR-0002
  enforced at the edge and not only inside the domain.

Carried into later phases:

- The approval audit trail (who approved what) is phase 3, together with the agent.
- The agent must not be able to set `paymentStatus = CREDIT`; the restriction belongs in
  its tool definitions, not in a prompt.
- Reactivating a discontinued flavor is not specified; `PATCH /api/products/{id}` refuses
  `active: true` rather than guessing.
- A reservation can be released or rejected while unpaid, but a `RELEASED` reservation that
  was paid in advance has no refund concept in the model; payments cannot be edited in
  terminal states, so the money has to be corrected before the transition.

## Phase 2 outcome

Free text becomes an `OrderDraft` checked against the catalog, and nothing is stored or
held. One evaluation run with `gemini-3.5-flash-lite` got 34 of 36 messages right (target
90%); [ADR-0004](adr/0004-evaluate-extraction-with-a-fixed-message-set.md) lists what that
number does not prove.

The prompt was not changed after measuring. The target was met, and tuning it to the
messages it missed would raise the score without showing that it reads new ones better.

Carried into later phases:

- A payment day can be read as the handover day ("fíame dos y el viernes te cancelo"), so
  the approval step has to show the original message next to the draft.
- The message with an instruction to the model was read as `OTHER`, so its order was
  missed. Nothing was granted, but a message that is not an order must still reach a person.

## Phase 3 outcome

Messages are stored, read and acted on with tools; drafts wait for the owner next to the
original text, and everything else reaches the inbox with a reason. All of it is tested with
a scripted model. What those tests cannot show is whether the provider accepts the tools and
how the model chooses among them, so the phase closes with a run of:

```
GEMINI_API_KEY=... ./mvnw test -Dtest=AgentEvaluationTest -Deval=true
```

One known risk for that run: the `gemini` profile asks for JSON answers on every call, which
some models refuse to combine with tools. If this one does, messages go to the owner as
`MODEL_UNAVAILABLE`, the profile has to change, and the extraction has to be measured again,
because it was measured with that setting.

Carried into later phases:

- The owner's identity: the audit trail cannot name people without a login.
- A message interrupted halfway stays `RECEIVED`. It is in the inbox, but nothing retries it.

## Design decisions made outside the original plan

Decisions taken during implementation that the plan, the domain model and the ADRs did not
anticipate. Architecture-level ones get their own ADR; the rest are listed here.

### Phase 1

- **`PATCH /api/reservations/{id}/fulfillment` was added.** The draft API table in the
  domain model has no way to record where and when the handover happens, except as optional
  fields when the reservation is created. Most messages arrive without them, and
  `deliver` refuses a reservation whose fulfillment is not arranged, so without this
  endpoint such a reservation could never be delivered through the API. It is a separate
  `PATCH` rather than extra fields on `/deliver` because the handover is agreed before it
  happens, and rather than a general `PATCH` on the reservation because quantity, price and
  status must not be editable. The domain model table now lists it.

### Phase 2

- **The model's output type is `MessageInterpretation`, as ADR-0001 names it; `OrderDraft`
  is what deterministic code builds from it.** Keeping two types makes it visible which
  values came from the model and which were checked against the catalog. An `OrderDraft`
  is not persisted and holds no stock; only a `Reservation` in `DRAFT` does.
- **No new endpoint in phase 2.** Interpretation is a service covered by tests and by the
  evaluation. The endpoint that receives messages belongs with the approval flow in phase
  3, where its response is known.
- **No chat model is configured by default.** The application and its tests start without
  an API key; the `gemini` profile turns the model on. See
  [ADR-0003](adr/0003-gemini-behind-a-provider-independent-client.md).
- **`MessageInterpretation` adds two fields to the list in ADR-0001.** `fulfillment`, because
  "llévame una" and "voy por la mía" differ in nothing else, and `creditRequested`, because
  the owner has to see that a customer asked to pay later. It records what was asked;
  `PaymentStatus` is not in the schema at all, so the model cannot grant credit.
- **Days and times stay in the customer's words.** Resolving "el jueves" to a date is a rule,
  not interpretation, and no field of a reservation needs the date yet.
- **One flavor per message.** A reservation holds units of one batch. A message asking for
  several flavors comes out without product or quantity, so a person handles it.
- **An unusable answer is an error, not an intent.** `MessageNotUnderstoodException` is kept
  apart from `InterpreterUnavailableException`, because only the second is worth retrying.
- **A flavor counts only if the catalog has it by name.** The model sees the catalog,
  discontinued flavors included, and maps the customer's wording to a name; code then looks
  that name up. No fuzzy matching: a name that is not there is an issue for a person.
- **The only flavor sold is assumed when none is named, but a quantity never is.** The
  discovery treats "me guardas 2 porfa" as missing only time and place. The shortcut is not
  taken when the quantity is missing too, because that is how an order for several flavors
  arrives.
- **`OrderDraft` does not look at stock.** Availability is decided when the reservation is
  created, under the lock phase 1 added; an earlier check could be out of date.

### Phase 3

The shape of the agent is [ADR-0005](adr/0005-agent-with-gated-tools.md). The domain model
keeps describing the deterministic core; what this phase adds around it is listed here.

- **Two tables outside the domain model.** `reservation_event` is the audit trail ADR-0002
  announced. `inbound_message` keeps each message and what became of it, which is what lets
  the owner see the original text next to a draft.
- **The audit trail says OWNER or AGENT, not who.** The API has no authentication, so there
  is no identity to record. Naming people needs a login, and with it a dependency.
- **New endpoints.** `POST /api/messages`, `GET /api/messages?open=true` (the inbox),
  `GET /api/messages/{id}`, `POST /api/messages/{id}/clarifications`,
  `POST /api/messages/{id}/resolve`, `GET /api/approvals` and
  `GET /api/reservations/{id}/events`.
- **Approving is the phase 1 `/confirm`.** A second way to confirm would be a second place to
  enforce the same rule. `GET /api/approvals` is what was missing.
- **A message closes by itself only with its draft.** Everything else waits for `/resolve`,
  and a message cannot be resolved while its draft waits, so no stock stays held unseen.
- **The agent takes the batch that expires first and can cover the whole order.** A message
  never names a batch. An order is not split, because a reservation belongs to one batch, and
  an order nothing can cover goes to the owner, who may offer fewer.
- **A clarification is sent to its message, not guessed from the conversation.** The answer is
  added to the original text and the whole is interpreted again. After two questions a person
  takes over.
- **Place and time without a way of handover are not stored on the draft.** A reservation
  records them together with the fulfillment; the owner still reads them in the message.
