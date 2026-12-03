CREATE TABLE outbox_events (
    id uuid PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES tenants (id),
    event_type varchar(100) NOT NULL,
    payload text NOT NULL,
    dispatched_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version bigint NOT NULL DEFAULT 0,
    deleted boolean NOT NULL DEFAULT false
);

CREATE INDEX outbox_events_pending_idx
    ON outbox_events (tenant_id, created_at)
    WHERE dispatched_at IS NULL AND deleted = false;

ALTER TABLE webhook_deliveries
    ADD COLUMN source_event_id uuid REFERENCES outbox_events (id);

CREATE UNIQUE INDEX webhook_deliveries_outbox_source_idx
    ON webhook_deliveries (tenant_id, source_event_id, endpoint_id)
    WHERE source_event_id IS NOT NULL AND deleted = false;
