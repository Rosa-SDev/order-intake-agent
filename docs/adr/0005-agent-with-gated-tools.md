# ADR-0005: Give the agent few tools, chosen by how the message was read

- Status: Accepted
- Date: 2026-12-01

## Context

Phase 3 lets a model act on a message by calling tools, while
[ADR-0001](0001-llm-only-for-message-interpretation.md) keeps it to interpretation and
[ADR-0002](0002-human-approval-for-commitments.md) leaves commitments to the owner. The
evaluation of [ADR-0004](0004-evaluate-extraction-with-a-fixed-message-set.md) also left two
warnings: a message that was an order was read as `OTHER`, and a payment day was read as a
delivery day.

## Options considered

1. **One agent that reads the message and calls any tool.** The usual shape and one call per
   message, but it would replace the interpreter that was evaluated with a prompt that was
   not, and every tool would be reachable from every message.
2. **No tool calling: code acts on the interpretation.** Simpler and cheaper, since code
   could draft any complete order. It is the fallback if tool calling proves not to help.
3. **Interpret first, then offer the model only the tools that fit.**

## Decision

Option 3.

- The message is stored, then interpreted by the evaluated interpreter. The intent and what
  the order is missing decide the tools: a complete order can be drafted, an incomplete one
  can be asked about, a question can be answered. Every set also has `handToOwner`. Any other
  intent goes to the owner without a second call.
- A tool has no more parameters than it needs. `createDraftOrder` takes a flavor and a
  quantity, validated with Bean Validation, and drafts only if they are the ones interpreted
  before; otherwise a person decides. Place, time and payment method come from the
  interpretation. No tool has a price, a status or a payment status.
- Every tool ends the conversation with the model, and only the first one used counts.
- What the customer is told is fixed wording with data from the database. Text written by
  the model is discarded.
- Whatever does not end in a tool's success goes to the owner with a reason: no model, no
  valid reading, readings that differ, no stock, or still incomplete after two questions.
- Every message stays in the owner's inbox until a person deals with it, including the
  questions that were answered.

## Consequences

- Positive: a manipulated message can at worst create a draft that a person sees next to the
  original text. The phase 2 accuracy figure still describes what reaches a draft. A failed
  model delays a message and never loses it.
- Negative / trade-offs: orders and questions cost two model calls. The model decides little:
  it repeats the order, asks, or steps aside. Asking the same model twice catches slips, not
  errors it makes consistently. A wrong tool argument is not given back to be corrected.
  Answered questions still need a click from the owner.
- How we will know if this was wrong: if `READINGS_DISAGREE` and `AGENT_HANDED_OVER` almost
  never happen, the second call earns nothing and option 2 is better. If the owner resolves
  answered questions without changing anything, they could leave the inbox by themselves.
