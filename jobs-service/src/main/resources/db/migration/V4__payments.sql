-- Payments received for a job. owner_id is repeated here (it is also on the job) on purpose:
-- every query can start with the owner without joining the job, so a mistake in a join can
-- never expose somebody else's money.
CREATE TABLE payment (
  id         UUID          PRIMARY KEY,
  owner_id   UUID          NOT NULL,
  job_id     UUID          NOT NULL REFERENCES job (id),
  amount     NUMERIC(12,2) NOT NULL,
  paid_on    DATE          NOT NULL,
  kind       VARCHAR(20)   NOT NULL,
  note       VARCHAR(500),
  version    BIGINT        NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ   NOT NULL,
  updated_at TIMESTAMPTZ   NOT NULL,
  -- soft delete: the row stays so that synchronization knows what disappeared
  deleted_at TIMESTAMPTZ,
  CONSTRAINT payment_amount_positive CHECK (amount > 0),
  CONSTRAINT payment_kind_valid CHECK (kind IN ('ADVANCE', 'PAYMENT'))
);

-- list of a job's payments, and the sum per job
CREATE INDEX idx_payment_owner_job ON payment (owner_id, job_id) WHERE deleted_at IS NULL;
