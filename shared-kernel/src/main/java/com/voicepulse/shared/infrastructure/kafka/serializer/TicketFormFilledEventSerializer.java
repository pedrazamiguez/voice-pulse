package com.voicepulse.shared.infrastructure.kafka.serializer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voicepulse.shared.event.TicketFormFilledEvent;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.serialization.Serializer;

/**
 * JSON Kafka {@link Serializer} for {@link TicketFormFilledEvent} envelopes published to {@code
 * telephony.tickets.intent}.
 *
 * <p>Supports constructor injection of a Spring-managed {@link ObjectMapper} bean while providing a
 * default no-arg constructor for Kafka's class-based serializer SPI.
 */
public class TicketFormFilledEventSerializer implements Serializer<TicketFormFilledEvent> {

    private final ObjectMapper objectMapper;

    /**
     * Constructs a serializer using the shared default Kafka {@link ObjectMapper} (required by
     * Kafka's class-based {@link Serializer} SPI).
     */
    public TicketFormFilledEventSerializer() {
        this(KafkaJsonCodecProvider.objectMapper());
    }

    /**
     * Constructs a serializer with an explicitly injected {@link ObjectMapper} (e.g. from Spring's
     * application context).
     *
     * @param objectMapper pre-configured Jackson {@link ObjectMapper}
     */
    public TicketFormFilledEventSerializer(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @Override
    public void configure(Map<String, ?> configs, boolean isKey) {
        // No custom configuration required
    }

    @Override
    public byte[] serialize(String topic, TicketFormFilledEvent data) {
        if (data == null) {
            return null;
        }

        try {
            ObjectNode root = objectMapper.createObjectNode();
            root.put("callId", data.callId().toString());
            root.put("ticketId", data.ticketId().toString());
            root.put("passengerName", data.passengerName());
            root.put("pnr", data.pnr().value());
            root.put("originalFlightNumber", data.originalFlightNumber().value());
            root.put("disruptionReason", data.disruptionReason().name());
            root.put("rebookingPreference", data.rebookingPreference().name());
            root.put("hotelRequired", data.hotelRequired());
            root.put("specialAssistance", data.specialAssistance());
            root.put("targetSkillGroup", data.targetSkillGroup());
            root.put("timestamp", data.timestamp().toString());

            ObjectNode payloadNode = root.putObject("payload");
            for (Map.Entry<String, Object> entry : data.payload().entrySet()) {
                if (entry.getKey() != null) {
                    payloadNode.set(entry.getKey(), toJsonNode(entry.getValue()));
                }
            }

            return objectMapper.writeValueAsBytes(root);
        } catch (JsonProcessingException e) {
            throw new SerializationException(
                    "Failed to serialize TicketFormFilledEvent to JSON", e);
        }
    }

    private JsonNode toJsonNode(Object val) {
        JsonNodeFactory factory = objectMapper.getNodeFactory();
        return switch (val) {
            case null -> factory.nullNode();
            case String s -> factory.textNode(s);
            case Integer i -> factory.numberNode(i);
            case Long l -> factory.numberNode(l);
            case Double d -> factory.numberNode(d);
            case Float f -> factory.numberNode(f);
            case Boolean b -> factory.booleanNode(b);
            case Instant inst -> factory.textNode(inst.toString());
            case Enum<?> e -> factory.textNode(e.name());
            case Iterable<?> iterable -> {
                ArrayNode array = factory.arrayNode();
                for (Object item : iterable) {
                    array.add(toJsonNode(item));
                }
                yield array;
            }
            case Map<?, ?> map -> {
                ObjectNode obj = factory.objectNode();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() != null) {
                        obj.set(entry.getKey().toString(), toJsonNode(entry.getValue()));
                    }
                }
                yield obj;
            }
            default -> factory.textNode(val.toString());
        };
    }

    @Override
    public void close() {
        // Stateless, no resources to release
    }
}
