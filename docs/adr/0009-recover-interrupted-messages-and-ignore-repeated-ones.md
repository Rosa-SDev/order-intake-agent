# ADR-0009: Recover interrupted messages and ignore repeated ones

- Status: Accepted
- Date: 2026-12-02

## Context

A message is stored as `RECEIVED` before any model sees it, and handled in the same request. If
handling stops halfway, the message stays `RECEIVED` and nothing touches it again. That happens when
the process stops, and also when an exception that `OrderAgent` does not catch leaves the request
with a `500`, such as a database error while recording the interpretation. The message is in the
inbox, but nothing says that it was never handled.

The opposite case is not covered either. A caller that times out and sends the same message again
creates a second message, and a second message can hold stock a second time. Today the only caller
is the owner or the demo. A channel (phase 9) delivers the same message more than once by design: a
webhook that is not acknowledged in time is sent again.

Two facts of the current code bound the risk:

- A message that is still `RECEIVED` has no reservation. The reservation and the change to
  `DRAFTED` are written in one transaction, and `reservation_id` is unique, so handling a `RECEIVED`
  message again cannot hold stock twice for that message.
- The model call has no timeout of its own. A handling that hangs looks the same as one that
  stopped.

## Options considered

1. **Retry inside the request.** Covers a failed call, not a process that stopped, and keeps the
   caller waiting.
2. **A queue or a job library (Kafka, RabbitMQ, JobRunr).** Delivery and retries come solved, at
   the cost of a dependency, and for Kafka or RabbitMQ a second service to run, for 18 to 25 cookies
   a week.
3. **A scheduled sweep in the application, with the database as the queue.** Spring scheduling is
   already in Spring Boot. The row of the message is the state, so it survives a restart.
4. **Deduplicate by content** (same customer, same text, close in time). A customer can order the
   same thing twice on purpose; the content does not say whether a message is new.
5. **Deduplicate by an identifier that the sender gives.** Only the sender knows whether it is
   sending the same message again.

## Decision

Options 3 and 5.

- **Recovery.** A scheduled task looks for messages that are still `RECEIVED`, not resolved by the
  owner, and whose last
  handling attempt started longer ago than a threshold, and handles them again, oldest first. The
  threshold counts from the start of the last attempt, not from when the message arrived: a message
  that was clarified, or that another sweep took, arrived long ago but may be in hand right now.
  Each message records when its last attempt started; messages stored before this decision count
  from when they arrived, so the first sweep recovers them. The threshold is longer than the longest a
  handling can take, so one handling gets a single budget of model time, shared by every call it
  makes (repeats, tool loops and provider retries included), shorter than the threshold. Both are
  configuration, and the application does not start if the budget is not the shorter of the two.
- **Claiming.** A message is taken with a conditional update on its `version`, so a message that
  the request thread is still handling, or that another sweep took, is skipped and not handled
  twice.
- **A limit.** Each message counts its handling attempts. After three, it goes to the owner as
  `NEEDS_OWNER` with a new reason, `HANDLING_FAILED`, so a message that breaks the handler every
  time cannot loop. A clarification from the customer starts a new round and resets the count, so
  attempts made before the customer answered do not count against the answer.
- **Nothing else is retried automatically.** A message left to the owner, `MODEL_UNAVAILABLE`
  included, belongs to her: changing it behind her back would move a message she may already be
  reading. Retrying it is her choice, from the page, through `POST /api/messages/{id}/retry`, and
  only while it is `NEEDS_OWNER` with that reason.
- **Repeated messages.** `POST /api/messages` accepts an optional `externalId`, unique when present.
  A message with an `externalId` that already exists is not stored or handled again: the answer is
  `200` with the stored message, instead of `201`. The same `externalId` with another customer or
  another text is not a repeat but a mistake of the sender, and is refused with `409`. Without
  `externalId`, nothing changes. A channel
  will use its own message identifier, prefixed with the channel name.
- The new columns and the new reason go in a Flyway migration, and [the domain model](../domain-model.md)
  lists them.

## Consequences

- Positive: no message is forgotten, and a message sent twice holds stock once. No new dependency,
  and phase 9 can rely on both.
- Negative / trade-offs: a message that stopped is handled again only after the threshold, so the
  customer waits a few minutes more. The sweep reads the table on every run, which at this volume
  costs nothing. A repeated message without `externalId` still counts twice; only senders that give
  one are protected. A retry spends model quota again.
- How we will know if this was wrong: if a message ever holds stock twice, if a message stays
  `RECEIVED` past the threshold with the application running, or if messages often reach
  `HANDLING_FAILED`, which would mean the threshold or the timeout are wrong.
