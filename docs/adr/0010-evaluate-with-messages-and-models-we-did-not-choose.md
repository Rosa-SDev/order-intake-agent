# ADR-0010: Evaluate with messages and models we did not choose

- Status: Accepted
- Date: 2026-12-02
- Extends: [ADR-0004](0004-evaluate-extraction-with-a-fixed-message-set.md)

## Context

[ADR-0004](0004-evaluate-extraction-with-a-fixed-message-set.md) lists what its number does not
prove: 36 messages, so one message is almost three points; one person wrote the messages, labelled
them and wrote the prompt knowing some of them; one run of one model. [ADR-0003](0003-gemini-behind-a-provider-independent-client.md)
claims the system does not depend on the provider, and nothing has tested that claim.
[ADR-0005](0005-agent-with-gated-tools.md) leaves a question open: in ten messages the two readings of
an order never differed, so the second call may earn nothing, but ten messages cannot decide it.

## Options considered

1. **Write more messages ourselves.** Fast, and it repeats the bias the numbers are doubted for.
2. **Generate messages with a model.** Many and cheap, but a model writes like a model, and the one
   being evaluated may read its own kind of text better than a person's.
3. **Messages written by people who have not seen the prompt, labelled before any run.** Slower,
   because it depends on other people, and the only option that answers the doubt.
4. **Compare models through a hosted second provider.** Another key and another free tier, and no
   answer to whether the system can run without sending messages out.
5. **Compare with a local model through Ollama.** Runs on the owner's machine, needs no key and keeps
   messages local, which is also what real customer data would need.

## Decision

Options 3 and 5.

- **A new set, kept apart.** At least 100 synthetic messages in `src/test/resources/eval/messages-v2.json`,
  written by at least three people who have not seen the prompt, the code or the first set. Each
  writer gets the same brief: the situation of the business and a list of situations to write about,
  never example wordings. Writers appear as `W1`, `W2`, `W3`, never by name. Nothing real: no customer
  chats, names or numbers. The first set stays as it is, so old and new numbers stay comparable.
- **Labels before runs.** Each writer says which situation a message is about; that is the expected
  intent. The other fields are labelled by the project's author with a written guide, before any
  model sees the set. A message where the writer's situation and the label disagree is marked
  ambiguous and reported apart. A second person labels a fifth of the set, and the agreement between
  the two is reported.
- **Held out from the prompt.** The prompt is not changed after seeing results on this set, as with the
  first one. A change of prompt is measured on the first set; this one says how it holds on wording
  nobody tuned for.
- **Three runs per model.** Each run is its own invocation, writes its raw answers to a file, and can
  happen on another day, so a free daily quota can be spread out. The report gives the mean and the
  range of the three runs, the messages whose answer changed between runs, and a 95% Wilson interval
  for the main metric, so that a difference smaller than the noise is not read as one.
- **Two models.** Gemini, as today, and one local model through Ollama, chosen to fit the owner's
  machine; its name, size and the hardware go in the report. Ollama is added as a dependency now, as
  ADR-0003 anticipated, behind a Spring profile like `gemini`, and the default build still needs
  neither. The same gate as ADR-0004 is reported for both: intent and quantity both right in at least
  90% of messages.
- **The question of ADR-0005, decided by a rule set now.** The agent evaluation runs over every
  complete order in the new set, three times. If the two readings never differ in at least 30 complete
  orders per run, the second call goes, in an amendment of ADR-0005. If they differ even once, it stays,
  and the report shows the cases.
- The reports are `docs/evaluation-report-v2.md` and `docs/agent-evaluation-report-v2.md`. The first
  reports stay as they are.

## Consequences

- Positive: the numbers come from wording nobody tuned for, with their noise stated, on two models,
  and the claim of ADR-0003 is tested instead of asserted. The open question of ADR-0005 closes with a
  rule fixed before the data.
- Negative / trade-offs: the phase depends on other people writing messages. A second labeller and
  three runs per model take time and quota. A local model of the size an ordinary laptop runs will
  probably score lower; that is a result to report, not to fix. One new dependency.
- How we will know if this was wrong: if the agreement between labellers is low, the labels are the
  problem before the models are. If the three runs of a model differ by more than the gap between
  models, the comparison says nothing and needs more runs.
