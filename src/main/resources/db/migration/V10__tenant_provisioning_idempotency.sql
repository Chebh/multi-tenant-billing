CREATE TABLE tenant_provisioning_idempotency (
    id uuid PRIMARY KEY,
    actor_hash char(64) NOT NULL,
    idempotency_key varchar(255) NOT NULL,
    request_hash char(64) NOT NULL,
    tenant_id uuid REFERENCES tenants (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (actor_hash, idempotency_key)
);
