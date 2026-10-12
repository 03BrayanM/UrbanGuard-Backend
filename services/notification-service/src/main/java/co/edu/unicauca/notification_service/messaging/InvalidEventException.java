package co.edu.unicauca.notification_service.messaging;

/**
 * Mensaje que viola el contrato del evento. Nunca lleva el cuerpo completo:
 * solo el motivo del rechazo para el log.
 */
public class InvalidEventException extends RuntimeException {

	private final String reason;

	public InvalidEventException(String reason) {
		super(reason);
		this.reason = reason;
	}

	public String getReason() {
		return reason;
	}
}
