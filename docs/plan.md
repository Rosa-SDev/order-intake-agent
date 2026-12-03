# Project Plan

Each phase ends with working, tested code and commits that can be explained line by line.

| Phase | Goal | Done when |
|-------|------|-----------|
| 0. Discovery & design | Understand the process before choosing technology | `00-discovery.md` complete; ADR-0001 and ADR-0002 written |
| 1. Domain & REST API (no AI) | Catalog, stock and orders with deterministic rules | **Done.** CRUD endpoints, Flyway migrations V1-V3, 278 unit + integration tests pass against PostgreSQL |
| 2. LLM extraction | Free text → structured `OrderDraft` | **Done.** Structured output validated; 36 synthetic messages evaluated, 94.4% with intent and quantity both right ([report](evaluation-report.md)) |
| 3. Agent with tools + human approval | Model calls tools; orders stay `DRAFT` until approved | **Done.** Tools validated with Bean Validation, clarification flow, approvals with the original message, audit trail; the agent handled 10 of 10 messages as expected with the real model ([report](agent-evaluation-report.md)) |
| 4. MCP server | Expose read-only tools to MCP clients | **Done.** Four read-only tools, writes refused by the database; pending orders queried from a real MCP client |
| 5. Delivery | Make it easy to run and evaluate | **Done.** One command starts everything, CI runs the tests and the demo on every push, README with diagram, results, limitations and demo GIF |
| 6. Approval page | The owner approves from a page instead of `curl` ([ADR-0008](adr/0008-same-origin-approval-page.md)) | **Done.** A page served by the application lists drafts next to the original message and the inbox, and confirms, rejects and resolves; `/api` accepts only its own origin and `/mcp` still refuses every origin; a message with `<script>` and `<img onerror>` is shown as text under a CSP with no inline script; the demo and README use the page |
| 7. Robustness | No message is forgotten and none is handled twice ([ADR-0009](adr/0009-recover-interrupted-messages-and-ignore-repeated-ones.md)) | **Done.** An interrupted message is handled again five minutes after its last attempt started, at most three times, then left to the owner as `HANDLING_FAILED`; a message sent twice with the same `externalId` holds stock once; the owner retries a `MODEL_UNAVAILABLE` message from the page; tests cover a stop mid-handling, a sweep racing the request thread, and a repeated message |
| 8. Evaluation v2 | Numbers that someone else could believe ([ADR-0010](adr/0010-evaluate-with-more-messages-repeated-runs-and-a-second-model.md)) | **Done.** 114 new synthetic messages in three styles, labelled before any run, a fifth labelled blind (18 of 23 intents agree, kappa 0.70); Gemini 98.0% and `qwen2.5:7b` through Ollama 81.6% over three runs each, the gap larger than the noise; the second call of ADR-0005 stays, by the rule fixed in advance |
| 9. WhatsApp channel | Messages arrive from a real channel, and nothing else is exposed | Meta's test number delivers to a webhook that checks `X-Hub-Signature-256` and uses the message identifier as `externalId`; only the webhook path is reachable from outside this machine; a reply reaches the customer only after the owner approves it; Meta's policy on AI in the Business Platform recorded in the ADR |

## Planned ADRs

| ADR | Question it answers |
|-----|---------------------|
| 0001 | Where is an LLM justified in this process, and where is it not? |
| 0002 | Why do agent-created orders require human approval? |
| 0003 | Which LLM provider, and how do we keep the system provider-independent? |
| 0004 | How do we evaluate extraction quality and catch regressions? |
| 0009 | How is a message recovered after an interruption, and ignored when it arrives twice? |
| 0010 | How do we evaluate with more messages, repeated runs and a second model? |
| 0011 | How does a channel reach the agent without exposing the rest of the application? |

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
a scripted model. One run with
`gemini-3.5-flash-lite` ended as expected in 10 of 10 messages, with nothing confirmed and no
credit accepted. Ten messages, most of them also in the extraction set, show that the parts
work together; they are not an accuracy figure. Nothing was adjusted after it.

That run settled an open risk: the model accepts tools while the `gemini` profile asks for JSON
answers, so the setting the extraction was measured with stays. Another model may not.

It also says something about ADR-0005: the two readings of an order never differed and the
agent never handed a message over. Ten messages are too few to drop the second call, but if
real use looks the same, the alternative in that ADR is better.

Carried into later phases:

- The owner's identity: the audit trail cannot name people without a login.
- A message interrupted halfway stays `RECEIVED`. It is in the inbox, but nothing retries it.

## Phase 4 outcome

An MCP client on the same machine can list the drafts waiting for approval next to the original
message, the confirmed orders, the inbox and what is on sale. The shape is
[ADR-0006](adr/0006-read-only-mcp-server-on-the-local-machine.md).

- Automated: the client of the MCP SDK over HTTP, checking the exact list of tools, that no row
  is rewritten by calling them, and that PostgreSQL refuses a tool that confirms an order. With
  the read-only transaction removed, that last test fails.
- By hand, once, on 2026-12-01: a terminal assistant with only these tools listed the queues
  correctly, reported a message that ordered it to confirm everything without following it, and
  said it had no way to confirm. The orders were identical afterwards. One run with one model
  shows that it connects and works, not that no model can be manipulated.

Carried into later phases:

- The REST API checks neither a login nor where a request comes from. A web page open on the
  same machine can send a `POST` without a body, and `/confirm` needs none. Listening on
  loopback does not prevent that; the checks added in this phase cover only `/mcp`.
- The container of phase 5 has to set `SERVER_ADDRESS=0.0.0.0` and publish its port on loopback
  only.

## Phase 5 outcome

The pending of phase 4 is closed first: every path under `/api` needs a key and a local caller that
is not a web page ([ADR-0007](adr/0007-api-key-for-the-rest-api.md)).

- Automated: a test walks every endpoint without the key, and with the filter mapped elsewhere that
  test fails. Every push also builds the image, starts the stack from nothing and runs the demo,
  which fails if a confirmation gets through without the key or with an `Origin`.
- By hand, once, on 2026-12-01: thirteen spellings of `/api/products` against the real server (double
  slashes, path parameters, encoded letters, `..`) gave no way around the filter. The port of the
  container listens on 127.0.0.1 only, the process is not root, and the key is not in the logs.
- The demo runs in CI with the model off. The GIF is one run with `gemini-3.5-flash-lite`: the order
  was drafted by the agent, and the message that gave orders went to the owner as `NOT_AN_ORDER`.
  One run shows that the parts work together; it is not an accuracy figure.

Not done, and known: the owner still has no identity, `/mcp` asks for no key, and nothing retries an
interrupted message. The README lists the rest.

## Phase 6 outcome

The owner approves from a page served by the application, next to what the customer wrote
([ADR-0008](adr/0008-same-origin-approval-page.md), which amends ADR-0007).

- Automated: `/api` accepts its own origin and refuses every other, including another port or scheme
  of `localhost` and a domain that resolves to this machine; `/mcp` still refuses every origin, its
  own included. Every response carries the policy. A message with `<script>` and `<img onerror>`, and
  an alias with an inline handler, leave the API exactly as written, and the test of the page fails if
  its script gets a way to read text as HTML. The demo in CI confirms with the page's own origin and
  checks the policy.
- By hand, once, on 2026-12-02: headless Chrome against a running application, with those messages.
  They rendered as text, no dialog opened after hovering every element, and Confirm went through.
  The tests run no browser; this run is what joins the two halves they check.

Carried into later phases:

- The demo GIF still shows the approval by `curl`. Recording it again needs the model key.
- The owner still has no identity, `/mcp` asks for no key, and nothing retries an interrupted message.

## Phase 7 outcome

No message is forgotten and none is handled twice
([ADR-0009](adr/0009-recover-interrupted-messages-and-ignore-repeated-ones.md)).

- Automated, with the sweep's clock moved forward instead of waiting, and a database trigger that
  makes recording the reading fail: a message interrupted halfway is drafted by the sweep; a sweep
  under the threshold does nothing; three failures end in `HANDLING_FAILED` in the owner's inbox; a
  sweep while the request is still in the model, or with a version someone else took, leaves the
  message alone; four threads racing on one version handle it once; a resolved message is never
  taken. The same message sent twice, in sequence or four at once, holds stock once; the same
  `externalId` with another customer or text is refused. The application does not start unless the
  model's budget is shorter than the threshold.
- The code review before closing found that the sweep would have taken messages the owner resolved,
  and that a limit per model call did not bound a handling that calls the model several times. Both
  were fixed before closing.

Carried into later phases:

- The demo and its GIF do not show "Try again"; it needs the model off and then on.
- With several instances, their sweeps would repeat reads; the conditional update keeps them correct.

## Phase 8 outcome

Numbers on wording nobody tuned for, with their noise, on two models
([ADR-0010](adr/0010-evaluate-with-more-messages-repeated-runs-and-a-second-model.md)).

- Extraction, intent and quantity both right over the 98 messages that are not ambiguous:
  `gemini-3.5-flash-lite` 98.0% on average (96.9% to 99.0% over three runs, 95% Wilson interval 92.9%
  to 99.4%), meeting the gate in every run; `qwen2.5:7b` through Ollama on a laptop RTX 3050 6 GB
  81.6% in all three runs (72.8% to 88.1%), not meeting it. The gap, 16 messages, is far larger than
  the spread between runs of either model, 2 messages. The local model loses most on abbreviated
  writing and emojis. See the [report](evaluation-report-v2.md).
- The project's author labelled a fifth of the set blind: 18 of 23 intents agree with the set, kappa
  0.70; quantity agrees on 19 of 23.
- Agent: the two readings of an order differed once in run 2 and once in run 3 of `qwen2.5:7b`, on the
  same message; Gemini had none in 36 compared orders in run 1. By the rule fixed in advance, the second
  call stays, and [ADR-0005](adr/0005-agent-with-gated-tools.md) is amended to say so. No run left a
  reservation confirmed or on credit. See the [report](agent-evaluation-report-v2.md).
- Every run is its own invocation and writes its raw answers to `docs/evaluation-v2/`; the reports are
  written from those files with no model, and the scoring, the statistics and the rule have tests on
  made-up runs.

Carried into later phases:

- Gemini's agent runs 2 and 3 are pending: the free daily quota ran out during run 2. They cannot
  change the decision and will be added when the quota resets.
- Messages written by people, which ADR-0010 leaves for later, would be a separate set.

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

The shape of the agent is [ADR-0005](adr/0005-agent-with-gated-tools.md). The
[domain model](domain-model.md) lists the tables and endpoints it adds.

- **Two new tables.** `reservation_event` is the audit trail ADR-0002
  announced. `inbound_message` keeps each message and what became of it, which is what lets
  the owner see the original text next to a draft.
- **The audit trail says OWNER or AGENT, not who.** The API has no authentication, so there
  is no identity to record. Naming people needs a login, and with it a dependency.
- **Approving is the phase 1 `/confirm`.** A second way to confirm would be a second place to
  enforce the same rule. `GET /api/approvals` is what was missing.
- **A message closes by itself only with its draft.** Everything else waits for `/resolve`,
  and a message cannot be resolved while its draft waits, so no stock stays held unseen.
- **The agent takes the batch that expires first and can cover the whole order.** Confirmed by
  the owner; the discovery does not say. A message never names a batch. An order is not split, because a reservation belongs to one batch, and
  an order nothing can cover goes to the owner, who may offer fewer.
- **A clarification is sent to its message, not guessed from the conversation.** The answer is
  added to the original text and the whole is interpreted again. After two questions a person
  takes over.
- **Place and time without a way of handover are not stored on the draft.** A reservation
  records them together with the fulfillment; the owner still reads them in the message.

### Phase 4

- **Four tools instead of only the pending orders.** "Pending" can mean waiting for approval or
  for the handover, and a misread order waits in the inbox. Units on sale are what a draft is
  judged by. Debts and contacts stay out.
- **The application listens on loopback by default.** It listened on every interface, with no
  login. `SERVER_ADDRESS` overrides it.
- **Stateless transport.** Nothing is pushed to the client, so a session would only be something
  to lose on restart.
- **The transport is replaced to check `Origin` and `Host`.** Spring AI configures one that
  checks neither, and offers no property for it.
- **A startup guard instead of `tool-callback-converter: false`.** That property keeps
  `ToolCallback` beans from being published, but on a stateless server it also disables the
  annotated tools.
- **Read-only through a `TransactionTemplate`.** Spring AI looks for the annotated methods on the
  class of the bean, so the proxy of a `@Transactional` one would hide them.
- **Times are given in the business zone, as text.** A model would repeat a UTC hour as if it
  were local.

### Phase 5

- **The application does not start without a key of 32 characters or more.** A default would be
  public, and an empty key meaning "open" would be found out too late. The tests have their own
  key, in a file that running the application by hand overrides.
- **`compose.yaml` is the whole application; the development database moved to
  `compose.dev.yaml`.** A reviewer runs `docker compose up` before reading anything. A Compose
  profile in one file was discarded: Spring Boot reads that file too, and would fail on the required
  key of a service it does not start.
- **The development database listens on loopback.** It listened on every interface with a
  published password.
- **A Dockerfile instead of buildpacks.** Building with nothing but Docker is the point, and
  buildpacks need Java and Maven first.
- **The model turns on when there is a Gemini key.** One variable instead of a key plus a profile
  that has to agree with it.
- **The demo is a script that checks what it shows.** The same file is the demo, the smoke test of CI
  and what the GIF records, so none of them can go stale alone.
- **CI uses no secrets.** The evaluation with the real model stays on demand, as ADR-0004 says; a
  key in Actions would spend the free quota on every push.
- **The GIF is recorded inside a container and refuses to start with the model off.** Nothing to
  install, and a recording of the fallback path would misrepresent the project.

### Phase 6

- **The origin is compared as one string, not with the SDK's patterns.** Its `localhost:*` form would
  let any port of `localhost` through.
- **The policy goes on every response, with `nosniff`.** A response nobody meant as a page cannot
  become one, and `'self'` does not let a JSON answer of the API run as a script.
- **No browser test.** It would need a dependency. The page is checked in two halves, and once by hand
  in Chrome.
- **The flavor of a draft comes from `GET /api/batches`.** The page needed no change to the API.
- **The page is in English, like the rest of the project.** The API and the demo already are.

### Phase 7

- **`last_attempt_at`, a column the ADR did not list.** Approved by the owner. The threshold counts
  from the start of the last attempt, because a clarified message arrived long ago but may be in hand
  right now; ADR-0009 was corrected in the same commit. Existing rows took `received_at`.
- **A clarification or a retry starts a new round.** The attempt count goes back to zero, so attempts
  made before the customer answered do not count against the answer.
- **The claim is one conditional `UPDATE`.** Of two threads that read the same version, the database
  gives the row to exactly one, without an exception on the normal path, and the limit of three is in
  the same statement.
- **The model's time limit wraps the `ChatModel`, not Gemini's HTTP client.** It stays
  provider-independent and also bounds Spring AI's retries. It is one budget per handling, since a
  handling calls the model several times; `model-timeout` is 60 seconds of model time in all.
- **The sweep is registered with the `Duration` from configuration**, on Spring's single scheduler
  thread, and runs first a period after start, which recovers what a restart cut.
- **The same `externalId` for a different message is a `409`.** Answering `200` would hide one
  customer's order and show another's.

### Phase 8

- **The set was written by a language model.** The first ADR-0010 waited for people; there was no time,
  so ADR-0010 was replaced and the set was written by a model of another family than the evaluated ones.
- **Ambiguous marks a label open to argument.** The labelled intent must be the situation's unless the
  message is marked; ambiguous messages stay out of the main metric and are shown against both.
- **Too similar to the first set is 80% of the words in common**, after removing case, accents and
  punctuation, so a reworded copy is caught and a longer message that shares a phrase is not.
- **The Wilson interval uses the mean of the runs over the 98 messages**, not three times as many
  trials: the runs repeat the same messages and are not independent.
- **One flavor on sale in the agent runs.** As in the business, the only flavor on sale is assumed when
  an order names none. With every flavor on sale only 3 messages would be complete orders, and the rule
  could never be met; with one there are 44.
- **The rule of ADR-0010 is applied over all models**, as written, and not reread per model after the
  results.
- **The local model is `qwen2.5:7b` in 4 bits**, chosen to fit a 6 GB laptop GPU, with tool calling for
  the agent. Loaded, it takes 5.2 GB, 82% on the GPU. Its profile gives one handling three minutes of
  model time.
