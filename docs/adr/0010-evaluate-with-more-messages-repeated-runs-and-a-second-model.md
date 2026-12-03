# ADR-0010: Evaluate with more messages, repeated runs and a second model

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

1. **Write more messages ourselves.** Fast, and it repeats the bias of the first set.
2. **Messages written by people who have not seen the prompt.** The only option that measures
   wording nobody tuned for, but it depends on other people's time, and the project has a date.
3. **Messages written by a model of another family than the ones evaluated.** Many, varied and
   available now. A model writes like a model, and this one had read the prompt and the first set, so
   the set cannot claim to be wording nobody tuned for.
4. **Compare models through a hosted second provider.** Another key and another free tier, and no
   answer to whether the system can run without sending messages out.
5. **Compare with a local model through Ollama.** Runs on the owner's machine, needs no key and keeps
   messages local, which is also what real customer data would need.

## Decision

Options 3 and 5, and option 2 when there is time.

- **A new set, kept apart.** 114 synthetic messages in `src/test/resources/eval/messages-v2.json`,
  written by a language model of another family than the evaluated ones, in three styles, `C1` to `C3`: abbreviated, polite and full, and with
  emojis and stretched letters. Each message carries the situation it was written for, from the same
  list of fifteen a person would get; the list and the intent each one expects are in the file. The evaluated models are Gemini and a local model; neither wrote the set.
  The first set stays as it is, so old and new numbers stay comparable.
- **Not a copy of the first set.** A test refuses a message of the new set too similar to one of the
  first, after removing case, accents and punctuation.
- **Labels before runs, checked by a person.** The labels follow the conventions of the first set and
  a written guide. Messages whose label is open to argument are marked `ambiguous` and reported
  apart. The project's author labels a fifth of the set without seeing the labels, before any run, and
  the agreement is reported per field.
- **Held out from the prompt.** The prompt is not changed after seeing results on this set.
- **Three runs per model.** Each run is its own invocation, writes its raw answers to a file, and can
  happen on another day, so a free daily quota can be spread out. The report gives the mean and range
  of the three runs, the messages whose answer changed between runs, and a 95% Wilson interval for the
  main metric, so that a difference smaller than the noise is not read as one.
- **Two models.** Gemini, as today, and one local model through Ollama, chosen to fit the owner's
  machine; its name, size and the hardware go in the report. Ollama is added as a dependency now, as
  ADR-0003 anticipated, behind a Spring profile like `gemini`, and the default build needs neither. The
  gate of ADR-0004 is reported for both: intent and quantity both right in at least 90% of messages.
- **The question of ADR-0005, decided by a rule set now.** The agent evaluation runs over every
  complete order in the new set, three times. If the two readings never differ in at least 30 complete
  orders per run, the second call goes, in an amendment of ADR-0005. If they differ even once, it stays,
  and the report shows the cases. The rule applies over every model evaluated, not to each model apart:
  a difference in any of them keeps the second call.
- **People later.** Messages written by people who have not seen the prompt, when there are some, are
  a separate set with its own report, never mixed into this one.
- The reports are `docs/evaluation-report-v2.md` and `docs/agent-evaluation-report-v2.md`, and their
  first line says who wrote the messages. The first reports stay as they are.

## Consequences

- Positive: three times the messages, the noise of the runs stated, two models, and the claim of
  ADR-0003 tested instead of asserted. The open question of ADR-0005 closes with a rule fixed before the
  data. Nothing waits on other people.
- Negative / trade-offs: the set says how the system reads varied wording, not how it reads people. The
  writer had seen the prompt. Labels come mostly from one reader. Three runs per model take time and
  quota. A local model of the size an ordinary laptop runs will probably score lower; that is a result to
  report, not to fix. One new dependency.
- How we will know if this was wrong: if the agreement on the blind fifth is low, the labels are the
  problem before the models are. If the three runs of a model differ by more than the gap between
  models, the comparison says nothing. If people's messages, once there are some, score well below this
  set, the generated set was too easy.
