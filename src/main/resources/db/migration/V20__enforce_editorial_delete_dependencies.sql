-- Cascade owned tour children when a tour template is deleted; inquiry.tour_template_id remains ON DELETE RESTRICT.
ALTER TABLE tour_translation
    DROP CONSTRAINT tour_translation_tour_template_id_fkey,
    ADD CONSTRAINT tour_translation_tour_template_id_fkey
        FOREIGN KEY (tour_template_id) REFERENCES tour_template (id) ON DELETE CASCADE;

ALTER TABLE tour_template_tag
    DROP CONSTRAINT tour_template_tag_tour_template_id_fkey,
    ADD CONSTRAINT tour_template_tag_tour_template_id_fkey
        FOREIGN KEY (tour_template_id) REFERENCES tour_template (id) ON DELETE CASCADE;

ALTER TABLE tour_template_season
    DROP CONSTRAINT tour_template_season_tour_template_id_fkey,
    ADD CONSTRAINT tour_template_season_tour_template_id_fkey
        FOREIGN KEY (tour_template_id) REFERENCES tour_template (id) ON DELETE CASCADE;

ALTER TABLE seasonal_rate
    DROP CONSTRAINT seasonal_rate_tour_template_id_fkey,
    ADD CONSTRAINT seasonal_rate_tour_template_id_fkey
        FOREIGN KEY (tour_template_id) REFERENCES tour_template (id) ON DELETE CASCADE;

-- Replace V15 country-side assignment cascade with RESTRICT so assigned tours block country deletion.
ALTER TABLE tour_template_country
    DROP CONSTRAINT tour_template_country_country_id_fkey,
    ADD CONSTRAINT tour_template_country_country_id_fkey
        FOREIGN KEY (country_id) REFERENCES country (id) ON DELETE RESTRICT;

-- Cascade tour_template_subregion when the owning tour template is deleted, while keeping
-- country-removal rejection (NO ACTION checks at end of statement after sibling cascades).
ALTER TABLE tour_template_subregion
    DROP CONSTRAINT tour_template_subregion_tour_template_id_country_id_fkey,
    ADD CONSTRAINT tour_template_subregion_tour_template_id_fkey
        FOREIGN KEY (tour_template_id) REFERENCES tour_template (id) ON DELETE CASCADE,
    ADD CONSTRAINT tour_template_subregion_tour_template_id_country_id_fkey
        FOREIGN KEY (tour_template_id, country_id)
            REFERENCES tour_template_country (tour_template_id, country_id) ON DELETE NO ACTION;

-- Cascade owned service translations; inquiry.service_id remains ON DELETE RESTRICT.
ALTER TABLE service_translation
    DROP CONSTRAINT service_translation_service_template_id_fkey,
    ADD CONSTRAINT service_translation_service_template_id_fkey
        FOREIGN KEY (service_template_id) REFERENCES service_template (id) ON DELETE CASCADE;

-- Cascade owned blog translations.
ALTER TABLE blog_translation
    DROP CONSTRAINT blog_translation_blog_article_id_fkey,
    ADD CONSTRAINT blog_translation_blog_article_id_fkey
        FOREIGN KEY (blog_article_id) REFERENCES blog_article (id) ON DELETE CASCADE;
