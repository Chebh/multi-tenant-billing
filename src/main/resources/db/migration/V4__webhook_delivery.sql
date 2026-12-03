ALTER TABLE webhook_endpoints
    ADD COLUMN signing_secret varchar(128) NOT NULL DEFAULT '',
    ADD COLUMN subscribed_events text NOT NULL DEFAULT '',
    ADD COLUMN max_attempts integer NOT NULL DEFAULT 8 CHECK (max_attempts > 0);

ALTER TABLE webhook_deliveries
    ADD COLUMN last_error text;

ALTER TABLE webhook_deliveries
    ALTER COLUMN payload TYPE text USING payload::text;

CREATE INDEX webhook_deliveries_tenant_due_idx
    ON webhook_deliveries (tenant_id, status, next_attempt_at)
    WHERE deleted = false;
