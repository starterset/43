ALTER TABLE inquiry
    ADD COLUMN service_id bigint REFERENCES service_template (id) ON DELETE RESTRICT,
    ADD CONSTRAINT inquiry_service_or_tour CHECK (service_id IS NULL OR tour_template_id IS NULL);
