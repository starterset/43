CREATE TABLE questionnaire_definition (
    id smallint PRIMARY KEY CHECK (id = 1),
    available boolean NOT NULL,
    revision bigint NOT NULL CHECK (revision >= 1)
);

INSERT INTO questionnaire_definition (id, available, revision)
SELECT 1,
       (
           SELECT count(*) BETWEEN 6 AND 8
           FROM questionnaire_question q
           WHERE q.active
       )
       AND NOT EXISTS (
           SELECT 1
           FROM questionnaire_question q
           WHERE q.active
             AND q.required
             AND q.answer_type <> 'DATE_OR_MONTH'
             AND NOT EXISTS (
                 SELECT 1
                 FROM questionnaire_option o
                 WHERE o.question_id = q.id
                   AND o.active
             )
       )
       AND NOT EXISTS (
           SELECT 1
           FROM questionnaire_question q
           JOIN questionnaire_option o ON o.question_id = q.id
           WHERE q.active
             AND q.question_key = 'traveler-region'
             AND q.category = 'REGION'
             AND q.answer_type = 'SINGLE_CHOICE'
             AND o.active
             AND o.option_key <> 'no-preference'
             AND num_nonnulls(o.target_region_id, o.target_country_id, o.target_subregion_id) = 0
       ),
       1;
