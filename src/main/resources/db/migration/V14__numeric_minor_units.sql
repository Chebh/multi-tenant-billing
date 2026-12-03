ALTER TABLE plans ALTER COLUMN amount_minor TYPE numeric(19, 0);
ALTER TABLE subscriptions ALTER COLUMN pending_proration_minor TYPE numeric(19, 0);
ALTER TABLE invoices
    ALTER COLUMN subtotal_minor TYPE numeric(19, 0),
    ALTER COLUMN tax_minor TYPE numeric(19, 0),
    ALTER COLUMN total_minor TYPE numeric(19, 0);
ALTER TABLE invoice_lines ALTER COLUMN amount_minor TYPE numeric(19, 0);
ALTER TABLE payment_attempts ALTER COLUMN amount_minor TYPE numeric(19, 0);
