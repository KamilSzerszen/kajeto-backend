-- Turns the stage-0 baseline table into the real job table.
-- Assumption: no real jobs exist yet (stage 0 had no features). owner_id and client_id are
-- NOT NULL without a value for old rows, so a database with job rows fails this migration
-- loudly instead of silently inventing an owner.

ALTER TABLE job
  ADD COLUMN owner_id      UUID          NOT NULL,
  ADD COLUMN client_id     UUID          NOT NULL REFERENCES client (id),
  ADD COLUMN address       VARCHAR(300),
  ADD COLUMN planned_start DATE,
  ADD COLUMN planned_end   DATE,
  ADD COLUMN agreed_price  NUMERIC(12,2) NOT NULL DEFAULT 0,
  ADD COLUMN deposit       NUMERIC(12,2) NOT NULL DEFAULT 0,
  ADD COLUMN note          VARCHAR(2000),
  -- soft delete: the row stays so that synchronization knows what disappeared
  ADD COLUMN deleted_at    TIMESTAMPTZ;

UPDATE job SET status = 'PLANNED' WHERE status = 'NEW';
ALTER TABLE job ALTER COLUMN status SET DEFAULT 'PLANNED';

-- Second line of defence: the database refuses what the application should never write.
ALTER TABLE job
  ADD CONSTRAINT job_status_valid CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'DONE', 'CANCELLED')),
  ADD CONSTRAINT job_prices_not_negative CHECK (agreed_price >= 0 AND deposit >= 0),
  ADD CONSTRAINT job_deposit_within_price CHECK (deposit <= agreed_price),
  ADD CONSTRAINT job_dates_in_order CHECK (planned_start IS NULL OR planned_end IS NULL OR planned_start <= planned_end);

-- Every query starts with the owner, so every index starts with owner_id.
CREATE INDEX idx_job_owner_status ON job (owner_id, status) WHERE deleted_at IS NULL;
CREATE INDEX idx_job_owner_created ON job (owner_id, created_at) WHERE deleted_at IS NULL;
-- foreign key and the "does this client have jobs?" check
CREATE INDEX idx_job_client ON job (client_id);
