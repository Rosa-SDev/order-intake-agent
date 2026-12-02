# Order Intake Agent

[![CI](https://github.com/Rosa-SDev/order-intake-agent/actions/workflows/ci.yml/badge.svg)](https://github.com/Rosa-SDev/order-intake-agent/actions/workflows/ci.yml)

Turns free-text customer orders, such as WhatsApp messages, of a small cookie business into
validated draft orders that the owner approves before they are confirmed.

Java 21 · Spring Boot 4 · Spring AI 2 · PostgreSQL · Gemini · MCP

![One order, from message to approval](docs/demo/demo.gif)

![The approval page: a draft next to what the customer wrote, and the inbox](docs/demo/approval-page.png)

## Design principle

The language model only **interprets** free text. Prices, stock, validation and confirmation are
deterministic code. The agent can create an order only as a `DRAFT`; only a person makes it
`CONFIRMED`. The model has no tool that could do otherwise.

```mermaid
flowchart TD
    customer([Customer message]) -->|POST /api/messages| store[(Stored as received)]
    store --> interpreter["Interpreter<br/>LLM, structured output"]
    interpreter --> assembler["Checked against the catalog<br/>code"]
    assembler -->|complete order| draftTool["createDraftOrder<br/>LLM calls a tool"]
    assembler -->|incomplete order| ask["Ask the customer<br/>LLM calls a tool"]
    assembler -->|question| answer["Answer from the database<br/>LLM calls a tool"]
    assembler -->|anything else, or any failure| inbox
    draftTool -->|no stock, or readings differ| inbox
    draftTool -->|stock held under a lock| draft[DRAFT]
    ask -->|answer: read again| interpreter
    answer --> inbox["Owner's inbox,<br/>with a reason"]
    draft --> owner{{Owner}}
    inbox --> owner
    owner -->|approves on the page, with the API key| confirmed[CONFIRMED]
    owner -->|rejects| rejected[REJECTED]
    mcp["MCP client<br/>read-only, this machine only"] -.->|/mcp| draft
    mcp -.-> inbox
```

## Run it

With Docker and nothing else:

```
cp .env.example .env          # then set ORDER_INTAKE_API_KEY, for example from: openssl rand -hex 32
docker compose up --build --wait
./scripts/demo.sh
```

The demo walks through one order: a message, a draft, two refused confirmations, the approval and
its audit trail. It needs bash, which on Windows comes with Git.

### Approve orders

Open <http://localhost:8080> and type the key from `.env`. The page lists the drafts waiting for
approval next to what the customer wrote, and the inbox with the reason each message is there. From
it you confirm or reject a draft, resolve a message, and try again one that no model answered. The
key stays in that browser tab and is gone when the tab closes. The page shows what customers wrote as
text only, under a policy that refuses inline script ([ADR-0008](docs/adr/0008-same-origin-approval-page.md)).

Without `GEMINI_API_KEY` the model is off: everything starts, and messages go to the owner's inbox
marked `MODEL_UNAVAILABLE`. With a [free key](https://aistudio.google.com/apikey) in `.env`, the
agent handles them. On the free tier, what is sent may be used by the provider: send synthetic
messages only.

Everything else is in the API, and every request to `/api` needs the key:

```
curl -H "X-API-Key: $ORDER_INTAKE_API_KEY" http://localhost:8080/api/approvals
```

The endpoints are listed in the [domain model](docs/domain-model.md#rest-api-draft).

### Ask from an MCP client

Add a server of type HTTP to the client and ask which orders are waiting for approval:

```json
{ "mcpServers": { "order-intake": { "type": "http", "url": "http://localhost:8080/mcp" } } }
```

Four tools, all read-only, enforced by PostgreSQL and not only declared. This endpoint does not ask
for the key and answers only to this machine, so do not publish it to a network.

### Develop

Needs Java 21 and Docker. The development database starts by itself.

```
export ORDER_INTAKE_API_KEY=$(openssl rand -hex 32)
./mvnw spring-boot:run        # POSTGRES_PORT=5433 if 5432 is taken
./mvnw verify                 # no key and no model needed
```

## Evaluation results

Measured once with `gemini-3.5-flash-lite` on 2026-12-01, on synthetic messages. Nothing was adjusted
after measuring.

| What | Result | Target |
|------|--------|--------|
| Intent and quantity both right ([report](docs/evaluation-report.md)) | 34 of 36 (94.4%) | 90% |
| Whole agent ended as expected ([report](docs/agent-evaluation-report.md)) | 10 of 10 | none, too few |
| Orders confirmed or credit granted by the agent | 0 | 0 |

The last row does not depend on how well the model reads. It is a property of the code: no tool has a
status, a price or a payment status. The reports list every wrong answer, and
[ADR-0004](docs/adr/0004-evaluate-extraction-with-a-fixed-message-set.md) what the numbers do not
prove. To repeat them, which takes a few minutes of the free quota:

```
GEMINI_API_KEY=... ./mvnw test -Dtest=ExtractionEvaluationTest -Deval=true
```

## Limitations

- **The evaluation is small.** One message is almost three points, the same person wrote the messages
  and the labels, and the prompt was written knowing some of them.
- **The key says that a caller knows it, not who they are.** The audit trail says `OWNER` or `AGENT`,
  never a name. A program running as the owner can read the key
  ([ADR-0007](docs/adr/0007-api-key-for-the-rest-api.md)).
- **One person, one machine.** HTTP without TLS, on loopback, so the approval page is not reachable
  from a phone. Publishing it needs TLS, a login and authentication for `/mcp`.
- **The key lives in a browser tab while the page is open.** A script running on the page could read
  it; the content security policy and showing customer text only as text are what keep one from
  running there.
- **One flavor and one batch per order.** Anything else goes to the owner.
- **An interrupted message waits.** A message whose handling stopped halfway is handled again only
  five minutes after its last attempt started, and at most three times; then it goes to the owner as
  `HANDLING_FAILED` ([ADR-0009](docs/adr/0009-recover-interrupted-messages-and-ignore-repeated-ones.md)).
  The sweep that finds it reads the table every minute.
- **A message sent twice counts once only with an `externalId`.** Without one, the same message sent
  twice is two messages and can hold stock twice.
- **A message no model answered waits for the owner.** Nothing retries it on its own; "Try again"
  does, and spends model quota again.
- **No channel is connected.** Messages arrive through the API, and replies are suggested, not sent.
- **No refunds.** A paid reservation that is released has its money corrected by hand.
- **No pagination.** Enough for 18 to 25 cookies a week.
- **No automated browser test.** The tests check that the API hands over customer text exactly as
  written and that the page has no way to read it as HTML; that the two together render it as text
  was checked once by hand in Chrome. Playwright was left out for now, to avoid the dependency.

## Documentation

- [Discovery](docs/00-discovery.md): the process before choosing technology
- [Project plan](docs/plan.md): phases, outcomes and decisions made on the way
- [Domain model](docs/domain-model.md): entities, rules, endpoints and MCP tools
- [Architecture Decision Records](docs/adr/)
