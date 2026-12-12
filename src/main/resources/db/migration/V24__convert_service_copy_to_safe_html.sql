-- Convert legacy plain text exactly once, preserving null draft fields.
CREATE FUNCTION pg_temp.legacy_copy_as_html(copy text) RETURNS text
LANGUAGE sql STRICT AS $$
    SELECT CASE
        WHEN trimmed = '' THEN ''
        ELSE COALESCE((
            SELECT string_agg('<p>' || replace(parts.chunk, E'\n', '<br>') || '</p>', '' ORDER BY parts.ord)
            FROM regexp_split_to_table(
                replace(replace(replace(trimmed, '&', '&amp;'), '<', '&lt;'), '>', '&gt;'),
                E'\n(?:[ \t]*\n)+'
            ) WITH ORDINALITY AS parts(chunk, ord)
            WHERE parts.chunk <> ''
        ), '')
    END
    FROM (
        SELECT regexp_replace(
            replace(replace(copy, E'\r\n', E'\n'), E'\r', E'\n'),
            E'^[ \t\n\f\v]+|[ \t\n\f\v]+$', '', 'g'
        ) AS trimmed
    ) AS normalized;
$$;

UPDATE service_translation
SET summary = pg_temp.legacy_copy_as_html(summary),
    description = pg_temp.legacy_copy_as_html(description),
    call_to_action = pg_temp.legacy_copy_as_html(call_to_action);

DROP FUNCTION pg_temp.legacy_copy_as_html(text);
