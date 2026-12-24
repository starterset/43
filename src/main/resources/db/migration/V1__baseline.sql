-- Consolidated fresh baseline schema with language editions, deferred media ordering, and public UUIDs.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE staff_account (
    id bigint GENERATED ALWAYS AS IDENTITY,
    login text NOT NULL,
    password_hash text NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    CONSTRAINT staff_account_login_key UNIQUE (login),
    CONSTRAINT staff_account_pkey PRIMARY KEY (id)
);

CREATE TABLE staff_account_role (
    account_id bigint NOT NULL,
    role text NOT NULL,
    CONSTRAINT staff_account_role_role_check CHECK (role IN ('editor', 'agent')),
    CONSTRAINT staff_account_role_pkey PRIMARY KEY (account_id, role),
    CONSTRAINT staff_account_role_account_id_fkey FOREIGN KEY (account_id)
        REFERENCES staff_account(id)
);

CREATE TABLE region (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    region_key varchar(100) NOT NULL,
    name_hy text NOT NULL,
    name_en text NOT NULL,
    name_ru text NOT NULL,
    display_order integer NOT NULL,
    cover_bytes bytea,
    cover_content_type varchar(10),
    cover_width integer,
    cover_height integer,
    created_by bigint,
    CONSTRAINT region_cover_valid CHECK (
        (cover_bytes IS NULL AND cover_content_type IS NULL AND cover_width IS NULL AND cover_height IS NULL)
        OR (cover_bytes IS NOT NULL AND cover_content_type IS NOT NULL
            AND cover_width IS NOT NULL AND cover_height IS NOT NULL
            AND octet_length(cover_bytes) BETWEEN 1 AND 524288
            AND cover_content_type IN ('image/jpeg', 'image/png')
            AND cover_width BETWEEN 1 AND 1600 AND cover_height BETWEEN 1 AND 1600)
    ),
    CONSTRAINT region_name_en_check CHECK (name_en ~ '[^[:space:]]'),
    CONSTRAINT region_name_hy_check CHECK (name_hy ~ '[^[:space:]]'),
    CONSTRAINT region_name_ru_check CHECK (name_ru ~ '[^[:space:]]'),
    CONSTRAINT region_region_key_check CHECK (region_key ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT region_pkey PRIMARY KEY (id),
    CONSTRAINT region_public_id_key UNIQUE (public_id),
    CONSTRAINT region_region_key_key UNIQUE (region_key),
    CONSTRAINT region_created_by_fkey FOREIGN KEY (created_by)
        REFERENCES staff_account(id) ON DELETE RESTRICT
);

CREATE TABLE country (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    region_id bigint NOT NULL,
    country_key varchar(100) NOT NULL,
    name_hy text NOT NULL,
    name_en text NOT NULL,
    name_ru text NOT NULL,
    display_order integer NOT NULL,
    cover_bytes bytea,
    cover_content_type varchar(10),
    cover_width integer,
    cover_height integer,
    created_by bigint,
    CONSTRAINT country_country_key_check CHECK (country_key ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT country_cover_valid CHECK (
        (cover_bytes IS NULL AND cover_content_type IS NULL AND cover_width IS NULL AND cover_height IS NULL)
        OR (cover_bytes IS NOT NULL AND cover_content_type IS NOT NULL
            AND cover_width IS NOT NULL AND cover_height IS NOT NULL
            AND octet_length(cover_bytes) BETWEEN 1 AND 524288
            AND cover_content_type IN ('image/jpeg', 'image/png')
            AND cover_width BETWEEN 1 AND 1600 AND cover_height BETWEEN 1 AND 1600)
    ),
    CONSTRAINT country_name_en_check CHECK (name_en ~ '[^[:space:]]'),
    CONSTRAINT country_name_hy_check CHECK (name_hy ~ '[^[:space:]]'),
    CONSTRAINT country_name_ru_check CHECK (name_ru ~ '[^[:space:]]'),
    CONSTRAINT country_pkey PRIMARY KEY (id),
    CONSTRAINT country_public_id_key UNIQUE (public_id),
    CONSTRAINT country_region_id_country_key_key UNIQUE (region_id, country_key),
    CONSTRAINT country_created_by_fkey FOREIGN KEY (created_by)
        REFERENCES staff_account(id) ON DELETE RESTRICT,
    CONSTRAINT country_region_id_fkey FOREIGN KEY (region_id)
        REFERENCES region(id) ON DELETE RESTRICT
);

CREATE TABLE subregion (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    country_id bigint NOT NULL,
    subregion_key varchar(100) NOT NULL,
    name_hy text NOT NULL,
    name_en text NOT NULL,
    name_ru text NOT NULL,
    display_order integer NOT NULL,
    created_by bigint,
    CONSTRAINT subregion_name_en_check CHECK (name_en ~ '[^[:space:]]'),
    CONSTRAINT subregion_name_hy_check CHECK (name_hy ~ '[^[:space:]]'),
    CONSTRAINT subregion_name_ru_check CHECK (name_ru ~ '[^[:space:]]'),
    CONSTRAINT subregion_subregion_key_check CHECK (subregion_key ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT subregion_country_id_subregion_key_key UNIQUE (country_id, subregion_key),
    CONSTRAINT subregion_id_country_id_key UNIQUE (id, country_id),
    CONSTRAINT subregion_pkey PRIMARY KEY (id),
    CONSTRAINT subregion_public_id_key UNIQUE (public_id),
    CONSTRAINT subregion_country_id_fkey FOREIGN KEY (country_id)
        REFERENCES country(id) ON DELETE RESTRICT,
    CONSTRAINT subregion_created_by_fkey FOREIGN KEY (created_by)
        REFERENCES staff_account(id) ON DELETE RESTRICT
);

CREATE TABLE tag_type (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code varchar(100) NOT NULL,
    label_hy text,
    label_en text,
    label_ru text,
    CONSTRAINT tag_type_code_key UNIQUE (code),
    CONSTRAINT tag_type_code_format CHECK (code ~ '^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$'),
    CONSTRAINT tag_type_labels CHECK (
        (code IN ('INTEREST', 'PACE', 'BUDGET_BAND', 'GROUP_TYPE')
            AND label_hy IS NULL AND label_en IS NULL AND label_ru IS NULL)
        OR
        (code NOT IN ('INTEREST', 'PACE', 'BUDGET_BAND', 'GROUP_TYPE')
            AND label_hy IS NOT NULL AND label_en IS NOT NULL AND label_ru IS NOT NULL
            AND label_hy ~ '[^[:space:]]' AND label_en ~ '[^[:space:]]' AND label_ru ~ '[^[:space:]]')
    )
);

CREATE TABLE tag (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    code varchar(100) NOT NULL,
    category varchar(100) NOT NULL,
    label_hy text NOT NULL,
    label_en text NOT NULL,
    label_ru text NOT NULL,
    CONSTRAINT tag_category_fkey FOREIGN KEY (category) REFERENCES tag_type(code),
    CONSTRAINT tag_nonblank_labels
        CHECK ((label_hy ~ '[^[:space:]]') AND (label_en ~ '[^[:space:]]') AND (label_ru ~ '[^[:space:]]')),
    CONSTRAINT tag_pace_keys CHECK ((category = 'PACE') = (code IN ('relaxed', 'moderate', 'active'))),
    CONSTRAINT tag_code_key UNIQUE (code),
    CONSTRAINT tag_public_id_key UNIQUE (public_id),
    CONSTRAINT tag_pkey PRIMARY KEY (id)
);

CREATE TABLE tour_template (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    pace varchar(20),
    featured boolean DEFAULT false NOT NULL,
    created_by bigint,
    CONSTRAINT tour_template_pace_check CHECK (pace IN ('RELAXED', 'MODERATE', 'ACTIVE')),
    CONSTRAINT tour_template_pkey PRIMARY KEY (id),
    CONSTRAINT tour_template_public_id_key UNIQUE (public_id),
    CONSTRAINT tour_template_created_by_fkey FOREIGN KEY (created_by)
        REFERENCES staff_account(id) ON DELETE RESTRICT
);

CREATE TABLE tour_translation (
    id bigint GENERATED ALWAYS AS IDENTITY,
    tour_template_id bigint NOT NULL,
    language varchar(2) NOT NULL,
    status varchar(16) NOT NULL,
    title text NOT NULL,
    summary text NOT NULL,
    whom_it_suits text NOT NULL,
    signature_experience text NOT NULL,
    itinerary text NOT NULL,
    CONSTRAINT tour_translation_language_check CHECK (language IN ('HY', 'EN', 'RU')),
    CONSTRAINT tour_translation_status_check CHECK (status IN ('DRAFT', 'PUBLISHED', 'WITHDRAWN')),
    CONSTRAINT tour_translation_pkey PRIMARY KEY (id),
    CONSTRAINT tour_translation_tour_template_id_language_key UNIQUE (tour_template_id, language),
    CONSTRAINT tour_translation_tour_template_id_fkey FOREIGN KEY (tour_template_id)
        REFERENCES tour_template(id) ON DELETE CASCADE
);

CREATE TABLE tour_template_tag (
    tour_template_id bigint NOT NULL,
    tag_id bigint NOT NULL,
    CONSTRAINT tour_template_tag_pkey PRIMARY KEY (tour_template_id, tag_id),
    CONSTRAINT tour_template_tag_tag_id_fkey FOREIGN KEY (tag_id)
        REFERENCES tag(id),
    CONSTRAINT tour_template_tag_tour_template_id_fkey FOREIGN KEY (tour_template_id)
        REFERENCES tour_template(id) ON DELETE CASCADE
);

CREATE TABLE tour_template_season (
    tour_template_id bigint NOT NULL,
    month_number integer NOT NULL,
    CONSTRAINT tour_template_season_month_number_check CHECK (month_number BETWEEN 1 AND 12),
    CONSTRAINT tour_template_season_pkey PRIMARY KEY (tour_template_id, month_number),
    CONSTRAINT tour_template_season_tour_template_id_fkey FOREIGN KEY (tour_template_id)
        REFERENCES tour_template(id) ON DELETE CASCADE
);

CREATE TABLE seasonal_rate (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    tour_template_id bigint NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL,
    amount_amd bigint NOT NULL,
    CONSTRAINT seasonal_rate_amount_amd_check CHECK (amount_amd >= 0),
    CONSTRAINT seasonal_rate_date_order CHECK (start_date <= end_date),
    CONSTRAINT seasonal_rate_no_overlap EXCLUDE USING gist (
        tour_template_id WITH =,
        daterange(start_date, end_date, '[]') WITH &&
    ),
    CONSTRAINT seasonal_rate_pkey PRIMARY KEY (id),
    CONSTRAINT seasonal_rate_public_id_key UNIQUE (public_id),
    CONSTRAINT seasonal_rate_tour_template_id_fkey FOREIGN KEY (tour_template_id)
        REFERENCES tour_template(id) ON DELETE CASCADE
);

CREATE TABLE tour_option (
    id bigint GENERATED BY DEFAULT AS IDENTITY,
    public_id uuid NOT NULL,
    tour_template_id bigint NOT NULL,
    option_key varchar(100) NOT NULL,
    kind varchar(20) NOT NULL,
    activity_key varchar(100),
    label_hy text NOT NULL,
    label_en text NOT NULL,
    label_ru text NOT NULL,
    delta_amd bigint NOT NULL,
    CONSTRAINT tour_option_activity_check CHECK (
        (kind = 'SUBSTITUTION' AND activity_key IS NOT NULL AND activity_key ~ '^[a-z0-9]+(-[a-z0-9]+)*$')
        OR (kind = 'EXTRA' AND activity_key IS NULL)
    ),
    CONSTRAINT tour_option_kind_check CHECK (kind IN ('SUBSTITUTION', 'EXTRA')),
    CONSTRAINT tour_option_label_en_check CHECK (label_en ~ '[^[:space:]]'),
    CONSTRAINT tour_option_label_hy_check CHECK (label_hy ~ '[^[:space:]]'),
    CONSTRAINT tour_option_label_ru_check CHECK (label_ru ~ '[^[:space:]]'),
    CONSTRAINT tour_option_option_key_check CHECK (option_key ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT tour_option_pkey PRIMARY KEY (id),
    CONSTRAINT tour_option_public_id_key UNIQUE (public_id),
    CONSTRAINT tour_option_template_key_unique UNIQUE (tour_template_id, option_key),
    CONSTRAINT tour_option_tour_template_id_fkey FOREIGN KEY (tour_template_id)
        REFERENCES tour_template(id) ON DELETE CASCADE
);

CREATE TABLE tour_template_country (
    tour_template_id bigint NOT NULL,
    country_id bigint NOT NULL,
    CONSTRAINT tour_template_country_pkey PRIMARY KEY (tour_template_id, country_id),
    CONSTRAINT tour_template_country_country_id_fkey FOREIGN KEY (country_id)
        REFERENCES country(id) ON DELETE RESTRICT,
    CONSTRAINT tour_template_country_tour_template_id_fkey FOREIGN KEY (tour_template_id)
        REFERENCES tour_template(id) ON DELETE CASCADE
);

-- NO ACTION on the country assignment lets sibling cascades complete when deleting a tour.
CREATE TABLE tour_template_subregion (
    tour_template_id bigint NOT NULL,
    subregion_id bigint NOT NULL,
    country_id bigint NOT NULL,
    CONSTRAINT tour_template_subregion_pkey PRIMARY KEY (tour_template_id, subregion_id),
    CONSTRAINT tour_template_subregion_subregion_id_country_id_fkey FOREIGN KEY (subregion_id, country_id)
        REFERENCES subregion(id, country_id) ON DELETE RESTRICT,
    CONSTRAINT tour_template_subregion_tour_template_id_country_id_fkey FOREIGN KEY (tour_template_id, country_id)
        REFERENCES tour_template_country(tour_template_id, country_id) ON DELETE NO ACTION,
    CONSTRAINT tour_template_subregion_tour_template_id_fkey FOREIGN KEY (tour_template_id)
        REFERENCES tour_template(id) ON DELETE CASCADE
);

CREATE TABLE questionnaire_definition (
    id smallint NOT NULL,
    available boolean NOT NULL,
    revision bigint NOT NULL,
    CONSTRAINT questionnaire_definition_id_check CHECK (id = 1),
    CONSTRAINT questionnaire_definition_revision_check CHECK (revision >= 1),
    CONSTRAINT questionnaire_definition_pkey PRIMARY KEY (id)
);

CREATE TABLE questionnaire_question (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    question_key varchar(100) NOT NULL,
    category varchar(16) NOT NULL,
    answer_type varchar(20) NOT NULL,
    display_order integer NOT NULL,
    active boolean NOT NULL,
    required boolean NOT NULL,
    prompt_hy text NOT NULL,
    prompt_en text NOT NULL,
    prompt_ru text NOT NULL,
    CONSTRAINT questionnaire_question_answer_type_check CHECK (answer_type IN ('SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'DATE_OR_MONTH')),
    CONSTRAINT questionnaire_question_category_check
        CHECK (category IN ('INTEREST', 'PACE', 'BUDGET_BAND', 'GROUP_TYPE', 'REGION', 'TRAVEL_DATES')),
    CONSTRAINT questionnaire_question_display_order_check CHECK (display_order >= 0),
    CONSTRAINT questionnaire_question_prompt_en_check CHECK (prompt_en ~ '[^[:space:]]'),
    CONSTRAINT questionnaire_question_prompt_hy_check CHECK (prompt_hy ~ '[^[:space:]]'),
    CONSTRAINT questionnaire_question_prompt_ru_check CHECK (prompt_ru ~ '[^[:space:]]'),
    CONSTRAINT questionnaire_question_question_key_check CHECK (question_key ~ '[^[:space:]]'),
    CONSTRAINT questionnaire_question_pkey PRIMARY KEY (id),
    CONSTRAINT questionnaire_question_public_id_key UNIQUE (public_id),
    CONSTRAINT questionnaire_question_question_key_key UNIQUE (question_key)
);

CREATE TABLE questionnaire_option (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    question_id bigint NOT NULL,
    option_key varchar(100) NOT NULL,
    display_order integer NOT NULL,
    label_hy text NOT NULL,
    label_en text NOT NULL,
    label_ru text NOT NULL,
    active boolean DEFAULT true NOT NULL,
    target_region_id bigint,
    target_country_id bigint,
    target_subregion_id bigint,
    CONSTRAINT questionnaire_option_display_order_check CHECK (display_order >= 0),
    CONSTRAINT questionnaire_option_label_en_check CHECK (label_en ~ '[^[:space:]]'),
    CONSTRAINT questionnaire_option_label_hy_check CHECK (label_hy ~ '[^[:space:]]'),
    CONSTRAINT questionnaire_option_label_ru_check CHECK (label_ru ~ '[^[:space:]]'),
    CONSTRAINT questionnaire_option_no_preference_empty CHECK (
        option_key <> 'no-preference'
        OR num_nonnulls(target_region_id, target_country_id, target_subregion_id) = 0
    ),
    CONSTRAINT questionnaire_option_option_key_check CHECK (option_key ~ '[^[:space:]]'),
    CONSTRAINT questionnaire_option_single_target CHECK (num_nonnulls(target_region_id, target_country_id, target_subregion_id) <= 1),
    CONSTRAINT questionnaire_option_pkey PRIMARY KEY (id),
    CONSTRAINT questionnaire_option_public_id_key UNIQUE (public_id),
    CONSTRAINT questionnaire_option_question_id_option_key_key UNIQUE (question_id, option_key),
    CONSTRAINT questionnaire_option_question_id_fkey FOREIGN KEY (question_id)
        REFERENCES questionnaire_question(id) ON DELETE CASCADE,
    CONSTRAINT questionnaire_option_target_country_id_fkey FOREIGN KEY (target_country_id)
        REFERENCES country(id) ON DELETE RESTRICT,
    CONSTRAINT questionnaire_option_target_region_id_fkey FOREIGN KEY (target_region_id)
        REFERENCES region(id) ON DELETE RESTRICT,
    CONSTRAINT questionnaire_option_target_subregion_id_fkey FOREIGN KEY (target_subregion_id)
        REFERENCES subregion(id) ON DELETE RESTRICT
);

CREATE TABLE questionnaire_profile_mapping (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    option_id bigint NOT NULL,
    category varchar(16) NOT NULL,
    tag_key varchar(100) NOT NULL,
    weight numeric,
    CONSTRAINT questionnaire_profile_mapping_weight_check CHECK ((weight >= 0) AND (weight < 'Infinity'::numeric)),
    CONSTRAINT questionnaire_profile_mapping_option_id_category_tag_key_key UNIQUE (option_id, category, tag_key),
    CONSTRAINT questionnaire_profile_mapping_pkey PRIMARY KEY (id),
    CONSTRAINT questionnaire_profile_mapping_public_id_key UNIQUE (public_id),
    CONSTRAINT questionnaire_profile_mapping_option_id_fkey FOREIGN KEY (option_id)
        REFERENCES questionnaire_option(id) ON DELETE CASCADE,
    CONSTRAINT questionnaire_profile_mapping_tag_key_fkey FOREIGN KEY (tag_key)
        REFERENCES tag(code)
);

CREATE TABLE questionnaire_scoring_weight (
    category varchar(16) NOT NULL,
    tag_key varchar(100) NOT NULL,
    weight numeric NOT NULL,
    CONSTRAINT questionnaire_scoring_weight_weight_check CHECK ((weight >= 0) AND (weight < 'Infinity'::numeric)),
    CONSTRAINT questionnaire_scoring_weight_pkey PRIMARY KEY (category, tag_key),
    CONSTRAINT questionnaire_scoring_weight_tag_key_fkey FOREIGN KEY (tag_key)
        REFERENCES tag(code)
);

CREATE TABLE questionnaire_journey (
    id bigint GENERATED ALWAYS AS IDENTITY,
    opaque_id uuid NOT NULL,
    started_at timestamptz NOT NULL,
    completed_at timestamptz,
    zero_match boolean,
    archived_conversion boolean DEFAULT false NOT NULL,
    archived_booking boolean DEFAULT false NOT NULL,
    CONSTRAINT questionnaire_journey_completion CHECK (
        (completed_at IS NULL) = (zero_match IS NULL) AND completed_at >= started_at
    ),
    CONSTRAINT questionnaire_journey_opaque_id_key UNIQUE (opaque_id),
    CONSTRAINT questionnaire_journey_pkey PRIMARY KEY (id)
);

CREATE TABLE service_template (
    id bigint GENERATED BY DEFAULT AS IDENTITY,
    public_id uuid NOT NULL,
    service_key text NOT NULL,
    display_order integer NOT NULL,
    created_by bigint,
    CONSTRAINT service_template_service_key_check CHECK (service_key ~ '[^[:space:]]'),
    CONSTRAINT service_template_pkey PRIMARY KEY (id),
    CONSTRAINT service_template_public_id_key UNIQUE (public_id),
    CONSTRAINT service_template_service_key_key UNIQUE (service_key),
    CONSTRAINT service_template_created_by_fkey FOREIGN KEY (created_by)
        REFERENCES staff_account(id) ON DELETE RESTRICT
);

CREATE TABLE service_translation (
    id bigint GENERATED BY DEFAULT AS IDENTITY,
    service_template_id bigint NOT NULL,
    language varchar(2) NOT NULL,
    status varchar(9) DEFAULT 'DRAFT' NOT NULL,
    title text,
    summary text,
    description text,
    call_to_action text,
    CONSTRAINT service_translation_check CHECK (status <> 'PUBLISHED' OR (
        title IS NOT NULL AND title ~ '[^[:space:]]'
        AND summary IS NOT NULL AND summary ~ '[^[:space:]]'
        AND description IS NOT NULL AND description ~ '[^[:space:]]'
        AND call_to_action IS NOT NULL AND call_to_action ~ '[^[:space:]]'
    )),
    CONSTRAINT service_translation_language_check CHECK (language IN ('HY', 'EN', 'RU')),
    CONSTRAINT service_translation_status_check CHECK (status IN ('DRAFT', 'PUBLISHED', 'WITHDRAWN')),
    CONSTRAINT service_translation_pkey PRIMARY KEY (id),
    CONSTRAINT service_translation_service_template_id_language_key UNIQUE (service_template_id, language),
    CONSTRAINT service_translation_service_template_id_fkey FOREIGN KEY (service_template_id)
        REFERENCES service_template(id) ON DELETE CASCADE
);

CREATE TABLE blog_article (
    id bigint GENERATED BY DEFAULT AS IDENTITY,
    public_id uuid NOT NULL,
    article_date date NOT NULL,
    created_by bigint,
    CONSTRAINT blog_article_pkey PRIMARY KEY (id),
    CONSTRAINT blog_article_public_id_key UNIQUE (public_id),
    CONSTRAINT blog_article_created_by_fkey FOREIGN KEY (created_by)
        REFERENCES staff_account(id) ON DELETE RESTRICT
);

CREATE TABLE blog_translation (
    id bigint GENERATED BY DEFAULT AS IDENTITY,
    blog_article_id bigint NOT NULL,
    language varchar(2) NOT NULL,
    status varchar(9) DEFAULT 'DRAFT' NOT NULL,
    title text,
    summary text,
    body text,
    CONSTRAINT blog_translation_check CHECK (status <> 'PUBLISHED' OR (
        title IS NOT NULL AND title ~ '[^[:space:]]'
        AND summary IS NOT NULL AND summary ~ '[^[:space:]]'
        AND body IS NOT NULL AND body ~ '[^[:space:]]'
    )),
    CONSTRAINT blog_translation_language_check CHECK (language IN ('HY', 'EN', 'RU')),
    CONSTRAINT blog_translation_status_check CHECK (status IN ('DRAFT', 'PUBLISHED', 'WITHDRAWN')),
    CONSTRAINT blog_translation_blog_article_id_language_key UNIQUE (blog_article_id, language),
    CONSTRAINT blog_translation_pkey PRIMARY KEY (id),
    CONSTRAINT blog_translation_blog_article_id_fkey FOREIGN KEY (blog_article_id)
        REFERENCES blog_article(id) ON DELETE CASCADE
);

CREATE TABLE site_page (
    page_key varchar(8) NOT NULL,
    email text,
    phone text,
    telegram text,
    whatsapp text,
    CONSTRAINT site_page_check CHECK (page_key = 'contacts' OR (
        email IS NULL AND phone IS NULL AND telegram IS NULL AND whatsapp IS NULL
    )),
    CONSTRAINT site_page_page_key_check CHECK (page_key IN ('about', 'contacts')),
    CONSTRAINT site_page_pkey PRIMARY KEY (page_key)
);

CREATE TABLE site_page_translation (
    id bigint GENERATED BY DEFAULT AS IDENTITY,
    page_key varchar(8) NOT NULL,
    language varchar(2) NOT NULL,
    status varchar(9) DEFAULT 'DRAFT' NOT NULL,
    title text,
    curators text,
    selection text,
    intro text,
    address text,
    hours text,
    CONSTRAINT site_page_translation_check CHECK (status <> 'PUBLISHED' OR (
        title IS NOT NULL AND title ~ '[^[:space:]]'
        AND (page_key <> 'about' OR (
            curators IS NOT NULL AND curators ~ '[^[:space:]]'
            AND selection IS NOT NULL AND selection ~ '[^[:space:]]'
        ))
        AND (page_key <> 'contacts' OR (intro IS NOT NULL AND intro ~ '[^[:space:]]'))
    )),
    CONSTRAINT site_page_translation_language_check CHECK (language IN ('HY', 'EN', 'RU')),
    CONSTRAINT site_page_translation_status_check CHECK (status IN ('DRAFT', 'PUBLISHED', 'WITHDRAWN')),
    CONSTRAINT site_page_translation_page_key_language_key UNIQUE (page_key, language),
    CONSTRAINT site_page_translation_pkey PRIMARY KEY (id),
    CONSTRAINT site_page_translation_page_key_fkey FOREIGN KEY (page_key)
        REFERENCES site_page(page_key)
);

CREATE TABLE inquiry (
    id bigint GENERATED ALWAYS AS IDENTITY,
    public_id uuid NOT NULL,
    submission_uuid uuid NOT NULL,
    traveler_name text NOT NULL,
    assigned_staff_id bigint,
    status text DEFAULT 'queued' NOT NULL,
    closed_at timestamptz,
    tour_template_id bigint,
    questionnaire_completion_id uuid,
    service_id bigint,
    CONSTRAINT inquiry_service_or_tour CHECK ((service_id IS NULL) OR (tour_template_id IS NULL)),
    CONSTRAINT inquiry_pkey PRIMARY KEY (id),
    CONSTRAINT inquiry_public_id_key UNIQUE (public_id),
    CONSTRAINT inquiry_submission_uuid_key UNIQUE (submission_uuid),
    CONSTRAINT inquiry_assigned_staff_id_fkey FOREIGN KEY (assigned_staff_id)
        REFERENCES staff_account(id),
    CONSTRAINT inquiry_questionnaire_completion_id_fkey FOREIGN KEY (questionnaire_completion_id)
        REFERENCES questionnaire_journey(opaque_id),
    CONSTRAINT inquiry_service_id_fkey FOREIGN KEY (service_id)
        REFERENCES service_template(id) ON DELETE RESTRICT,
    CONSTRAINT inquiry_tour_template_id_fkey FOREIGN KEY (tour_template_id)
        REFERENCES tour_template(id) ON DELETE RESTRICT
);

CREATE TABLE inquiry_contact (
    inquiry_id bigint NOT NULL,
    method text NOT NULL,
    contact_value text NOT NULL,
    CONSTRAINT inquiry_contact_method_check CHECK (method IN ('EMAIL', 'TELEGRAM', 'TELEGRAM_PHONE', 'WHATSAPP', 'PHONE')),
    CONSTRAINT inquiry_contact_pkey PRIMARY KEY (inquiry_id),
    CONSTRAINT inquiry_contact_inquiry_id_fkey FOREIGN KEY (inquiry_id)
        REFERENCES inquiry(id) ON DELETE CASCADE
);

CREATE TABLE inquiry_consent (
    inquiry_id bigint NOT NULL,
    consented_at timestamptz NOT NULL,
    notice_version integer NOT NULL,
    CONSTRAINT inquiry_consent_notice_version_check CHECK (notice_version > 0),
    CONSTRAINT inquiry_consent_pkey PRIMARY KEY (inquiry_id),
    CONSTRAINT inquiry_consent_inquiry_id_fkey FOREIGN KEY (inquiry_id)
        REFERENCES inquiry(id) ON DELETE CASCADE
);

CREATE TABLE inquiry_snapshot (
    inquiry_id bigint NOT NULL,
    schema_version integer NOT NULL,
    payload jsonb NOT NULL,
    CONSTRAINT inquiry_snapshot_payload_check CHECK (jsonb_typeof(payload) = 'object'),
    CONSTRAINT inquiry_snapshot_schema_version_check CHECK (schema_version >= 5),
    CONSTRAINT inquiry_snapshot_pkey PRIMARY KEY (inquiry_id),
    CONSTRAINT inquiry_snapshot_inquiry_id_fkey FOREIGN KEY (inquiry_id)
        REFERENCES inquiry(id) ON DELETE CASCADE
);

CREATE TABLE lead_notification (
    inquiry_id bigint NOT NULL,
    delivery_state text DEFAULT 'pending' NOT NULL,
    attempt_count integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamptz,
    lease_token uuid,
    lease_expires_at timestamptz,
    CONSTRAINT lead_notification_attempt_count_check CHECK (attempt_count BETWEEN 0 AND 5),
    CONSTRAINT lead_notification_check CHECK ((delivery_state = 'pending') = (next_attempt_at IS NOT NULL)),
    CONSTRAINT lead_notification_check1 CHECK ((delivery_state = 'in_flight') = (lease_token IS NOT NULL)),
    CONSTRAINT lead_notification_check2 CHECK ((delivery_state = 'in_flight') = (lease_expires_at IS NOT NULL)),
    CONSTRAINT lead_notification_check3 CHECK ((delivery_state <> 'pending') OR (attempt_count < 5)),
    CONSTRAINT lead_notification_check4 CHECK ((delivery_state <> 'terminal_failure') OR (attempt_count = 5)),
    CONSTRAINT lead_notification_check5 CHECK ((delivery_state NOT IN ('in_flight', 'sent')) OR (attempt_count > 0)),
    CONSTRAINT lead_notification_delivery_state_check CHECK (delivery_state IN ('pending', 'in_flight', 'sent', 'terminal_failure')),
    CONSTRAINT lead_notification_pkey PRIMARY KEY (inquiry_id),
    CONSTRAINT lead_notification_inquiry_id_fkey FOREIGN KEY (inquiry_id)
        REFERENCES inquiry(id) ON DELETE CASCADE
);

CREATE INDEX blog_article_created_by_idx ON blog_article (created_by);

CREATE INDEX blog_translation_visibility_idx ON blog_translation (language, status);

CREATE INDEX country_created_by_idx ON country (created_by);

CREATE INDEX lead_notification_due ON lead_notification (next_attempt_at, inquiry_id)
    WHERE delivery_state = 'pending';

CREATE INDEX lead_notification_expired ON lead_notification (lease_expires_at)
    WHERE delivery_state = 'in_flight';

CREATE INDEX region_created_by_idx ON region (created_by);

CREATE INDEX service_template_created_by_idx ON service_template (created_by);

CREATE INDEX service_translation_visibility_idx ON service_translation (language, status);

CREATE INDEX subregion_created_by_idx ON subregion (created_by);

CREATE INDEX tour_template_country_country_idx ON tour_template_country (country_id, tour_template_id);

CREATE INDEX tour_template_created_by_idx ON tour_template (created_by);

CREATE INDEX tour_template_subregion_subregion_idx ON tour_template_subregion (subregion_id, tour_template_id);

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

CREATE TRIGGER tour_template_subregion_country
    BEFORE INSERT OR UPDATE OF subregion_id, country_id ON tour_template_subregion
    FOR EACH ROW EXECUTE FUNCTION tour_template_subregion_set_country();

CREATE TRIGGER questionnaire_option_target_question
    BEFORE INSERT OR UPDATE OF question_id, target_region_id, target_country_id, target_subregion_id
    ON questionnaire_option
    FOR EACH ROW EXECUTE FUNCTION questionnaire_check_option_target();

-- Fixed identities and the unavailable questionnaire definition.
INSERT INTO tag_type (code) VALUES ('INTEREST'), ('PACE'), ('BUDGET_BAND'), ('GROUP_TYPE');

INSERT INTO tag (public_id, code, category, label_hy, label_en, label_ru)
VALUES (gen_random_uuid(), 'relaxed', 'PACE', 'Հանգիստ', 'Relaxed', 'Спокойный'),
       (gen_random_uuid(), 'moderate', 'PACE', 'Չափավոր', 'Moderate', 'Умеренный'),
       (gen_random_uuid(), 'active', 'PACE', 'Ակտիվ', 'Active', 'Активный');

INSERT INTO site_page (page_key) VALUES ('about'), ('contacts');

INSERT INTO questionnaire_definition (id, available, revision) VALUES (1, false, 1);

CREATE TABLE media_image (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    public_id uuid NOT NULL,
    blog_article_id bigint REFERENCES blog_article(id) ON DELETE CASCADE,
    service_template_id bigint REFERENCES service_template(id) ON DELETE CASCADE,
    tour_template_id bigint REFERENCES tour_template(id) ON DELETE CASCADE,
    country_id bigint REFERENCES country(id) ON DELETE CASCADE,
    role varchar(5) NOT NULL CHECK (role IN ('COVER', 'BODY')),
    display_order integer NOT NULL DEFAULT 0,
    upload_byte_count integer NOT NULL CHECK (upload_byte_count BETWEEN 1 AND 5242880),
    source_sha256 varchar(64) NOT NULL CHECK (source_sha256 ~ '^[0-9a-f]{64}$'),
    created_at timestamptz NOT NULL,
    modified_at timestamptz NOT NULL,
    CONSTRAINT media_image_public_id_key UNIQUE (public_id),
    CONSTRAINT media_image_blog_body_order UNIQUE (blog_article_id, role, display_order)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT media_image_service_body_order UNIQUE (service_template_id, role, display_order)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT media_image_tour_body_order UNIQUE (tour_template_id, role, display_order)
        DEFERRABLE INITIALLY DEFERRED,
    CHECK (num_nonnulls(blog_article_id, service_template_id, tour_template_id, country_id) = 1),
    CHECK (country_id IS NULL OR role = 'COVER'),
    CHECK ((role = 'COVER' AND display_order = 0) OR (role = 'BODY' AND display_order BETWEEN 0 AND 11))
);

CREATE UNIQUE INDEX media_image_blog_cover ON media_image (blog_article_id)
    WHERE role = 'COVER' AND blog_article_id IS NOT NULL;
CREATE UNIQUE INDEX media_image_service_cover ON media_image (service_template_id)
    WHERE role = 'COVER' AND service_template_id IS NOT NULL;
CREATE UNIQUE INDEX media_image_tour_cover ON media_image (tour_template_id)
    WHERE role = 'COVER' AND tour_template_id IS NOT NULL;
CREATE UNIQUE INDEX media_image_country_cover ON media_image (country_id)
    WHERE role = 'COVER' AND country_id IS NOT NULL;

CREATE TABLE media_variant_payload (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    image_id bigint NOT NULL REFERENCES media_image(id) ON DELETE CASCADE,
    content_type varchar(10) NOT NULL DEFAULT 'image/jpeg' CHECK (content_type = 'image/jpeg'),
    width integer NOT NULL CHECK (width BETWEEN 1 AND 1280),
    height integer NOT NULL CHECK (height BETWEEN 1 AND 1600),
    byte_count integer NOT NULL CHECK (byte_count BETWEEN 1 AND 204800),
    sha256 varchar(64) NOT NULL CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    bytes bytea NOT NULL CHECK (octet_length(bytes) = byte_count),
    UNIQUE (image_id, id)
);

CREATE TABLE media_variant (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    image_id bigint NOT NULL REFERENCES media_image(id) ON DELETE CASCADE,
    kind varchar(12) NOT NULL CHECK (kind IN ('SMALL', 'CARD', 'DETAIL', 'INLINE_SMALL', 'INLINE')),
    quality integer NOT NULL CHECK (quality IN (85, 80, 75, 70)),
    modified_at timestamptz NOT NULL,
    payload_id bigint NOT NULL,
    UNIQUE (image_id, kind),
    FOREIGN KEY (image_id, payload_id) REFERENCES media_variant_payload(image_id, id)
        ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED
);

CREATE TABLE media_translation (
    image_id bigint NOT NULL REFERENCES media_image(id) ON DELETE CASCADE,
    language varchar(2) NOT NULL CHECK (language IN ('HY', 'EN', 'RU')),
    alt_text varchar(250) NOT NULL DEFAULT '',
    caption varchar(500),
    PRIMARY KEY (image_id, language)
);
