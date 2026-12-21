package com.tripthread.domain.plan.dto.request;

import tools.jackson.databind.JsonNode;

final class PlanRequestJson {

    private PlanRequestJson() {
    }

    static Long readInteger(JsonNode value, String field) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new IllegalArgumentException(field + " must be an integer in the long range");
        }
        return value.longValue();
    }
}
