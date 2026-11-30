# Discovery: Order Intake for a Small Campus Cookie Business

> Status: v1 · Author: Rosa Isabel Peña Yagüe · Date: 2026-11-30
>
> Purpose: understand the current ordering process **before** choosing any technology.
> The request "we need an AI agent for orders" is treated as a hypothesis, not a spec.

## 1. Context

- **Business:** homemade stuffed cookies, baked by a family member and sold by the owner
  (a university student) inside her university campus in Ibagué, Colombia.
- **Product:** large cookies filled with a chocolate bonbon stuffed with dulce de leche.
- **Catalog history:**
  - 2025-2: three flavors (Red Velvet, Chocolate, Vanilla with chocolate chips) at COP 6,000.
  - Later reduced to two flavors (Chocolate, Vanilla with chocolate chips).
  - 2026: a single flavor (Vanilla with chocolate chips) at COP 7,000.
- **Customers:** students and staff on campus; many are friends or acquaintances.
- **Channels:** an Instagram profile with a WhatsApp link; most orders arrive on WhatsApp.
- **Volume:** one batch of **18–25 cookies** per sales week; one to three sales weeks per month.
  A batch is sold over one or more days until it runs out or is no longer fresh.
- **Operating window:** class hours, 9:00–18:00, while the owner is also attending classes.

## 2. Current process (as-is)

1. A batch of 18–25 cookies is baked in advance. **Nothing is baked to order.**
2. The owner announces on campus and on her channels that she is bringing cookies that week.
3. Customers send free-text messages to reserve, ask questions or coordinate a meeting point.
4. The owner replies between classes and agrees on one of two fulfillment modes:
   - **Delivery:** she takes the cookie to where the customer is (a building, classroom, cafeteria).
   - **Pickup:** she tells the customer where she is and the customer comes to her.
5. The customer pays in **cash** or by **instant bank transfer** using a payment key.
6. If the batch is not sold out that day, she keeps selling it on the following days of the week.
7. Reservations are tracked informally: phone notes, the WhatsApp chat itself, or memory.
8. If a customer cancels or cannot buy, the owner releases the cookie and offers it to someone else.
9. Cookies still unsold when they are no longer fresh are taken home and written off.

### Example messages (synthetic)

Messages are short, informal and generic, especially from friends. Most of them are not
complete orders.

| # | Message | Intent | What the owner had to figure out |
|---|---------|--------|----------------------------------|
| 1 | "holaa trajiste galletas hoy?" | Availability | Is there stock today? |
| 2 | "cuánto valen?" | Price | Current price |
| 3 | "me guardas 2 porfa" | Reserve | Quantity; when and where is still unknown |
| 4 | "llévame una al bloque 33, estoy en clase hasta las 11" | Reserve + delivery | Quantity, place, time window |
| 5 | "tienes de red velvet?" | Product question | That flavor is discontinued; offer the current one |
| 6 | "guárdame una y te la pago el lunes 🙏" | Reserve on credit | Whether to accept; record the debt |
| 7 | "me separas 3? una es pa mi amiga, ya te transfiero" | Reserve + payment notice | Quantity 3, method: transfer, payment pending until confirmed |
| 8 | "dónde estás? voy por la mía" | Pickup | Which existing reservation; share current location |
| 9 | "ya no quiero la de hoy, mejor el jueves" | Change | Move an existing reservation to another day |
| 10 | "ya te transferí" | Payment notice | Which reservation it pays; verify in the bank app |
| 11 | "me vendes 30 para un evento?" | Reserve beyond stock | Exceeds the batch; decline or partial |
| 12 | "a qué hora andas por la cafetería?" | Logistics | Owner's location and schedule |

## 3. Decision points

| Decision | Inputs needed | Rule today |
|----------|---------------|------------|
| Is there enough stock? | Batch size, reservations, sales so far | Mental count, decided by the owner |
| Delivery or pickup? | Customer location, owner's class schedule | Agreed case by case in the chat |
| What is the total price? | Unit price × quantity | Fixed unit price (COP 7,000 in 2026) |
| Accept a credit ("fiado") sale? | Trust in the customer | Owner's judgment; usually yes for acquaintances |
| Is a transfer actually received? | Bank app | Checked manually by the owner |

## 4. Exceptions and edge cases

- Requests for discontinued flavors.
- Requests larger than the remaining stock.
- Reservations moved to another day, or cancelled.
- Customers who reserve and do not show up.
- Messages without quantity, time or place.
- Credit sales that are paid days later, or not at all.
- Unsold cookies that are no longer fresh: written off, a direct loss.

## 5. Pain points

- **Credit sales ("fiado"):** friends asked to pay later; there was no reliable record
  of who owed how much.
- **Unsold stock:** some batches were not sold out before losing freshness, with no data
  on which days or times sold better.
- **Scattered records:** reservations lived in phone notes, chats or memory, with no single
  view of what was reserved, delivered or paid.
- **Attention while in class:** replies, reservations and payment checks happened between
  classes, so details were easy to lose in long chats.

## 6. Which parts actually need AI?

At 18–25 cookies per week, a person can handle every message. The value of software here is
not throughput but **reliable records**: reservations, payments and debts that do not depend
on memory or on scrolling through chats. An LLM is justified for exactly one step.

| Step | Intervention | Why |
|------|--------------|-----|
| Understand a free-text message (intent + details) | **LLM** with structured output | Wording varies too much for fixed rules; most messages are incomplete |
| Answer availability and price | Traditional code | Deterministic; must be exact |
| Check and reserve stock | Traditional code | Deterministic; prevents overselling |
| Compute totals and debts | Traditional code | Money must be exact and auditable |
| Accept a credit sale | **Human** | Trust decision about a person |
| Confirm a reservation | **Human** | Business commitment |
| Verify a bank transfer | **Human** | Requires the bank app; out of the system's reach |
| Announce a new batch | Remove from scope | Already solved by social media posts |

## 7. Success metrics

- **Extraction accuracy:** ≥ 90% of evaluation messages classified with the correct intent
  and quantity.
- **Safety:** 0 reservations confirmed or credit sales accepted without owner approval.
- **No overselling:** reserved quantity never exceeds the batch.
- **Write-off visibility:** cookies written off per batch are recorded, so unsold stock can be measured.
- **Debt visibility:** every credit sale has a customer, amount and date, and the
  outstanding total can be queried at any time.

## 8. Out of scope

- Direct WhatsApp or Instagram integration (messages are submitted through an API).
- Payment processing or bank integration.
- Real customer data: all names and messages are synthetic.

## 9. Open questions

- How many days is a cookie sellable after baking? (Defines when a batch expires.)
- Should the system suggest releasing a reservation, or only the owner releases it? (Today: only the owner.)
