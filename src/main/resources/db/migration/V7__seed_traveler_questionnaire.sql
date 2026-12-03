INSERT INTO questionnaire_question
    (question_key, category, answer_type, display_order, active, required, prompt_hy, prompt_en, prompt_ru)
VALUES
    ('traveler-interests', 'INTEREST', 'MULTIPLE_CHOICE', 10, true, true,
     'Ի՞նչ եք սիրում անել ճանապարհորդելիս։', 'What do you enjoy when you travel?', 'Что вам нравится делать в путешествиях?'),
    ('traveler-pace', 'PACE', 'SINGLE_CHOICE', 20, true, false,
     'Ի՞նչ տեմպ եք նախընտրում։', 'What pace do you prefer?', 'Какой темп вы предпочитаете?'),
    ('traveler-budget', 'BUDGET_BAND', 'SINGLE_CHOICE', 30, true, false,
     'Ո՞ր բյուջեն է ձեզ հարմար։', 'What budget suits you?', 'Какой бюджет вам подходит?'),
    ('traveler-group', 'GROUP_TYPE', 'SINGLE_CHOICE', 40, true, true,
     'Ո՞ւմ հետ եք ճանապարհորդում։', 'Who are you traveling with?', 'С кем вы путешествуете?'),
    ('traveler-region', 'REGION', 'SINGLE_CHOICE', 50, true, true,
     'Ո՞ր մարզն եք ուզում այցելել։', 'Which region would you like to visit?', 'Какой регион вы хотите посетить?'),
    ('traveler-dates', 'TRAVEL_DATES', 'DATE_OR_MONTH', 60, true, false,
     'Ե՞րբ եք ուզում ճանապարհորդել։', 'When would you like to travel?', 'Когда вы хотите отправиться в путешествие?');

INSERT INTO questionnaire_option (question_id, option_key, display_order, label_hy, label_en, label_ru)
SELECT id, 'no-preference', 50, 'Նախապատվություն չունեմ', 'No preference', 'Без предпочтений'
FROM questionnaire_question
WHERE question_key IN ('traveler-group', 'traveler-region');

-- Keep public answer keys stable even when an older catalog uses one as a different kind of tag.
DO $$
DECLARE
    seed record;
    question questionnaire_question%ROWTYPE;
    selected_tag tag%ROWTYPE;
    candidate_code text;
    suffix integer;
    new_option_id bigint;
BEGIN
    FOR seed IN
        SELECT * FROM (VALUES
            ('traveler-interests', 'cultural-heritage', 10, 'Մշակութային ժառանգություն', 'Cultural heritage', 'Культурное наследие'),
            ('traveler-interests', 'natural-landscapes', 20, 'Բնապատկերներ', 'Natural landscapes', 'Природные пейзажи'),
            ('traveler-interests', 'local-cuisine', 30, 'Տեղական խոհանոց', 'Local cuisine', 'Местная кухня'),
            ('traveler-budget', 'economy-budget', 10, 'Խնայող', 'Economy', 'Экономный'),
            ('traveler-budget', 'standard-budget', 20, 'Միջին', 'Midrange', 'Средний'),
            ('traveler-budget', 'premium-budget', 30, 'Բարձր', 'Premium', 'Премиум'),
            ('traveler-group', 'solo-travel', 10, 'Մենակ', 'Solo', 'В одиночку'),
            ('traveler-group', 'couples-travel', 20, 'Զույգով', 'As a couple', 'Вдвоём'),
            ('traveler-group', 'family-travel', 30, 'Ընտանիքով', 'With family', 'С семьёй'),
            ('traveler-group', 'small-group-travel', 40, 'Փոքր խմբով', 'With a small group', 'Небольшой группой'),
            ('traveler-region', 'lori-region', 10, 'Լոռի', 'Lori', 'Лори'),
            ('traveler-region', 'tavush-region', 20, 'Տավուշ', 'Tavush', 'Тавуш'),
            ('traveler-pace', 'relaxed', 10, NULL, NULL, NULL),
            ('traveler-pace', 'moderate', 20, NULL, NULL, NULL),
            ('traveler-pace', 'active', 30, NULL, NULL, NULL)
        ) AS seeds(question_key, option_key, position, label_hy, label_en, label_ru)
    LOOP
        SELECT q.* INTO STRICT question FROM questionnaire_question q WHERE q.question_key = seed.question_key;
        SELECT t.* INTO selected_tag FROM tag t WHERE t.code = seed.option_key AND t.category = question.category;
        IF NOT FOUND THEN
            candidate_code := seed.option_key;
            suffix := 0;
            LOOP
                INSERT INTO tag (code, category, label_hy, label_en, label_ru)
                VALUES (candidate_code, question.category, seed.label_hy, seed.label_en, seed.label_ru)
                ON CONFLICT (code) DO NOTHING RETURNING * INTO selected_tag;
                EXIT WHEN FOUND;
                suffix := suffix + 1;
                candidate_code := seed.option_key || '-' || suffix;
            END LOOP;
        END IF;

        INSERT INTO questionnaire_option (question_id, option_key, display_order, label_hy, label_en, label_ru)
        VALUES (question.id, seed.option_key, seed.position, selected_tag.label_hy, selected_tag.label_en,
                selected_tag.label_ru)
        RETURNING id INTO new_option_id;
        INSERT INTO questionnaire_profile_mapping (option_id, category, tag_key, weight)
        VALUES (new_option_id, question.category, selected_tag.code, 1);
        IF question.category <> 'REGION' THEN
            INSERT INTO questionnaire_scoring_weight (category, tag_key, weight)
            VALUES (question.category, selected_tag.code, 1);
        END IF;
    END LOOP;
END;
$$;
