INSERT INTO tag (id, code, category, label_hy, label_en, label_ru) OVERRIDING SYSTEM VALUE
VALUES (101, 'cultural-heritage', 'REGION', 'HY', 'Existing region', 'RU'),
       (102, 'natural-landscapes', 'REGION', 'HY', 'Existing region', 'RU'),
       (103, 'local-cuisine', 'REGION', 'HY', 'Existing region', 'RU'),
       (104, 'cultural-heritage-1', 'REGION', 'HY', 'Existing region', 'RU'),
       (105, 'standard-budget', 'BUDGET_BAND', 'HY', 'Existing budget', 'RU');

INSERT INTO tour_template (id, pace) OVERRIDING SYSTEM VALUE VALUES (101, 'RELAXED');
INSERT INTO tour_template_tag (tour_template_id, tag_id)
VALUES (101, 101), (101, 102), (101, 103), (101, 104), (101, 105);
