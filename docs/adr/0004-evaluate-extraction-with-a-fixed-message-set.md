# ADR-0004: Evaluate extraction with a fixed message set, on demand

- Status: Accepted
- Date: 2026-12-01

## Context

The [discovery](../00-discovery.md) sets a target: at least 90% of evaluation messages with
the correct intent and quantity. A model's answers change with the prompt, the model id and
the provider's own updates, none of which a unit test can notice.

## Options considered

1. **Run the evaluation in every build.** Catches regressions at once, but the build would
   need a key and a network, would use up the free quota and would sometimes fail for
   reasons unrelated to the change.
2. **Let another model judge the answers.** Needed when the output is prose. Here it is a
   handful of typed fields, where comparing is exact and free.
3. **A fixed, labelled set compared field by field, run on demand.**

## Decision

Option 3. The set is 36 synthetic messages in `src/test/resources/eval/messages.json`,
including the twelve of the discovery. It is run before accepting a change to the prompt,
the output type or the model:

```
GEMINI_API_KEY=... ./mvnw test -Dtest=ExtractionEvaluationTest -Deval=true
```

- The gate is the metric of the discovery: **intent and quantity both right in at least
  90% of messages.** The other fields are reported, not gated.
- Intent, product, quantity, fulfillment, payment method and credit are compared exactly,
  ignoring case. An absent value must be absent: an invented one counts as an error.
- Place and time are free text, so the expected words have to appear, ignoring case and
  accents. This accepts an answer with extra words.
- An answer that is not valid counts as wrong. A call that fails stops the run without a
  report, because an exhausted quota says nothing about accuracy.
- The run writes `docs/evaluation-report.md`, with every wrong answer, and then applies the
  gate, so a failing run leaves evidence.
- No evaluation message may appear in the prompt, which a test checks, so that the score
  does not measure memory.

Scoring is ordinary code with its own tests, which run in every build.

## Consequences

- Positive: a change of prompt or model can be accepted or refused with a number; the
  normal build stays free, offline and repeatable.
- Negative / trade-offs: somebody has to remember to run it. 36 messages are few, so one
  message is almost three points and small differences mean nothing. The labels are one
  person's reading of ambiguous messages. The prompt was written knowing the discovery
  messages, so the score is optimistic about wording nobody has seen.
- How we will know if this was wrong: if the owner corrects drafts more often than the
  reported accuracy suggests.
