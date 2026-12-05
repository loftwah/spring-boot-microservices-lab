CREATE TABLE IF NOT EXISTS analytics_events (
    tenant_id text NOT NULL,
    event_id text NOT NULL,
    profile_id text NOT NULL,
    occurred_on date NOT NULL,
    event_type text NOT NULL,
    PRIMARY KEY (tenant_id, event_id)
);

CREATE TABLE IF NOT EXISTS profile_analytics_daily (
    tenant_id text NOT NULL,
    profile_id text NOT NULL,
    occurred_on date NOT NULL,
    event_count bigint NOT NULL,
    PRIMARY KEY (tenant_id, profile_id, occurred_on)
);
