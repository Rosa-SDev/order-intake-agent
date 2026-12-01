# ADR-0003: Use Gemini behind a provider-independent client

- Status: Accepted
- Date: 2026-12-01

## Context

[ADR-0001](0001-llm-only-for-message-interpretation.md) needs a model that turns a short
Spanish message into a typed structure. Volume is a few dozen messages per week, the budget
is zero, and models are retired often: the default model id shipped with the Spring AI
Google GenAI documentation had already been shut down when this was written.

## Options considered

1. **Call the Gemini SDK directly.** Full control, but prompt handling, structured output
   and tests would all depend on one vendor's types.
2. **A local model through Ollama.** No key and no data leaving the machine, but every
   reviewer must download a model, and small models are weaker on informal Spanish.
3. **Spring AI, with Gemini as the configured provider.** Application code depends on
   `ChatModel` / `ChatClient`; the provider is a dependency plus a profile.

## Decision

Option 3. Only configuration names the provider: the `gemini` profile selects it, reads the
key from `GEMINI_API_KEY` and lets `GEMINI_MODEL` override the model id. The default is a
Flash-Lite model, because short-message classification does not need a larger one, and the
evaluation of ADR-0004 is what would justify changing that. Temperature is 0.

Without the profile there is no chat model. The rest of the API works, and interpreting a
message fails with a specific error instead of preventing startup.

The output schema is stated in the prompt and checked on our side, with Spring AI re-asking
when the answer does not match it, rather than through the provider's native structured
output. That works the same with any provider. Native output can be switched on if the
evaluation shows it helps.

Ollama is not added as a dependency until it is needed.

## Consequences

- Positive: tests use a simulated `ChatModel`, need no key and make no network calls;
  changing provider touches `pom.xml` and one configuration file.
- Negative / trade-offs: free-tier limits apply and may change, and content sent on a free
  tier may be used by the provider, which is one more reason to send synthetic messages
  only. Re-asking costs extra calls when the model answers badly.
- How we will know if this was wrong: if switching provider requires changes outside
  configuration, or if rate limits prevent a full evaluation run.
