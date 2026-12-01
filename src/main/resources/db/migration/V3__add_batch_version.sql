-- Optimistic locking for stock holds.
--
-- Creating a reservation does not change the batch row, so without an explicit version
-- bump two concurrent drafts could both read the same availability and both pass the
-- no-overselling check. The service loads the batch with OPTIMISTIC_FORCE_INCREMENT, so
-- both transactions try to move this column and only the first one commits.

ALTER TABLE batch ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
