CREATE TABLE client (
  id         UUID          PRIMARY KEY,
  owner_id   UUID          NOT NULL,
  name       VARCHAR(200)  NOT NULL,
  phone      VARCHAR(20)   NOT NULL,
  email      VARCHAR(254),
  address    VARCHAR(300),
  note       VARCHAR(2000),
  -- optimistic lock / record version, also the basis for future offline sync
  version    BIGINT        NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ   NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ   NOT NULL DEFAULT now(),
  -- soft delete: the row stays so that synchronization knows what disappeared
  deleted_at TIMESTAMPTZ
);

-- Every query starts with the owner, so every index starts with owner_id.
CREATE INDEX idx_client_owner ON client (owner_id);
CREATE INDEX idx_client_owner_phone ON client (owner_id, phone);
CREATE INDEX idx_client_owner_lower_name ON client (owner_id, lower(name));
