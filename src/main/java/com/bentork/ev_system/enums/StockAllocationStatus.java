package com.bentork.ev_system.enums;

public enum StockAllocationStatus {
    DEDUCTED("DEDUCTED"),
    PARTIAL("PARTIAL"),
    SHORTAGE("SHORTAGE"),
    FULFILLED("FULFILLED"),
    REVERSED("REVERSED"),
    UNLINKED("UNLINKED");

    private final String value;

    StockAllocationStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static StockAllocationStatus fromString(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String normalized = value.trim().toUpperCase();
        for (StockAllocationStatus status : values()) {
            if (status.name().equals(normalized) || status.value.equalsIgnoreCase(normalized)) {
                return status;
            }
        }
        return null;
    }
}
