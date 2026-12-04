ALTER TABLE inquiry
    ADD COLUMN questionnaire_completion_id uuid REFERENCES questionnaire_journey (opaque_id);
