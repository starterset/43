CREATE TABLE inquiry (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    submission_uuid uuid NOT NULL UNIQUE,
    traveler_name text NOT NULL,
    assigned_staff_id bigint REFERENCES staff_account (id),
    status text NOT NULL DEFAULT 'queued'
);

CREATE TABLE inquiry_contact (
    inquiry_id bigint PRIMARY KEY REFERENCES inquiry (id) ON DELETE CASCADE,
    method text NOT NULL CHECK (method IN ('EMAIL', 'TELEGRAM', 'WHATSAPP', 'PHONE')),
    contact_value text NOT NULL
);

CREATE TABLE inquiry_consent (
    inquiry_id bigint PRIMARY KEY REFERENCES inquiry (id) ON DELETE CASCADE,
    consented_at timestamptz NOT NULL,
    notice_version integer NOT NULL CHECK (notice_version > 0)
);

CREATE TABLE inquiry_snapshot (
    inquiry_id bigint PRIMARY KEY REFERENCES inquiry (id) ON DELETE CASCADE,
    schema_version integer NOT NULL CHECK (schema_version > 0),
    payload jsonb NOT NULL CHECK (jsonb_typeof(payload) = 'object')
);

CREATE TABLE lead_notification (
    inquiry_id bigint PRIMARY KEY REFERENCES inquiry (id) ON DELETE CASCADE,
    delivery_state text NOT NULL DEFAULT 'pending'
        CHECK (delivery_state IN ('pending', 'in_flight', 'sent', 'terminal_failure')),
    attempt_count integer NOT NULL DEFAULT 0 CHECK (attempt_count BETWEEN 0 AND 5),
    next_attempt_at timestamptz,
    lease_token uuid,
    lease_expires_at timestamptz,
    CHECK ((delivery_state = 'pending') = (next_attempt_at IS NOT NULL)),
    CHECK ((delivery_state = 'in_flight') = (lease_token IS NOT NULL)),
    CHECK ((delivery_state = 'in_flight') = (lease_expires_at IS NOT NULL)),
    CHECK (delivery_state <> 'pending' OR attempt_count < 5),
    CHECK (delivery_state <> 'terminal_failure' OR attempt_count = 5),
    CHECK (delivery_state NOT IN ('in_flight', 'sent') OR attempt_count > 0)
);

CREATE INDEX lead_notification_due ON lead_notification (next_attempt_at, inquiry_id)
    WHERE delivery_state = 'pending';

CREATE INDEX lead_notification_expired ON lead_notification (lease_expires_at)
    WHERE delivery_state = 'in_flight';
