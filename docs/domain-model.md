# Domain Model (Phase 1)

> Status: approved · Scope: deterministic core, no AI. See [plan](plan.md).

## Entities

| Entity | Key fields | Notes |
|--------|------------|-------|
| `Product` | `id`, `name`, `unitPrice` (COP), `active` | Discontinued flavors are deactivated, never deleted. |
| `Batch` | `id`, `product`, `bakedOn`, `quantity`, `sellableUntil`, `writtenOff` | One baked batch of 18–25 units. Units left after `sellableUntil` are written off. |
| `Customer` | `id`, `alias`, `contact` | Synthetic data only. |
| `Reservation` | `id`, `batch`, `customer`, `quantity`, `unitPriceAtReservation`, `status`, `fulfillment`, `location`, `timeWindow`, `paymentMethod`, `paymentStatus`, `createdAt` | Core aggregate. Price is frozen when the reservation is created. |

### Enumerations

- `ReservationStatus`: `DRAFT`, `CONFIRMED`, `DELIVERED`, `REJECTED`, `RELEASED`
- `Fulfillment`: `DELIVERY`, `PICKUP`
- `PaymentMethod`: `CASH`, `TRANSFER`
- `PaymentStatus`: `PENDING`, `PAID`, `CREDIT`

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

## Code structure

Layered by feature: `product`, `batch`, `customer`, `reservation`, each with
`controller → service → repository`. Business rules live in services and entities, not in
controllers.

**Rejected alternatives:** hexagonal architecture and microservices. Both add structure that
this scope does not need and that would be hard to justify.

## Persistence and tests

- PostgreSQL, run locally with Docker Compose; schema managed by Flyway migrations.
- Unit tests for business rules (no database, no Spring context).
- Repository and API tests against a real PostgreSQL using Testcontainers, so tests run on
  the same database engine as the application.
