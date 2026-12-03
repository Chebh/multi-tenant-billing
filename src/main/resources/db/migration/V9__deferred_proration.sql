ALTER TABLE subscriptions
    ADD COLUMN pending_proration_minor bigint NOT NULL DEFAULT 0;
