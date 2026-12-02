# Domain Model

> Status: approved · Scope: deterministic core (phase 1), plus the messages and the audit trail
> around it (phase 3). No rule here depends on a model. See [plan](plan.md).

## Entities

| Entity | Key fields | Notes |
|--------|------------|-------|
| `Product` | `id`, `name`, `unitPrice` (COP), `active` | Discontinued flavors are deactivated, never deleted. |
| `Batch` | `id`, `product`, `bakedOn`, `quantity`, `sellableUntil`, `writtenOff` | One baked batch of 18–25 units. Units left after `sellableUntil` are written off. |
| `Customer` | `id`, `alias`, `contact` | Synthetic data only. |
| `Reservation` | `id`, `batch`, `customer`, `quantity`, `unitPriceAtReservation`, `status`, `fulfillment`, `location`, `timeWindow`, `paymentMethod`, `paymentStatus`, `createdAt` | Core aggregate. Price is frozen when the reservation is created. |
| `ReservationEvent` | `id`, `reservation`, `type`, `actor`, `status`, `paymentStatus`, `occurredAt` | Audit trail: one row per operation, with the state after it. Only inserted. Table `reservation_event`. |
| `InboundMessage` | `id`, `customer`, `text`, `externalId`, `clarifications`, `status`, `intent`, `creditRequested`, `suggestedReply`, `reviewReason`, `reservation`, `receivedAt`, `resolvedAt`, `handlingAttempts`, `lastAttemptAt` | A customer message as it was written, and what became of it. Linked to at most one reservation. `externalId` is the sender's own identifier, optional and unique. Table `inbound_message`. |

### Enumerations

- `ReservationStatus`: `DRAFT`, `CONFIRMED`, `DELIVERED`, `REJECTED`, `RELEASED`
- `Fulfillment`: `DELIVERY`, `PICKUP`
- `PaymentMethod`: `CASH`, `TRANSFER`
- `PaymentStatus`: `PENDING`, `PAID`, `CREDIT`
- `Actor`: `OWNER`, `AGENT`. The API has no authentication, so `OWNER` means "not the agent".
- `ReservationEvent.Type`: `CREATED`, `CONFIRMED`, `REJECTED`, `DELIVERED`, `RELEASED`,
  `FULFILLMENT_ARRANGED`, `PAYMENT_UPDATED`. An `AGENT` event can only be the `CREATED` of an
  unpaid draft; the database enforces it.
- `MessageStatus`: `RECEIVED`, `DRAFTED`, `AWAITING_CUSTOMER`, `ANSWERED`, `NEEDS_OWNER`
- `ReviewReason`: `NOT_AN_ORDER`, `NOT_UNDERSTOOD`, `MODEL_UNAVAILABLE`, `AGENT_DID_NOT_ACT`,
  `AGENT_HANDED_OVER`, `READINGS_DISAGREE`, `NOT_AVAILABLE`, `STILL_INCOMPLETE`, `HANDLING_FAILED`
- `Intent`: `AVAILABILITY`, `PRICE`, `PRODUCT_QUESTION`, `RESERVE`, `CHANGE`, `CANCEL`, `PICKUP`,
  `PAYMENT_NOTICE`, `LOGISTICS`, `OTHER`

## Reservation lifecycle

```mermaid
stateDiagram-v2
    [*] --> DRAFT: created (stock held)
    DRAFT --> CONFIRMED: owner approves
    DRAFT --> REJECTED: owner rejects (stock returned)
    CONFIRMED --> DELIVERED: handed over
    CONFIRMED --> RELEASED: customer cancels (stock returned)
    DELIVERED --> [*]
    REJECTED --> [*]
    RELEASED --> [*]
```

Any other transition is rejected with a domain error.

## Business rules

1. **Availability:** `available = quantity − held − delivered − writtenOff`, where `held`
   counts `DRAFT` and `CONFIRMED` reservations.
2. **No overselling:** a reservation cannot exceed `available`.
3. **Freshness:** reservations cannot be created on a batch after `sellableUntil`, or on an
   inactive product.
4. **Frozen price:** `unitPriceAtReservation` is copied from the product when the reservation
   is created; later price changes do not alter existing reservations or debts.
5. **Debt:** a customer's debt is the sum of `quantity × unitPriceAtReservation` for
   `DELIVERED` reservations with `paymentStatus = CREDIT`.
6. **Write-off:** the owner records unsold units of an expired batch; they no longer count
   as available and are reported as losses.
7. **No message is forgotten:** a message still `RECEIVED` when its last attempt started longer
   ago than a threshold is handled again. An attempt is taken with a conditional update on
   `version`, so two threads never handle the same message at once. A round has at most three
   attempts; then the message goes to the owner with `HANDLING_FAILED`. A clarification starts a
   new round. See [ADR-0009](adr/0009-recover-interrupted-messages-and-ignore-repeated-ones.md).
8. **A repeated message counts once:** a message whose `externalId` is already stored is neither
   stored nor handled again.

## REST API (draft)

| Method | Path | Purpose |
|--------|------|---------|
| `POST` / `GET` | `/api/products` | Create and list products |
| `PATCH` | `/api/products/{id}` | Change price or deactivate |
| `POST` / `GET` | `/api/batches` | Register and list batches |
| `GET` | `/api/batches/{id}/availability` | Units available now |
| `POST` | `/api/batches/{id}/write-offs` | Record unsold units |
| `POST` / `GET` | `/api/customers` | Create and list customers |
| `GET` | `/api/customers/{id}/debt` | Outstanding credit |
| `POST` / `GET` | `/api/reservations` | Create (as `DRAFT`) and list |
| `POST` | `/api/reservations/{id}/confirm` · `/reject` · `/deliver` · `/release` | State transitions |
| `PATCH` | `/api/reservations/{id}/fulfillment` | Arrange delivery or pickup, place and time |
| `PATCH` | `/api/reservations/{id}/payment` | Update payment method and status |
| `GET` | `/api/reservations/{id}/events` | Audit trail of a reservation |
| `GET` | `/api/approvals` | Drafts waiting for the owner, next to the original message |
| `POST` | `/api/messages` | Receive a customer message and handle it. With an `externalId` already stored, `200` with that message and nothing else; `409` if the customer or text differ |
| `GET` | `/api/messages` · `?open=true` · `/{id}` | List messages, the owner's inbox, one message |
| `POST` | `/api/messages/{id}/clarifications` | What the customer answered when asked |
| `POST` | `/api/messages/{id}/retry` | Handle again a message left to the owner as `MODEL_UNAVAILABLE`; `409` for any other |
| `POST` | `/api/messages/{id}/resolve` | The owner has dealt with it |

Every endpoint needs the `X-API-Key` header and a caller on this machine; otherwise `401`, `403`
or `421`. See [ADR-0007](adr/0007-api-key-for-the-rest-api.md). The only web page allowed is the
application's own: a request with an `Origin` passes only if it equals the request's own scheme and
`Host` ([ADR-0008](adr/0008-same-origin-approval-page.md)).

The approval page at `/` is static and uses only `GET /api/approvals`, `GET /api/messages?open=true`,
`GET /api/batches`, `/confirm`, `/reject`, `/retry` and `/resolve`.

## MCP tools

Served at `/mcp`, read-only and without parameters; see
[ADR-0006](adr/0006-read-only-mcp-server-on-the-local-machine.md).

| Tool | Returns |
|------|---------|
| `list_drafts_awaiting_approval` | `DRAFT` reservations next to the original message |
| `list_confirmed_orders` | `CONFIRMED` reservations not handed over yet |
| `list_open_messages` | The owner's inbox |
| `list_flavors_on_sale` | Active products, price and units that can be promised today |

## Code structure

Layered by feature: `product`, `batch`, `customer`, `reservation`, `message`, each with
`controller → service → repository`. `mcp` reads through the same services. Business rules live in services and entities, not in
controllers.

**Rejected alternatives:** hexagonal architecture and microservices. Both add structure that
this scope does not need and that would be hard to justify.

## Persistence and tests

- PostgreSQL, run locally with Docker Compose; schema managed by Flyway migrations.
- Unit tests for business rules (no database, no Spring context).
- Repository and API tests against a real PostgreSQL using Testcontainers, so tests run on
  the same database engine as the application.
