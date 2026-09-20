INSERT INTO units (id, complex_id, identifier, normalized_identifier)
SELECT gen_random_uuid(),
       c.id,
       series.unit_number::text,
       upper(series.unit_number::text)
FROM residential_complexes c
         CROSS JOIN LATERAL generate_series(1, c.number_of_units) AS series(unit_number)
WHERE NOT EXISTS (
    SELECT 1
    FROM units u
    WHERE u.complex_id = c.id
      AND u.normalized_identifier = upper(series.unit_number::text)
);
