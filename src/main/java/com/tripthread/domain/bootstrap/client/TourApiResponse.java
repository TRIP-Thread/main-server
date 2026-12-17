package com.tripthread.domain.bootstrap.client;

import java.util.Locale;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class TourApiResponse {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final Set<String> STOP = Set.of("20", "21", "22", "30", "31", "32", "33");
    private static final Set<String> TEMPORARY = Set.of("01", "02", "04", "05", "99");

    private TourApiResponse() {}

    public record Page(int total, JsonNode items) {}

    public static Page page(String raw, int number, int size) {
        JsonNode body = body(raw);
        JsonNode items = body.path("items").path("item");
        int total = body.path("totalCount").asInt(-1);
        long expected = Math.min(size, total - (long) (number - 1) * size);
        int reported = body.path("numOfRows").asInt(-1);
        // TourAPI may report the last page's actual row count instead of the requested limit.
        if (total <= 0 || expected <= 0 || body.path("pageNo").asInt(-1) != number
                || (reported != size && reported != expected) || !items.isArray() || items.size() != expected) {
            throw new Invalid("목록 페이지 번호 또는 수량 불일치", true);
        }
        for (JsonNode item : items) {
            if (!item.isObject()) {
                throw new Invalid("목록 항목 형식 오류", true);
            }
        }
        return new Page(total, items);
    }

    public static String overview(String raw, String id) {
        JsonNode items = body(raw).path("items").path("item");
        if (!items.isArray() || items.size() != 1 || !id.equals(items.get(0).path("contentid").asString("").strip())) {
            throw new Invalid("상세 ID 불일치", false);
        }
        JsonNode overview = items.get(0).path("overview");
        if (!overview.isMissingNode() && !overview.isNull() && !overview.isString()) {
            throw new Invalid("소개문 형식 오류", false);
        }
        return overview.asString("");
    }

    static void checkGateway(String raw) {
        String message = raw.stripLeading().toUpperCase(Locale.ROOT);
        if (message.startsWith("{")) {
            return;
        }
        if (message.contains("LIMITED_NUMBER_OF_SERVICE_REQUESTS") || message.contains("SERVICE_KEY")
                || message.contains("UNAUTHORIZED") || message.contains("TOO MANY REQUESTS")
                || message.contains("FORBIDDEN") || message.contains("QUOTA")
                || message.matches("(?s).*<RETURNREASONCODE>(2[012]|3[0-3])</RETURNREASONCODE>.*")) {
            throw new Stop("TourAPI 인증 또는 호출 한도 확인 필요");
        }
    }

    private static JsonNode body(String raw) {
        checkGateway(raw);
        JsonNode response;
        try {
            response = JSON.readTree(raw).path("response");
        } catch (JacksonException e) {
            throw new Invalid("TourAPI JSON 오류", true);
        }
        String code = response.path("header").path("resultCode").asString("");
        if (STOP.contains(code)) {
            throw new Stop("TourAPI 인증 또는 호출 한도 확인 필요");
        }
        if (!"0000".equals(code) && !"00".equals(code)) {
            throw new Invalid("TourAPI 본문 오류", TEMPORARY.contains(code) || code.isBlank());
        }
        return response.path("body");
    }

    public static class Invalid extends RuntimeException {
        final boolean retryable;

        Invalid(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }
    }

    public static class Stop extends IllegalStateException {
        public Stop(String message) {
            super(message);
        }
    }
}
