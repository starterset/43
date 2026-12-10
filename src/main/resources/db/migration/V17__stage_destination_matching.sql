CREATE TABLE subregion (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    country_id bigint NOT NULL REFERENCES country(id) ON DELETE RESTRICT,
    subregion_key varchar(100) NOT NULL CHECK (subregion_key ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    name_hy text NOT NULL CHECK (name_hy ~ '[^[:space:]]'),
    name_en text NOT NULL CHECK (name_en ~ '[^[:space:]]'),
    name_ru text NOT NULL CHECK (name_ru ~ '[^[:space:]]'),
    display_order integer NOT NULL,
    UNIQUE (country_id, subregion_key),
    UNIQUE (id, country_id)
);

CREATE TABLE tour_template_subregion (
    tour_template_id bigint NOT NULL,
    subregion_id bigint NOT NULL,
    country_id bigint NOT NULL,
    PRIMARY KEY (tour_template_id, subregion_id),
    FOREIGN KEY (subregion_id, country_id) REFERENCES subregion(id, country_id) ON DELETE RESTRICT,
    FOREIGN KEY (tour_template_id, country_id) REFERENCES tour_template_country(tour_template_id, country_id) ON DELETE RESTRICT
);

CREATE INDEX tour_template_subregion_subregion_idx
    ON tour_template_subregion (subregion_id, tour_template_id);

CREATE FUNCTION tour_template_subregion_set_country() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    SELECT s.country_id INTO NEW.country_id
    FROM subregion s
    WHERE s.id = NEW.subregion_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Unknown subregion %', NEW.subregion_id
            USING ERRCODE = '23503';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER tour_template_subregion_country
    BEFORE INSERT OR UPDATE OF subregion_id, country_id ON tour_template_subregion
    FOR EACH ROW EXECUTE FUNCTION tour_template_subregion_set_country();

ALTER TABLE questionnaire_option
    ADD COLUMN active boolean NOT NULL DEFAULT true,
    ADD COLUMN target_region_id bigint REFERENCES region(id) ON DELETE RESTRICT,
    ADD COLUMN target_country_id bigint REFERENCES country(id) ON DELETE RESTRICT,
    ADD COLUMN target_subregion_id bigint REFERENCES subregion(id) ON DELETE RESTRICT,
    ADD CONSTRAINT questionnaire_option_single_target CHECK (
        num_nonnulls(target_region_id, target_country_id, target_subregion_id) <= 1
    ),
    ADD CONSTRAINT questionnaire_option_no_preference_empty CHECK (
        option_key <> 'no-preference'
        OR num_nonnulls(target_region_id, target_country_id, target_subregion_id) = 0
    );

CREATE FUNCTION questionnaire_check_option_target() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF num_nonnulls(NEW.target_region_id, NEW.target_country_id, NEW.target_subregion_id) > 0 THEN
        IF NOT EXISTS (
            SELECT 1
            FROM questionnaire_question q
            WHERE q.id = NEW.question_id
              AND q.question_key = 'traveler-region'
              AND q.category = 'REGION'
              AND q.answer_type = 'SINGLE_CHOICE'
        ) THEN
            RAISE EXCEPTION 'Only the designated single-choice region question can use geographic targets'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER questionnaire_option_target_question
    BEFORE INSERT OR UPDATE OF question_id, target_region_id, target_country_id, target_subregion_id
    ON questionnaire_option
    FOR EACH ROW EXECUTE FUNCTION questionnaire_check_option_target();

CREATE TABLE legacy_region_mapping (
    tag_id bigint PRIMARY KEY REFERENCES tag(id) ON DELETE RESTRICT,
    target_region_id bigint REFERENCES region(id) ON DELETE RESTRICT,
    target_country_id bigint REFERENCES country(id) ON DELETE RESTRICT,
    target_subregion_id bigint REFERENCES subregion(id) ON DELETE RESTRICT,
    too_broad boolean NOT NULL DEFAULT false,
    resolved boolean NOT NULL DEFAULT false,
    CONSTRAINT legacy_region_mapping_single_target CHECK (
        num_nonnulls(target_region_id, target_country_id, target_subregion_id) <= 1
    ),
    CONSTRAINT legacy_region_mapping_resolution_valid CHECK (
        (NOT resolved AND num_nonnulls(target_region_id, target_country_id, target_subregion_id) = 0 AND NOT too_broad)
        OR (resolved AND (
            (target_country_id IS NOT NULL AND NOT too_broad)
            OR (target_subregion_id IS NOT NULL AND NOT too_broad)
            OR (target_region_id IS NOT NULL AND too_broad)
            OR (num_nonnulls(target_region_id, target_country_id, target_subregion_id) = 0 AND too_broad)
        ))
    )
);

INSERT INTO legacy_region_mapping (tag_id)
SELECT id
FROM tag
WHERE category = 'REGION';
