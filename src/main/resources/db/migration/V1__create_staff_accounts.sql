CREATE TABLE staff_account (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    login text NOT NULL UNIQUE,
    password_hash text NOT NULL,
    enabled boolean NOT NULL DEFAULT true
);

CREATE TABLE staff_account_role (
    account_id bigint NOT NULL REFERENCES staff_account (id),
    role text NOT NULL CHECK (role IN ('editor', 'agent')),
    PRIMARY KEY (account_id, role)
);
