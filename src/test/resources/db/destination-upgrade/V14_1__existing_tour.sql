WITH legacy_tour AS (
    INSERT INTO tour_template (pace) VALUES ('RELAXED') RETURNING id
)
INSERT INTO tour_translation (
    tour_template_id, language, status, title, summary, whom_it_suits, signature_experience, itinerary
)
SELECT id, 'EN', 'PUBLISHED', 'Legacy tour', 'Summary', 'Audience', 'Experience', 'Itinerary'
FROM legacy_tour;
