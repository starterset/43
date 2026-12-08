CREATE TABLE region (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    region_key varchar(100) NOT NULL CHECK (region_key ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    name_hy text NOT NULL CHECK (name_hy ~ '[^[:space:]]'),
    name_en text NOT NULL CHECK (name_en ~ '[^[:space:]]'),
    name_ru text NOT NULL CHECK (name_ru ~ '[^[:space:]]'),
    display_order integer NOT NULL,
    cover_bytes bytea,
    cover_content_type varchar(10),
    cover_width integer,
    cover_height integer,
    UNIQUE (region_key),
    CONSTRAINT region_cover_valid CHECK (
        (cover_bytes IS NULL AND cover_content_type IS NULL AND cover_width IS NULL AND cover_height IS NULL)
        OR (cover_bytes IS NOT NULL AND cover_content_type IS NOT NULL
            AND cover_width IS NOT NULL AND cover_height IS NOT NULL
            AND octet_length(cover_bytes) BETWEEN 1 AND 524288
            AND cover_content_type IN ('image/jpeg', 'image/png')
            AND cover_width BETWEEN 1 AND 1600 AND cover_height BETWEEN 1 AND 1600)
    )
);

CREATE TABLE country (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    region_id bigint NOT NULL REFERENCES region(id) ON DELETE RESTRICT,
    country_key varchar(100) NOT NULL CHECK (country_key ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    name_hy text NOT NULL CHECK (name_hy ~ '[^[:space:]]'),
    name_en text NOT NULL CHECK (name_en ~ '[^[:space:]]'),
    name_ru text NOT NULL CHECK (name_ru ~ '[^[:space:]]'),
    display_order integer NOT NULL,
    cover_bytes bytea,
    cover_content_type varchar(10),
    cover_width integer,
    cover_height integer,
    UNIQUE (region_id, country_key),
    CONSTRAINT country_cover_valid CHECK (
        (cover_bytes IS NULL AND cover_content_type IS NULL AND cover_width IS NULL AND cover_height IS NULL)
        OR (cover_bytes IS NOT NULL AND cover_content_type IS NOT NULL
            AND cover_width IS NOT NULL AND cover_height IS NOT NULL
            AND octet_length(cover_bytes) BETWEEN 1 AND 524288
            AND cover_content_type IN ('image/jpeg', 'image/png')
            AND cover_width BETWEEN 1 AND 1600 AND cover_height BETWEEN 1 AND 1600)
    )
);

CREATE TABLE tour_template_country (
    tour_template_id bigint NOT NULL REFERENCES tour_template(id) ON DELETE CASCADE,
    country_id bigint NOT NULL REFERENCES country(id) ON DELETE CASCADE,
    PRIMARY KEY (tour_template_id, country_id)
);

CREATE INDEX tour_template_country_country_idx ON tour_template_country (country_id, tour_template_id);
