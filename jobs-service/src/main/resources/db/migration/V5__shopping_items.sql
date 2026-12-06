-- Shopping list items. A list belongs to a job, or to nobody (an "in the shop" item that is not
-- tied to any job yet). owner_id is on the row, so queries never need a join to know whose it is.
-- The store is plain text on purpose: suggestions of known stores are the app's business.
CREATE TABLE shopping_item (
  id         UUID          PRIMARY KEY,
  owner_id   UUID          NOT NULL,
  job_id     UUID          REFERENCES job (id),
  name       VARCHAR(200)  NOT NULL,
  quantity   NUMERIC(10,3),
  unit       VARCHAR(20),
  store      VARCHAR(100),
  bought     BOOLEAN       NOT NULL DEFAULT FALSE,
  version    BIGINT        NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ   NOT NULL,
  updated_at TIMESTAMPTZ   NOT NULL,
  -- soft delete: the row stays so that synchronization knows what disappeared
  deleted_at TIMESTAMPTZ,
  CONSTRAINT shopping_item_quantity_positive CHECK (quantity IS NULL OR quantity > 0)
);

-- the list of one job
CREATE INDEX idx_shopping_item_owner_job ON shopping_item (owner_id, job_id) WHERE deleted_at IS NULL;
-- the "in the shop" view: everything not bought yet, by store
CREATE INDEX idx_shopping_item_owner_store_open ON shopping_item (owner_id, store)
  WHERE bought = FALSE AND deleted_at IS NULL;
