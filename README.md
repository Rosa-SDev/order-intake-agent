# Order Intake Agent

Turns free-text customer orders (e.g. WhatsApp messages) for a small cookie business into
validated draft orders that the owner approves before they are confirmed.

> Work in progress — see [`docs/plan.md`](docs/plan.md).

## Design principle

The language model only **interprets** free text. Pricing, stock checks, validation and
confirmation are deterministic code, and every agent-created order stays a draft until a
person approves it.

## Asking about pending orders from an MCP client

Start the application (Java 21 and Docker required). The key is any secret of at least 32
characters, and every request to `/api` sends it in `X-API-Key`:

```
export ORDER_INTAKE_API_KEY=$(openssl rand -hex 32)
./mvnw spring-boot:run
```

Add a server of type HTTP with the URL `http://localhost:8080/mcp` to the client. Most clients
read a configuration like this one:

```json
{ "mcpServers": { "order-intake": { "type": "http", "url": "http://localhost:8080/mcp" } } }
```

Then ask which orders are waiting for approval. The tools only read: approving is done with
`POST /api/reservations/{id}/confirm`. The server answers only to this machine and does not
ask for the key, so do not publish it to a network.

If port 5432 is taken, this uses a throwaway database instead, which starts empty:

```
./mvnw spring-boot:test-run "-Dspring-boot.run.arguments=--spring.docker.compose.enabled=false"
```

## Documentation

- [Discovery](docs/00-discovery.md)
- [Project plan](docs/plan.md)
- [Domain model](docs/domain-model.md)
- [Architecture Decision Records](docs/adr/)
