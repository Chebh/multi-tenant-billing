ALTER TABLE subscriptions
    ADD COLUMN cancel_at_period_end boolean NOT NULL DEFAULT false,
    ADD COLUMN tax_percentage numeric(5, 2) NOT NULL DEFAULT 0 CHECK (tax_percentage >= 0),
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN deleted boolean NOT NULL DEFAULT false;

ALTER TABLE subscription_items
    ADD COLUMN created_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN deleted boolean NOT NULL DEFAULT false;

ALTER TABLE invoices
    ADD COLUMN subtotal_minor bigint NOT NULL DEFAULT 0,
    ADD COLUMN tax_minor bigint NOT NULL DEFAULT 0,
    ADD COLUMN tax_percentage numeric(5, 2) NOT NULL DEFAULT 0 CHECK (tax_percentage >= 0),
    ADD COLUMN finalized_at timestamptz,
    ADD COLUMN paid_at timestamptz,
    ADD COLUMN voided_at timestamptz,
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN deleted boolean NOT NULL DEFAULT false;

ALTER TABLE invoice_lines
    ADD COLUMN period_start timestamptz,
    ADD COLUMN period_end timestamptz,
    ADD COLUMN created_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN deleted boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT invoice_lines_period_check
        CHECK (period_start IS NULL OR period_end IS NULL OR period_end > period_start);

ALTER TABLE payment_attempts
    ADD COLUMN failure_reason varchar(500),
    ADD COLUMN created_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN deleted boolean NOT NULL DEFAULT false;

ALTER TABLE webhook_endpoints
    ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN deleted boolean NOT NULL DEFAULT false;

ALTER TABLE webhook_deliveries
    ADD COLUMN response_status integer,
    ADD COLUMN response_body text,
    ADD COLUMN last_attempt_at timestamptz,
    ADD COLUMN updated_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN deleted boolean NOT NULL DEFAULT false;

CREATE TABLE tenant_invoice_counters (
    tenant_id uuid PRIMARY KEY REFERENCES tenants (id),
    next_value bigint NOT NULL CHECK (next_value > 0)
);

CREATE INDEX subscriptions_tenant_status_period_idx
    ON subscriptions (tenant_id, status, current_period_end) WHERE deleted = false;
CREATE INDEX invoices_tenant_status_due_idx
    ON invoices (tenant_id, status, due_at) WHERE deleted = false;
