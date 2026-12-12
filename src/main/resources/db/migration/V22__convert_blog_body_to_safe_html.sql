UPDATE blog_translation bt
SET body = CASE
    WHEN normalized.trimmed = '' THEN ''
    ELSE COALESCE((
        SELECT string_agg('<p>' || replace(parts.chunk, E'\n', '<br>') || '</p>', '' ORDER BY parts.ord)
        FROM regexp_split_to_table(
            replace(replace(replace(normalized.trimmed, '&', '&amp;'), '<', '&lt;'), '>', '&gt;'),
            E'\n(?:[ \t]*\n)+'
        ) WITH ORDINALITY AS parts(chunk, ord)
        WHERE parts.chunk <> ''
    ), '')
END
FROM (
    SELECT id,
           regexp_replace(
               replace(replace(body, E'\r\n', E'\n'), E'\r', E'\n'),
               E'^[ \t\n\f\v]+|[ \t\n\f\v]+$',
               '',
               'g'
           ) AS trimmed
    FROM blog_translation
    WHERE body IS NOT NULL
) AS normalized
WHERE bt.id = normalized.id;
