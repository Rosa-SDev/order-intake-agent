# Order Intake Agent

Turns free-text customer orders (e.g. WhatsApp messages) for a small cookie business into
validated draft orders that the owner approves before they are confirmed.

> Work in progress — see [`docs/plan.md`](docs/plan.md).

## Design principle

The language model only **interprets** free text. Pricing, stock checks, validation and
confirmation are deterministic code, and every agent-created order stays a draft until a
person approves it.

## Documentation

- [Discovery](docs/00-discovery.md)
- [Project plan](docs/plan.md)
- [Domain model](docs/domain-model.md)
- [Architecture Decision Records](docs/adr/)
