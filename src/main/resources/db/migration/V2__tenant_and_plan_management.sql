ALTER TABLE tenants
    ADD COLUMN slug varchar(100),
    ADD COLUMN timezone varchar(100) NOT NULL DEFAULT 'UTC',
    ADD COLUMN currency char(3) NOT NULL DEFAULT 'USD';

UPDATE tenants
SET slug = coalesce(nullif(regexp_replace(lower(name), '[^a-z0-9]+', '-', 'g'), ''), 'tenant')
    || '-' || left(id::text, 8);

ALTER TABLE tenants
    ALTER COLUMN slug SET NOT NULL;

CREATE UNIQUE INDEX tenants_slug_uq ON tenants (slug);

ALTER TABLE plans
    ADD COLUMN code varchar(100),
    ADD COLUMN description varchar(2000),
    ADD COLUMN trial_days integer NOT NULL DEFAULT 0 CHECK (trial_days >= 0),
    ADD COLUMN active boolean NOT NULL DEFAULT true,
    ADD COLUMN version bigint NOT NULL DEFAULT 0,
    ADD COLUMN deleted boolean NOT NULL DEFAULT false;

UPDATE plans
SET code = coalesce(nullif(regexp_replace(upper(name), '[^A-Z0-9]+', '-', 'g'), ''), 'PLAN')
    || '-' || upper(left(id::text, 8));

ALTER TABLE plans
    ALTER COLUMN code SET NOT NULL;

CREATE UNIQUE INDEX plans_tenant_code_uq ON plans (tenant_id, code);
CREATE INDEX plans_tenant_active_idx ON plans (tenant_id, active) WHERE deleted = false;
