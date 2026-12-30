package com.graphhopper.routing.ev;

import com.graphhopper.util.Helper;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Lookup of enum constants by their lowercase name (as used in OSM) that avoids Enum.valueOf and exceptions for unknown names.
 */
class EnumLookup<E extends Enum<E>> {
    private final Map<String, E> map;

    EnumLookup(E[] values) {
        this(values, Map.of());
    }

    /**
     * @param overrides additional keys (lowercase) mapped to a constant; they take precedence over the enum names
     */
    EnumLookup(E[] values, Map<String, E> overrides) {
        Map<String, E> tmp = Arrays.stream(values)
                .collect(Collectors.toMap(e -> Helper.toLowerCase(e.name()), Function.identity()));
        tmp.putAll(overrides);
        map = Collections.unmodifiableMap(tmp);
    }

    /**
     * Returns the enum constant of the specified enum type with the specified name, or the default value if not found.
     *
     * @param name         the name of the enum constant to return
     * @param defaultValue the default value to return if the name is not found
     * @return the enum constant with the specified name, or the default value if not found
     */
    E getOrDefault(String name, E defaultValue) {
        if (name == null) {
            return defaultValue;
        }

        var value = map.get(name);
        if (value != null) {
            return value;
        }

        var lower = Helper.toLowerCase(name);
        // Skip another lookup if already lowercase
        if (lower == name) {
            return defaultValue;
        }

        return map.getOrDefault(lower, defaultValue);
    }
}
