DO $$
DECLARE
    tenant_table text;
BEGIN
    -- Tenant provisioning keys are platform-wide until a tenant is created; tenants and shedlock are also global.
    FOREACH tenant_table IN ARRAY ARRAY[
        'plans',
        'subscriptions',
        'subscription_items',
        'invoices',
        'invoice_lines',
        'payment_attempts',
        'webhook_endpoints',
        'webhook_deliveries',
        'audit_logs',
        'tenant_invoice_counters',
        'idempotency_records',
        'outbox_events',
        'usage_records'
    ]
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', tenant_table);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', tenant_table);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I '
            'USING (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid) '
            'WITH CHECK (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)',
            tenant_table
        );
    END LOOP;
END;
$$;
