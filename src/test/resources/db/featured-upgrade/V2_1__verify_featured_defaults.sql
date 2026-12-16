INSERT INTO tour_template (pace) VALUES ('ACTIVE');

DO $$
BEGIN
    IF (SELECT count(*) FROM tour_template WHERE featured IS FALSE) <> 2 THEN
        RAISE EXCEPTION 'Expected both the existing tour and the new tour to default to unfeatured';
    END IF;

    BEGIN
        INSERT INTO tour_template (featured) VALUES (NULL);
        RAISE EXCEPTION 'Expected featured to reject null';
    EXCEPTION WHEN not_null_violation THEN
        NULL;
    END;
END;
$$;
