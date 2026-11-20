-- A successful insert and SMTP send are committed in one transaction. This
-- avoids concurrent/ordinary replay duplicates, but SMTP itself is not atomic
-- with PostgreSQL: a crash after SMTP acceptance can still cause a duplicate.
CREATE TABLE email_notification_delivery (
    notification_id VARCHAR(100) PRIMARY KEY,
    delivered_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
