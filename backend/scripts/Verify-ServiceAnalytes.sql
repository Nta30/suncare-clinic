-- Read-only P27.b checks and per-service counts; suitable for either approved database.
SELECT DB_NAME() AS database_name,
    (SELECT COUNT(*) FROM dbo.ServiceAnalyte) AS total_analytes,
    (SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE is_active=1) AS active_analytes,
    (SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE is_active=0) AS inactive_analytes,
    (SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE value_type='NUMERIC') AS numeric_analytes,
    (SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE value_type='TEXT') AS text_analytes,
    (SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE reference_text IS NOT NULL) AS configured_references,
    (SELECT COUNT(*) FROM (SELECT service_id,code FROM dbo.ServiceAnalyte GROUP BY service_id,code HAVING COUNT(*)>1) d) AS duplicate_codes,
    (SELECT COUNT(*) FROM dbo.ServiceAnalyte a LEFT JOIN dbo.Service s ON s.id=a.service_id
        WHERE s.id IS NULL OR s.service_type<>'CLS' OR s.result_type IS NULL OR s.result_type<>'LAB') AS wrong_service_links;

SELECT s.code,s.name,s.result_type,COUNT(a.id) AS total_analytes,
    SUM(CASE WHEN a.is_active=1 THEN 1 ELSE 0 END) AS active_analytes,
    SUM(CASE WHEN a.is_active=0 THEN 1 ELSE 0 END) AS inactive_analytes
FROM dbo.Service s LEFT JOIN dbo.ServiceAnalyte a ON a.service_id=s.id
WHERE s.service_type='CLS' GROUP BY s.code,s.name,s.result_type ORDER BY s.result_type,s.code;
