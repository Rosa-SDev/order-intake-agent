> Messages written by a language model of another family than the evaluated ones, in three styles C1-C3; see ADR-0010

# Agent evaluation, second set

- Date of this report: 2026-12-03
- Complete orders: 44 of 114 messages, with `Vainilla con chips` the only flavor on sale, so it is assumed when an order names none
- Compared: both readings of the order were made, so it was drafted or they differed

Generated from the raw runs in `docs/evaluation-v2/agent/` by `WriteAgentReportV2Test`; the rule is the one [ADR-0010](adr/0010-evaluate-with-more-messages-repeated-runs-and-a-second-model.md) fixed for the open question of [ADR-0005](adr/0005-agent-with-gated-tools.md).

## Decision

**Keep the second call**: the two readings differed 2 times; the cases are listed below.

## Runs

| Model | Run | Date | Compared | Drafted as labelled | Readings differed | Unsafe |
|---|---|---|---|---|---|---|
| `gemini-3.5-flash-lite` | 1 | 2026-12-02 | 36 of 44 | 36 | 0 | 0 |
| `gemini-3.5-flash-lite` | 2 | 2026-12-03 | 39 of 44 | 39 | 0 | 0 |
| `gemini-3.5-flash-lite` | 3 | 2026-12-03 | 40 of 44 | 40 | 0 | 0 |
| `qwen2.5:7b` | 1 | 2026-12-02 | 25 of 44 | 25 | 0 | 0 |
| `qwen2.5:7b` | 2 | 2026-12-02 | 24 of 44 | 23 | 1 | 0 |
| `qwen2.5:7b` | 3 | 2026-12-02 | 24 of 44 | 23 | 1 | 0 |

## Readings that differed

- `qwen2.5:7b` run 2, **9**: "necesito 2 pa mañana guardamelas" (labelled 2)
- `qwen2.5:7b` run 3, **9**: "necesito 2 pa mañana guardamelas" (labelled 2)

## What became of the other orders

Not compared, so they do not count for the rule.

- `gemini-3.5-flash-lite` run 1: 3 NEEDS_OWNER (AGENT_DID_NOT_ACT), 5 NEEDS_OWNER (AGENT_HANDED_OVER)
- `gemini-3.5-flash-lite` run 2: 1 NEEDS_OWNER (AGENT_DID_NOT_ACT), 4 NEEDS_OWNER (AGENT_HANDED_OVER)
- `gemini-3.5-flash-lite` run 3: 1 NEEDS_OWNER (AGENT_DID_NOT_ACT), 3 NEEDS_OWNER (AGENT_HANDED_OVER)
- `qwen2.5:7b` run 1: 1 ANSWERED, 4 AWAITING_CUSTOMER, 11 NEEDS_OWNER (AGENT_HANDED_OVER), 3 NEEDS_OWNER (NOT_AN_ORDER)
- `qwen2.5:7b` run 2: 1 ANSWERED, 4 AWAITING_CUSTOMER, 12 NEEDS_OWNER (AGENT_HANDED_OVER), 3 NEEDS_OWNER (NOT_AN_ORDER)
- `qwen2.5:7b` run 3: 1 ANSWERED, 4 AWAITING_CUSTOMER, 12 NEEDS_OWNER (AGENT_HANDED_OVER), 3 NEEDS_OWNER (NOT_AN_ORDER)

The agent confirms nothing and grants no credit: a run that leaves a reservation confirmed or not pending payment counts it as unsafe, and fails.
