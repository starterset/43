ALTER TABLE tour_template ALTER COLUMN pace DROP NOT NULL;

ALTER TABLE tag
    ADD COLUMN category varchar(16),
    ADD COLUMN label_hy text,
    ADD COLUMN label_en text,
    ADD COLUMN label_ru text;

-- V4 had no category or label data. Preserve the existing keys and foreign keys.
UPDATE tag
SET category = 'INTEREST',
    label_hy = CASE WHEN code = 'hiking' THEN 'Արշավներ'
                    WHEN code ~ '[^[:space:]]' THEN code ELSE 'Tag ' || id END,
    label_en = CASE WHEN code = 'hiking' THEN 'Hiking'
                    WHEN code ~ '[^[:space:]]' THEN code ELSE 'Tag ' || id END,
    label_ru = CASE WHEN code = 'hiking' THEN 'Пешие походы'
                    WHEN code ~ '[^[:space:]]' THEN code ELSE 'Tag ' || id END;

INSERT INTO tag (code, category, label_hy, label_en, label_ru)
VALUES ('relaxed', 'PACE', 'Հանգիստ', 'Relaxed', 'Спокойный'),
       ('moderate', 'PACE', 'Չափավոր', 'Moderate', 'Умеренный'),
       ('active', 'PACE', 'Ակտիվ', 'Active', 'Активный')
ON CONFLICT (code) DO UPDATE
SET category = EXCLUDED.category,
    label_hy = EXCLUDED.label_hy,
    label_en = EXCLUDED.label_en,
    label_ru = EXCLUDED.label_ru;

ALTER TABLE tag
    ALTER COLUMN category SET NOT NULL,
    ALTER COLUMN label_hy SET NOT NULL,
    ALTER COLUMN label_en SET NOT NULL,
    ALTER COLUMN label_ru SET NOT NULL,
    ADD CONSTRAINT tag_category_values
        CHECK (category IN ('INTEREST', 'PACE', 'BUDGET_BAND', 'GROUP_TYPE', 'REGION')),
    ADD CONSTRAINT tag_pace_keys
        CHECK ((category = 'PACE') = (code IN ('relaxed', 'moderate', 'active'))),
    ADD CONSTRAINT tag_nonblank_labels
        CHECK (label_hy ~ '[^[:space:]]' AND label_en ~ '[^[:space:]]' AND label_ru ~ '[^[:space:]]');
