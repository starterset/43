CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE tour_template (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pace varchar(20) NOT NULL CHECK (pace IN ('RELAXED', 'MODERATE', 'ACTIVE'))
);

CREATE TABLE tour_translation (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tour_template_id bigint NOT NULL REFERENCES tour_template(id),
    language varchar(2) NOT NULL CHECK (language IN ('HY', 'EN', 'RU')),
    status varchar(16) NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED', 'WITHDRAWN')),
    title text NOT NULL,
    summary text NOT NULL,
    whom_it_suits text NOT NULL,
    signature_experience text NOT NULL,
    itinerary text NOT NULL,
    UNIQUE (tour_template_id, language)
);

CREATE TABLE tag (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code varchar(100) NOT NULL UNIQUE
);

CREATE TABLE tour_template_tag (
    tour_template_id bigint NOT NULL REFERENCES tour_template(id),
    tag_id bigint NOT NULL REFERENCES tag(id),
    PRIMARY KEY (tour_template_id, tag_id)
);

CREATE TABLE tour_template_season (
    tour_template_id bigint NOT NULL REFERENCES tour_template(id),
    month_number integer NOT NULL CHECK (month_number BETWEEN 1 AND 12),
    PRIMARY KEY (tour_template_id, month_number)
);

CREATE TABLE seasonal_rate (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tour_template_id bigint NOT NULL REFERENCES tour_template(id),
    start_date date NOT NULL,
    end_date date NOT NULL,
    amount_amd bigint NOT NULL CHECK (amount_amd >= 0),
    CONSTRAINT seasonal_rate_date_order CHECK (start_date <= end_date),
    CONSTRAINT seasonal_rate_no_overlap EXCLUDE USING gist (
        tour_template_id WITH =,
        daterange(start_date, end_date, '[]') WITH &&
    )
);

ALTER TABLE inquiry ADD COLUMN tour_template_id bigint REFERENCES tour_template(id) ON DELETE RESTRICT;
