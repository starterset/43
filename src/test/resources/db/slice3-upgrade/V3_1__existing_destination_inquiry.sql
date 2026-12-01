INSERT INTO inquiry (submission_uuid, traveler_name)
VALUES ('ca131000-0000-4000-8000-000000000001', 'Legacy traveler');

INSERT INTO inquiry_contact (inquiry_id, method, contact_value)
SELECT id, 'EMAIL', 'legacy@example.com' FROM inquiry WHERE submission_uuid = 'ca131000-0000-4000-8000-000000000001';

INSERT INTO inquiry_consent (inquiry_id, consented_at, notice_version)
SELECT id, '2026-01-01T12:00:00Z', 1 FROM inquiry WHERE submission_uuid = 'ca131000-0000-4000-8000-000000000001';

INSERT INTO inquiry_snapshot (inquiry_id, schema_version, payload)
SELECT id, 1, '{"destination":"Armenia","partySize":2,"preferredMonth":"2027-05"}'::jsonb
FROM inquiry WHERE submission_uuid = 'ca131000-0000-4000-8000-000000000001';
