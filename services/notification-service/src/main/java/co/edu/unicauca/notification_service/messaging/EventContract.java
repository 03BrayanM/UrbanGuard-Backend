package co.edu.unicauca.notification_service.messaging;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Contrato del evento JSON de {@code notifications.queue}. Parseo y validación
 * estrictos y sin conversores AMQP: el listener recibe el cuerpo crudo y lo
 * valida aquí. Un mensaje inválido nunca se reintenta (va a la DLQ).
 */
public final class EventContract {

	private static final List<String> ROLES = List.of("RESIDENT", "GUARD", "ADMIN");
	private static final List<String> CHANNELS = List.of("visitors", "requests", "announcements", "patrol", "pqrs",
			"packages");
	private static final List<String> PRIORITIES = List.of("HIGH", "NORMAL");

	private EventContract() {
	}

	public enum AudienceType {
		USER, ROLE, CONJUNTO
	}

	public record Audience(AudienceType type, List<UUID> userIds, String role) {
	}

	public record Notification(String title, String body, String channel, String priority) {
	}

	public record DomainEvent(UUID eventId, String eventType, Instant occurredAt, UUID conjuntoId,
			Audience audience, Notification notification, Map<String, String> data) {
	}

	public static DomainEvent parse(String payload, ObjectMapper mapper) {
		JsonNode root = tree(payload, mapper);
		UUID eventId = uuid(root, "eventId");
		String eventType = text(root, "eventType");
		Instant occurredAt = instant(root, "occurredAt");
		UUID conjuntoId = uuid(root, "conjuntoId");
		Audience audience = audience(required(root, "audience"));
		Notification notification = notification(required(root, "notification"));
		Map<String, String> data = data(root.get("data"));
		return new DomainEvent(eventId, eventType, occurredAt, conjuntoId, audience, notification, data);
	}

	private static JsonNode tree(String payload, ObjectMapper mapper) {
		if (payload == null || payload.isBlank()) {
			throw new InvalidEventException("cuerpo vacío");
		}
		try {
			JsonNode root = mapper.readTree(payload);
			if (root == null || !root.isObject()) {
				throw new InvalidEventException("el cuerpo no es un objeto JSON");
			}
			return root;
		} catch (InvalidEventException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new InvalidEventException("JSON mal formado");
		}
	}

	private static JsonNode required(JsonNode root, String field) {
		JsonNode node = root.get(field);
		if (node == null || node.isNull() || (node.isObject() && node.isEmpty())) {
			throw new InvalidEventException("falta el campo '" + field + "'");
		}
		return node;
	}

	private static String text(JsonNode root, String field) {
		JsonNode node = root.get(field);
		if (node == null || !node.isString() || node.asString().isBlank()) {
			throw new InvalidEventException("falta el campo '" + field + "'");
		}
		return node.asString();
	}

	private static UUID uuid(JsonNode root, String field) {
		String value = text(root, field);
		try {
			return UUID.fromString(value);
		} catch (IllegalArgumentException ex) {
			throw new InvalidEventException("el campo '" + field + "' no es UUID");
		}
	}

	private static Instant instant(JsonNode root, String field) {
		String value = text(root, field);
		try {
			return Instant.parse(value);
		} catch (Exception ex) {
			throw new InvalidEventException("el campo '" + field + "' no es fecha ISO-8601");
		}
	}

	private static Audience audience(JsonNode node) {
		if (!node.isObject()) {
			throw new InvalidEventException("audience inválida");
		}
		JsonNode typeNode = node.get("type");
		if (typeNode == null || !typeNode.isString()) {
			throw new InvalidEventException("falta audience.type");
		}
		AudienceType type;
		try {
			type = AudienceType.valueOf(typeNode.asString());
		} catch (IllegalArgumentException ex) {
			throw new InvalidEventException("audience.type inválido");
		}
		return switch (type) {
			case USER -> new Audience(type, userIds(node), null);
			case ROLE -> new Audience(type, List.of(), role(node));
			case CONJUNTO -> new Audience(type, List.of(), null);
		};
	}

	private static List<UUID> userIds(JsonNode audience) {
		JsonNode node = audience.get("userIds");
		if (node == null || !node.isArray() || node.isEmpty()) {
			throw new InvalidEventException("audience USER exige userIds no vacío");
		}
		List<UUID> ids = new ArrayList<>();
		for (JsonNode item : node) {
			if (!item.isString()) {
				throw new InvalidEventException("userIds contiene un valor no string");
			}
			try {
				ids.add(UUID.fromString(item.asString()));
			} catch (IllegalArgumentException ex) {
				throw new InvalidEventException("userIds contiene un UUID inválido");
			}
		}
		return List.copyOf(ids);
	}

	private static String role(JsonNode audience) {
		JsonNode node = audience.get("role");
		if (node == null || !node.isString() || !ROLES.contains(node.asString())) {
			throw new InvalidEventException("audience ROLE exige role RESIDENT|GUARD|ADMIN");
		}
		return node.asString();
	}

	private static Notification notification(JsonNode node) {
		if (!node.isObject()) {
			throw new InvalidEventException("notification inválida");
		}
		String title = childText(node, "title");
		String body = childText(node, "body");
		String channel = childText(node, "channel");
		String priority = childText(node, "priority");
		if (!CHANNELS.contains(channel)) {
			throw new InvalidEventException("notification.channel inválido");
		}
		if (!PRIORITIES.contains(priority)) {
			throw new InvalidEventException("notification.priority inválido");
		}
		return new Notification(title, body, channel, priority);
	}

	private static String childText(JsonNode node, String field) {
		JsonNode child = node.get(field);
		if (child == null || !child.isString() || child.asString().isBlank()) {
			throw new InvalidEventException("falta notification." + field);
		}
		return child.asString();
	}

	private static Map<String, String> data(JsonNode node) {
		if (node == null || node.isNull()) {
			return Map.of();
		}
		if (!node.isObject()) {
			throw new InvalidEventException("data debe ser un objeto");
		}
		Map<String, String> result = new LinkedHashMap<>();
		node.properties().forEach(entry -> {
			if (!entry.getValue().isString()) {
				throw new InvalidEventException("data solo admite valores string");
			}
			result.put(entry.getKey(), entry.getValue().asString());
		});
		return Map.copyOf(result);
	}
}
