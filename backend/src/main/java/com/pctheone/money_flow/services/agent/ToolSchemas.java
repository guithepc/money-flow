package com.pctheone.money_flow.services.agent;

import com.pctheone.money_flow.exceptions.InvalidDateRangeException;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

//---- Small helpers to write strict JSON schemas and read the model's arguments.
public final class ToolSchemas {

    private ToolSchemas() {}

    public static Map<String, Object> object(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.copyOf(properties.keySet()));
        schema.put("additionalProperties", false);
        return schema;
    }

    public static Map<String, Object> string(String description) {
        return Map.of("type", "string", "description", description);
    }

    public static Map<String, Object> nullableString(String description) {
        return Map.of("type", List.of("string", "null"), "description", description);
    }

    public static Map<String, Object> nullableEnum(String description, List<String> values) {
        List<Object> withNull = new java.util.ArrayList<>(values);
        withNull.add(null);
        return Map.of("type", List.of("string", "null"), "enum", withNull, "description", description);
    }

    public static Map<String, Object> stringEnum(String description, List<String> values) {
        return Map.of("type", "string", "enum", values, "description", description);
    }

    public static Map<String, Object> bool(String description) {
        return Map.of("type", "boolean", "description", description);
    }

    public static Map<String, Object> date(String description) {
        return string(description + " (ISO date, yyyy-MM-dd)");
    }

    public static Optional<String> text(JsonNode arguments, String field) {
        JsonNode node = arguments == null ? null : arguments.get(field);
        if (node == null || node.isNull())
            return Optional.empty();
        String value = node.asString().trim();
        return value.isEmpty() ? Optional.empty() : Optional.of(value);
    }

    //---- Throws IllegalArgumentException with a message the model can act on.
    public static LocalDate requiredDate(JsonNode arguments, String field) {
        String value = text(arguments, field).orElseThrow(() -> new IllegalArgumentException(field + " is required"));
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(field + " must be yyyy-MM-dd");
        }
    }

    public static void checkRange(LocalDate start, LocalDate end) {
        if (start.isAfter(end))
            throw new InvalidDateRangeException("start_date is after end_date");
    }
}
