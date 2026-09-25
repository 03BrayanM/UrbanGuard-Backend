-- Snapshot del solicitante al momento de crear la solicitud (UG-49).
-- Se captura de los claims del access token del solicitante para que el
-- admin vea nombre/email reales aunque el espejo JIT de identity no tenga datos.
ALTER TABLE join_requests
    ADD COLUMN applicant_name VARCHAR(150),
    ADD COLUMN applicant_email VARCHAR(255);