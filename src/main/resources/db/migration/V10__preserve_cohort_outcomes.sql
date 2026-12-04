ALTER TABLE questionnaire_journey
    ADD COLUMN archived_conversion boolean NOT NULL DEFAULT false,
    ADD COLUMN archived_booking boolean NOT NULL DEFAULT false;
