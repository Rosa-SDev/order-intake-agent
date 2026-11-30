# ADR-0001: Use an LLM only to interpret messages

- Status: Proposed
- Date: 2026-11-30

## Context

The [discovery](../00-discovery.md) shows that customer messages are short, informal and
usually incomplete ("me guardas 2 porfa", "dónde estás?"). Everything that happens after a
message is understood (stock, prices, totals, debts) follows fixed rules and involves money.

Volume is low (18–25 cookies per sales week), so the goal is not throughput. The goal is
reliable records that do not depend on the owner's memory while she is in class.

## Options considered

1. **No LLM: rule-based parsing (regex / keywords).**
   Cheap and predictable, but brittle with informal Spanish, slang and typos. Every new
   phrasing needs a new rule.
2. **LLM end to end: the model reads the message, decides and writes to the database.**
   Flexible, but stock and money would depend on a non-deterministic component, which is
   hard to test and audit.
3. **LLM for interpretation only.** The model turns a message into a typed structure
   (intent, product, quantity, time, place, payment method). Deterministic code validates
   that structure and applies all business rules.

## Decision

Option 3. The LLM produces a structured `MessageInterpretation`. It never computes prices,
changes stock or confirms anything. Business rules live in plain Java services covered by
unit tests.

## Consequences

- Positive: business rules are testable without calling a model; the LLM can be replaced
  or mocked; failures are contained to "message not understood".
- Negative: two layers to maintain (prompt + structured schema, and validation code); a
  misread message still produces a wrong draft, which is why drafts require human
  approval (ADR-0002).
- How we will know if this was wrong: if extraction accuracy on the evaluation set stays
  below 90%, or if the schema keeps growing to cover cases that rules could handle.
