package com.bentork.ev_system.enums;

public enum MaterialOutSourceType {
    MANUAL_SCM("MANUAL_SCM"),
    ORDER_AUTO("ORDER_AUTO"),
    ORDER_SHORTAGE_FULFILL("ORDER_SHORTAGE_FULFILL"),
    PRODUCTION_USAGE("PRODUCTION_USAGE");

    private final String value;

    MaterialOutSourceType(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static MaterialOutSourceType fromString(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        for (MaterialOutSourceType type : values()) {
            if (type.name().equals(normalized) || type.value.equalsIgnoreCase(normalized)) {
                return type;
            }
        }
        return null;
    }
}
