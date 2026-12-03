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

### Second set: more messages, three runs, a local model

114 synthetic messages written by a language model of another family than the evaluated ones, in three
styles, labelled before any run; 16 whose label is open to argument are reported apart
([ADR-0010](docs/adr/0010-evaluate-with-more-messages-repeated-runs-and-a-second-model.md)). Each model
ran three times, on 2026-12-02. Intent and quantity both right, over the other 98:

| Model | Mean of 3 runs | Range | 95% Wilson interval | 90% target |
|---|---|---|---|---|
| `gemini-3.5-flash-lite` | **98.0%** | 96.9% – 99.0% | 92.9% – 99.4% | met in 3 of 3 runs |
| `qwen2.5:7b` through Ollama, on a laptop RTX 3050 6 GB | **81.6%** | 81.6% – 81.6% | 72.8% – 88.1% | not met |

| Style | Messages | `gemini-3.5-flash-lite` | `qwen2.5:7b` |
|---|---|---|---|
| C1, abbreviated | 33 | 97.0% | 78.8% |
| C2, polite and full | 33 | 99.0% | 90.9% |
| C3, emojis and stretched letters | 32 | 97.9% | 75.0% |

The gap between the models, 16 messages, is far larger than the spread between runs of either, 2
messages. A fifth of the set was labelled again blind: 18 of 23 intents agree, kappa 0.70. In the agent
evaluation the two readings of an order differed twice with `qwen2.5:7b`, so the second call stays
([ADR-0005](docs/adr/0005-agent-with-gated-tools.md)). The [extraction](docs/evaluation-report-v2.md)
and [agent](docs/agent-evaluation-report-v2.md) reports list every answer that changed or was wrong.
Each run is its own command, and the reports are written from the saved runs:

```
./mvnw test -Dtest=ExtractionRunV2Test -Deval=true -Deval.set=v2 -Deval.run=1 -Deval.profile=gemini
./mvnw test -Dtest=WriteExtractionReportV2Test,WriteAgentReportV2Test -Deval.report=v2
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
