DROP INDEX media_image_blog_body_order;
DROP INDEX media_image_service_body_order;
DROP INDEX media_image_tour_body_order;

ALTER TABLE media_image
    ADD CONSTRAINT media_image_blog_body_order UNIQUE (blog_article_id, role, display_order)
        DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT media_image_service_body_order UNIQUE (service_template_id, role, display_order)
        DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT media_image_tour_body_order UNIQUE (tour_template_id, role, display_order)
        DEFERRABLE INITIALLY DEFERRED;
