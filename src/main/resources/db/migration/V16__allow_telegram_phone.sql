ALTER TABLE inquiry_contact
    DROP CONSTRAINT inquiry_contact_method_check,
    ADD CONSTRAINT inquiry_contact_method_check
        CHECK (method IN ('EMAIL', 'TELEGRAM', 'TELEGRAM_PHONE', 'WHATSAPP', 'PHONE'));
