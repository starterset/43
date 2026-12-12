ALTER TABLE tour_template
    ADD COLUMN created_by bigint REFERENCES staff_account (id) ON DELETE RESTRICT;

CREATE INDEX tour_template_created_by_idx ON tour_template (created_by);

ALTER TABLE region
    ADD COLUMN created_by bigint REFERENCES staff_account (id) ON DELETE RESTRICT;

CREATE INDEX region_created_by_idx ON region (created_by);

ALTER TABLE country
    ADD COLUMN created_by bigint REFERENCES staff_account (id) ON DELETE RESTRICT;

CREATE INDEX country_created_by_idx ON country (created_by);

ALTER TABLE subregion
    ADD COLUMN created_by bigint REFERENCES staff_account (id) ON DELETE RESTRICT;

CREATE INDEX subregion_created_by_idx ON subregion (created_by);

ALTER TABLE service_template
    ADD COLUMN created_by bigint REFERENCES staff_account (id) ON DELETE RESTRICT;

CREATE INDEX service_template_created_by_idx ON service_template (created_by);

ALTER TABLE blog_article
    ADD COLUMN created_by bigint REFERENCES staff_account (id) ON DELETE RESTRICT;

CREATE INDEX blog_article_created_by_idx ON blog_article (created_by);
