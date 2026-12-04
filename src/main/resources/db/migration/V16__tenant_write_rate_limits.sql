CREATE TABLE tenant_write_rate_limits (
    tenant_id uuid NOT NULL REFERENCES tenants (id),
    window_start timestamptz NOT NULL,
    request_count integer NOT NULL CHECK (request_count > 0),
    PRIMARY KEY (tenant_id, window_start)
);

ALTER TABLE tenant_write_rate_limits ENABLE ROW LEVEL SECURITY;
ALTER TABLE tenant_write_rate_limits FORCE ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON tenant_write_rate_limits
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);
