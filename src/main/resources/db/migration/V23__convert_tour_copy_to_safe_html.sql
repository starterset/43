-- Convert legacy plain text exactly once, preserving null draft fields.
CREATE FUNCTION pg_temp.legacy_copy_as_html(copy text, preserve_edges boolean DEFAULT false) RETURNS text
LANGUAGE sql STRICT AS $$
    SELECT CASE
        WHEN trimmed = '' THEN ''
        ELSE COALESCE((
            SELECT string_agg('<p>' || replace(parts.chunk, E'\n', '<br>') || '</p>', '' ORDER BY parts.ord)
            FROM regexp_split_to_table(
                replace(replace(replace(CASE WHEN preserve_edges THEN normalized_copy ELSE trimmed END, '&', '&amp;'), '<', '&lt;'), '>', '&gt;'),
                E'\n(?:[ \t]*\n)+'
            ) WITH ORDINALITY AS parts(chunk, ord)
            WHERE parts.chunk <> ''
        ), '')
    END
    FROM (
        SELECT regexp_replace(
            normalized_copy,
            E'^[ \t\n\f\v]+|[ \t\n\f\v]+$', '', 'g'
        ) AS trimmed, normalized_copy
        FROM (SELECT replace(replace(copy, E'\r\n', E'\n'), E'\r', E'\n') AS normalized_copy) AS lines
    ) AS normalized;
$$;

UPDATE tour_translation
SET summary = pg_temp.legacy_copy_as_html(summary),
    whom_it_suits = pg_temp.legacy_copy_as_html(whom_it_suits),
    signature_experience = pg_temp.legacy_copy_as_html(signature_experience),
    -- Legacy named activities depended on exact line text, including leading or trailing spaces.
    itinerary = pg_temp.legacy_copy_as_html(itinerary, true);

DROP FUNCTION pg_temp.legacy_copy_as_html(text, boolean);
