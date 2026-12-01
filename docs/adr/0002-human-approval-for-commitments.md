# ADR-0002: Require human approval for reservations, credit and releases

- Status: Accepted
- Date: 2026-11-30

## Context

Per [ADR-0001](0001-llm-only-for-message-interpretation.md), the LLM only interprets
messages, and it can misread them ("guárdame una pa mañana" vs. "pa hoy"). Some actions
commit the business to something:

- reserving units of a limited batch (18–25 cookies),
- accepting a credit sale ("fiado"), which is a trust decision about a person,
- marking a bank transfer as received, which can only be verified in the bank app,
- releasing a reservation so the cookie can be sold to someone else.

The [discovery](../00-discovery.md) shows that today the owner makes all of these decisions
herself, between classes.

## Options considered

1. **Full automation.** The system confirms reservations and accepts credit on its own.
   Fastest, but a misread message can oversell the batch or create a debt nobody agreed to.
2. **Approval for everything.** Every system action waits for the owner, including answers
   to "¿cuánto valen?". Safe, but adds friction where there is no risk.
3. **Approval only for commitments.** Read-only answers (availability, price) are automatic.
   Anything that changes stock, money or a customer's obligations is created as a draft and
   waits for the owner.

## Decision

Option 3. The system may answer availability and price questions directly. Reservations,
credit sales, payment confirmations and releases are created in `DRAFT` state; only the
owner moves them to `CONFIRMED`. Stock is held when a draft is created, so two drafts can
never promise the same cookie, and returns to the batch if the owner rejects the draft.

## Consequences

- Positive: no reservation, debt or payment exists without a human decision; misreadings
  are caught before they cost money.
- The audit trail that records who approved what is not part of this decision's first
  implementation: phase 1 enforces which state transitions are legal, never who requested
  them. The trail is implemented in phase 3, together with the agent that makes the
  question of "who asked" meaningful.
- Negative: the owner still has to review drafts, so the system reduces bookkeeping work
  rather than removing her from the loop. Held stock from unattended drafts can block sales.
- How we will know if this was wrong: if most drafts are approved without changes, low-risk
  actions could later be automated case by case; if held drafts block sales, drafts need
  an expiry time.
