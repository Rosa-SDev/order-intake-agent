-- What lets an interrupted message be handled again, and a repeated one be ignored; see
-- docs/adr/0009.

-- The sender's own identifier for the message. Unique, so a message the sender delivers twice
-- is stored once. Optional: without it, every message is a new one.
ALTER TABLE inbound_message ADD COLUMN external_id VARCHAR(128) UNIQUE;
ALTER TABLE inbound_message ADD CONSTRAINT inbound_message_external_id_not_blank
    CHECK (external_id IS NULL OR btrim(external_id) <> '');

-- Attempts at handling it in the current round. A clarification or a retry by the owner starts
-- a new round.
ALTER TABLE inbound_message ADD COLUMN handling_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE inbound_message ADD CONSTRAINT inbound_message_handling_attempts_not_negative
    CHECK (handling_attempts >= 0);

-- When the last attempt started, or when the round started if there was none yet. A message
-- that is still RECEIVED long after it was taken is no longer being handled by anyone.
ALTER TABLE inbound_message ADD COLUMN last_attempt_at TIMESTAMPTZ;
-- Messages left RECEIVED before this migration are handled again by the first sweep.
UPDATE inbound_message SET last_attempt_at = received_at;
ALTER TABLE inbound_message ALTER COLUMN last_attempt_at SET NOT NULL;

ALTER TABLE inbound_message DROP CONSTRAINT inbound_message_reason_known;
ALTER TABLE inbound_message ADD CONSTRAINT inbound_message_reason_known
    CHECK (review_reason IS NULL OR review_reason IN ('NOT_AN_ORDER', 'NOT_UNDERSTOOD', 'MODEL_UNAVAILABLE', 'AGENT_DID_NOT_ACT', 'AGENT_HANDED_OVER', 'READINGS_DISAGREE', 'NOT_AVAILABLE', 'STILL_INCOMPLETE', 'HANDLING_FAILED'));

-- The sweep looks for messages still RECEIVED, oldest attempt first.
CREATE INDEX inbound_message_received_idx ON inbound_message (last_attempt_at) WHERE status = 'RECEIVED';
