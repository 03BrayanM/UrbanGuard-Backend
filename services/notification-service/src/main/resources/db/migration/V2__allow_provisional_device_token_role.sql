-- Token provisional de un solicitante de vinculación.
--
-- Quien solicita unirse a un conjunto todavía no es miembro, pero debe poder
-- recibir el feedback de su solicitud (aprobada o rechazada). Su token se
-- registra en ese conjunto con el rol PENDING, que nunca coincide con una
-- audiencia ROLE (EventContract solo admite RESIDENT|GUARD|ADMIN) y queda
-- excluido del fan-out CONJUNTO, de modo que un solicitante no recibe avisos
-- dirigidos a los miembros antes de ser aprobado.
--
-- Al aprobarse la solicitud la app re-registra el token y el rol pasa al de la
-- membresía real.
ALTER TABLE device_tokens
    DROP CONSTRAINT chk_device_tokens_role;

ALTER TABLE device_tokens
    ADD CONSTRAINT chk_device_tokens_role
    CHECK (role IN ('RESIDENT', 'GUARD', 'ADMIN', 'PENDING'));
