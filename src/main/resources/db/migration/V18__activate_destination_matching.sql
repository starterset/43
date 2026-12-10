LOCK TABLE
    region,
    country,
    subregion,
    tour_template,
    tour_template_country,
    tour_template_subregion,
    tag,
    tour_template_tag,
    legacy_region_mapping,
    questionnaire_question,
    questionnaire_option,
    questionnaire_profile_mapping,
    questionnaire_scoring_weight
IN EXCLUSIVE MODE;

DO $$
DECLARE
    fresh_empty_catalog boolean;
BEGIN
    SELECT NOT EXISTS (SELECT 1 FROM region)
           AND NOT EXISTS (SELECT 1 FROM country)
           AND NOT EXISTS (SELECT 1 FROM subregion)
           AND NOT EXISTS (
               SELECT 1
               FROM tour_template_tag tt
               JOIN tag t ON t.id = tt.tag_id
               WHERE t.category = 'REGION'
           )
           AND NOT EXISTS (
               SELECT 1
               FROM tag t
               WHERE t.category = 'REGION'
                 AND t.code NOT IN ('lori-region', 'tavush-region')
           )
           AND NOT EXISTS (
               SELECT 1
               FROM legacy_region_mapping m
               WHERE m.resolved
           )
    INTO fresh_empty_catalog;

    IF fresh_empty_catalog THEN
        UPDATE questionnaire_option o
        SET active = false
        FROM questionnaire_question q
        WHERE q.id = o.question_id
          AND q.question_key = 'traveler-region'
          AND o.option_key <> 'no-preference'
          AND num_nonnulls(o.target_region_id, o.target_country_id, o.target_subregion_id) = 0;
        RETURN;
    END IF;

    IF EXISTS (
        SELECT 1
        FROM tag t
        LEFT JOIN legacy_region_mapping m ON m.tag_id = t.id
        WHERE t.category = 'REGION'
          AND COALESCE(m.resolved, false) = false
    ) THEN
        RAISE EXCEPTION 'Unresolved legacy region mappings block geographic matching cutover';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM tour_template_tag tt
        JOIN tag t ON t.id = tt.tag_id
        JOIN legacy_region_mapping m ON m.tag_id = t.id
        WHERE t.category = 'REGION'
          AND m.too_broad
          AND (
              (m.target_region_id IS NOT NULL AND NOT EXISTS (
                  SELECT 1
                  FROM tour_template_country tc
                  JOIN country c ON c.id = tc.country_id
                  WHERE tc.tour_template_id = tt.tour_template_id
                    AND c.region_id = m.target_region_id
              ))
              OR (m.target_region_id IS NULL AND NOT EXISTS (
                  SELECT 1
                  FROM tour_template_country tc
                  WHERE tc.tour_template_id = tt.tour_template_id
              ))
          )
    ) THEN
        RAISE EXCEPTION 'Tours with broad legacy region tags require assigned countries before cutover';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM questionnaire_option o
        JOIN questionnaire_question q ON q.id = o.question_id
        WHERE q.question_key = 'traveler-region'
          AND o.active
          AND o.option_key <> 'no-preference'
          AND num_nonnulls(o.target_region_id, o.target_country_id, o.target_subregion_id) = 0
          AND (
              SELECT count(*)
              FROM questionnaire_profile_mapping pm
              JOIN tag t ON t.code = pm.tag_key AND t.category = pm.category
              JOIN legacy_region_mapping m ON m.tag_id = t.id
              WHERE pm.option_id = o.id
                AND pm.category = 'REGION'
                AND m.resolved
                AND num_nonnulls(m.target_region_id, m.target_country_id, m.target_subregion_id) = 1
          ) <> 1
    ) THEN
        RAISE EXCEPTION 'Active traveler-region options require a concrete geographic target before cutover';
    END IF;

    INSERT INTO tour_template_country (tour_template_id, country_id)
    SELECT DISTINCT tt.tour_template_id,
           COALESCE(m.target_country_id, s.country_id)
    FROM tour_template_tag tt
    JOIN tag t ON t.id = tt.tag_id
    JOIN legacy_region_mapping m ON m.tag_id = t.id
    LEFT JOIN subregion s ON s.id = m.target_subregion_id
    WHERE t.category = 'REGION'
      AND COALESCE(m.target_country_id, s.country_id) IS NOT NULL
    ON CONFLICT (tour_template_id, country_id) DO NOTHING;

    INSERT INTO tour_template_subregion (tour_template_id, subregion_id)
    SELECT DISTINCT tt.tour_template_id, m.target_subregion_id
    FROM tour_template_tag tt
    JOIN tag t ON t.id = tt.tag_id
    JOIN legacy_region_mapping m ON m.tag_id = t.id
    WHERE t.category = 'REGION'
      AND m.target_subregion_id IS NOT NULL
    ON CONFLICT (tour_template_id, subregion_id) DO NOTHING;

    UPDATE questionnaire_option o
    SET target_region_id = resolved.target_region_id,
        target_country_id = resolved.target_country_id,
        target_subregion_id = resolved.target_subregion_id
    FROM (
        SELECT pm.option_id,
               m.target_region_id,
               m.target_country_id,
               m.target_subregion_id
        FROM questionnaire_profile_mapping pm
        JOIN tag t ON t.code = pm.tag_key AND t.category = pm.category
        JOIN legacy_region_mapping m ON m.tag_id = t.id
        WHERE pm.category = 'REGION'
          AND m.resolved
          AND num_nonnulls(m.target_region_id, m.target_country_id, m.target_subregion_id) = 1
    ) resolved,
    questionnaire_question q
    WHERE o.id = resolved.option_id
      AND q.id = o.question_id
      AND q.question_key = 'traveler-region'
      AND o.active
      AND o.option_key <> 'no-preference'
      AND num_nonnulls(o.target_region_id, o.target_country_id, o.target_subregion_id) = 0;
END;
$$;
