CREATE TABLE questionnaire_question (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    question_key varchar(100) NOT NULL UNIQUE CHECK (question_key ~ '[^[:space:]]'),
    category varchar(16) NOT NULL CHECK (category IN
        ('INTEREST', 'PACE', 'BUDGET_BAND', 'GROUP_TYPE', 'REGION', 'TRAVEL_DATES')),
    answer_type varchar(20) NOT NULL CHECK (answer_type IN ('SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'DATE_OR_MONTH')),
    display_order integer NOT NULL CHECK (display_order >= 0),
    active boolean NOT NULL,
    required boolean NOT NULL,
    prompt_hy text NOT NULL CHECK (prompt_hy ~ '[^[:space:]]'),
    prompt_en text NOT NULL CHECK (prompt_en ~ '[^[:space:]]'),
    prompt_ru text NOT NULL CHECK (prompt_ru ~ '[^[:space:]]')
);

CREATE TABLE questionnaire_option (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    question_id bigint NOT NULL REFERENCES questionnaire_question(id) ON DELETE CASCADE,
    option_key varchar(100) NOT NULL CHECK (option_key ~ '[^[:space:]]'),
    display_order integer NOT NULL CHECK (display_order >= 0),
    label_hy text NOT NULL CHECK (label_hy ~ '[^[:space:]]'),
    label_en text NOT NULL CHECK (label_en ~ '[^[:space:]]'),
    label_ru text NOT NULL CHECK (label_ru ~ '[^[:space:]]'),
    UNIQUE (question_id, option_key)
);

CREATE TABLE questionnaire_profile_mapping (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    option_id bigint NOT NULL REFERENCES questionnaire_option(id) ON DELETE CASCADE,
    category varchar(16) NOT NULL,
    tag_key varchar(100) NOT NULL REFERENCES tag(code),
    weight numeric CHECK (weight >= 0 AND weight < 'Infinity'::numeric),
    UNIQUE (option_id, category, tag_key)
);

CREATE UNIQUE INDEX questionnaire_option_single_region
    ON questionnaire_profile_mapping (option_id) WHERE category = 'REGION';

CREATE TABLE questionnaire_scoring_weight (
    category varchar(16) NOT NULL,
    tag_key varchar(100) NOT NULL REFERENCES tag(code),
    weight numeric NOT NULL CHECK (weight >= 0 AND weight < 'Infinity'::numeric),
    PRIMARY KEY (category, tag_key)
);

-- The existing tag key is unique on its own. Check the category on the referencing rows.
CREATE FUNCTION questionnaire_check_tag_category() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM tag WHERE code = NEW.tag_key AND category = NEW.category) THEN
        RAISE EXCEPTION 'Questionnaire tag key % does not belong to category %', NEW.tag_key, NEW.category
            USING ERRCODE = '23503';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER questionnaire_profile_mapping_tag_category
    BEFORE INSERT OR UPDATE OF category, tag_key ON questionnaire_profile_mapping
    FOR EACH ROW EXECUTE FUNCTION questionnaire_check_tag_category();

CREATE TRIGGER questionnaire_scoring_weight_tag_category
    BEFORE INSERT OR UPDATE OF category, tag_key ON questionnaire_scoring_weight
    FOR EACH ROW EXECUTE FUNCTION questionnaire_check_tag_category();

CREATE TABLE questionnaire_journey (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    opaque_id uuid NOT NULL UNIQUE,
    started_at timestamptz NOT NULL,
    completed_at timestamptz,
    zero_match boolean,
    CONSTRAINT questionnaire_journey_completion CHECK (
        (completed_at IS NULL) = (zero_match IS NULL) AND completed_at >= started_at
    )
);
