package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.place.dto.PlaceItineraryContext;
import com.tripthread.domain.place.service.PlaceService;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ItineraryModelClientTest {
    private final PlanService plans = mock(PlanService.class);
    private final ItineraryChat chat = mock(ItineraryChat.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final OpenAiChatProperties chatProperties = new OpenAiChatProperties();
    private final ItineraryModelClient client = new ItineraryModelClient(chat, plans, json, chatProperties);

    @Test
    void shortensOnlyTheInefficientDayAfterValidationWithoutAnotherModelCall() {
        var result = recommend(null, null);
        assertThat(result.visits()).extracting(v -> v.placeId()).containsExactly(1L, 3L, 2L, 4L);
        assertThat(result.visits()).extracting(v -> v.visitOrder()).containsExactly(1, 1, 2, 3);
        assertThat(result.visits()).extracting(v -> v.dayNumber()).containsExactly(1, 3, 3, 3);
        assertThat(result.visits().getFirst().reason()).isEqualTo("첫날 산책");
        assertThat(result.visits().get(2).reason()).contains("직선거리", "3.0km");
        assertThat(result.visits().getLast().reason()).contains("8.3km");
        assertThat(result.summaryReason()).contains("직선거리");
        assertThat(result.title()).doesNotContain("A부터");
        verify(chat, times(3)).call(any());
        verify(plans, times(2)).getPlan(789L, 456L);
    }

    @Test
    void preservesFreeTextPreferencesAndRegeneration() {
        var requested = recommend("셋째 날 A부터 출발", null);
        assertThat(requested.visits()).extracting(v -> v.placeId()).containsExactly(1L, 2L, 3L, 4L);
        assertThat(requested.title()).isEqualTo("A부터 출발");
        assertThat(recommend(null, 123L)).isEqualTo(requested);
        assertThat(recommend("동선 무리 없게 해줘. 단, A 먼저!", null)).isEqualTo(requested);
        assertThat(recommend("이동 거리를 최대한 짧게 해주세요", 123L)).isEqualTo(requested);
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "이동 거리를 최대한 짧게 해주세요", "동선 효율적으로 짜줘", "동선 줄여줘"})
    void acceptsOnlyUnconstrainedDistanceRequests(String prompt) {
        assertThat(recommend(prompt, null).visits()).extracting(v -> v.placeId()).containsExactly(1L, 3L, 2L, 4L);
    }

    @Test
    void replaysPersistedItineraryWithItsOriginalPreference() throws Exception {
        Path fixtures = Path.of("src/test/resources/benchmark");
        var sample = json.readTree(Files.readString(fixtures.resolve("replay-02.json")));
        var places = Files.readAllLines(fixtures.resolve("itineraries.csv")).stream()
                .filter(row -> row.startsWith("REPLAY-02,")).map(row -> {
                    String[] fields = row.split(",");
                    var place = sample.path("places").path(fields[4]);
                    return new PlanPlace(Long.valueOf(fields[4]), place.path("name").asString(),
                            place.path("category").asString(), null, new BigDecimal(fields[5]),
                            new BigDecimal(fields[6]), null, null);
                }).toList();
        assertThat(places).hasSize(9);
        var date = LocalDate.of(2026, 12, 1);
        var plan = new PlanResponse(789L, date, date.plusDays(2), 3, 7, places, List.of());
        var run = new GenerationRun(11L, 456L, null, List.of(), sample.path("userPrompt").asString(),
                plan, "test", System.nanoTime());
        String answer = json.writeValueAsString(sample.path("original"));
        GeneratedItinerary before = ItineraryOutput.parse(answer, plan);
        when(plans.getPlan(789L, 456L)).thenReturn(plan);
        when(chat.call(any())).thenReturn(tool("registeredPlan", "{}"), tool("placeDetails", "{}"),
                new ChatResponse(List.of(new Generation(new AssistantMessage(answer)))));
        GeneratedItinerary after = client.generate(run);
        verify(chat, times(3)).call(any());
        assertThat(after.visits().subList(0, 6)).isEqualTo(before.visits().subList(0, 6));
        assertThat(after.visits()).extracting(v -> v.placeId()).containsExactly(1L, 2L, 3L, 4L, 5L, 6L, 8L, 7L, 9L);
        assertThat(after.visits().getLast().reason()).contains("8.3km");
        Path report = Files.createDirectories(Path.of("target/itinerary-benchmark"));
        Files.writeString(report.resolve("replay-02.json"), json.writerWithDefaultPrettyPrinter()
                .writeValueAsString(Map.of("before", before, "after", after)));
    }

    private GeneratedItinerary recommend(String prompt, Long baseId) {
        var date = LocalDate.of(2026, 12, 1);
        var plan = new PlanResponse(789L, date, date.plusDays(2), 3, 7, List.of(
                stop(1, "33.4", "126.6"), stop(2, "33.247", "126.243"),
                stop(3, "33.2203935", "126.2493174"), stop(4, "33.3043497", "126.299794"),
                stop(5, "33.4", "126.7")), List.of());
        var run = new GenerationRun(11L, 456L, baseId, List.of(), prompt, plan, "test", System.nanoTime());
        when(plans.getPlan(789L, 456L)).thenReturn(plan);
        var answer = new AssistantMessage("""
                {"title":"A부터 출발","summaryReason":"A 먼저","visits":[
                {"placeId":1,"dayNumber":1,"visitOrder":1,"reason":"첫날 산책"},
                {"placeId":2,"dayNumber":3,"visitOrder":1,"reason":"A 먼저"},
                {"placeId":3,"dayNumber":3,"visitOrder":2,"reason":"A 다음 B"},
                {"placeId":4,"dayNumber":3,"visitOrder":3,"reason":"B 다음 C"}]}
                """);
        var last = new ChatResponse(List.of(new Generation(answer)));
        var extracted = new ChatResponse(List.of(new Generation(new AssistantMessage("""
                {"rules":[{"type":"FIRST","day":3,"placeId":2}]}
                """))));
        when(chat.call(any())).thenReturn(tool("registeredPlan", "{}"), tool("placeDetails", "{}"),
                ItineraryRouteRefiner.needsInterpretation(run) ? extracted : last, last);
        return client.generate(run);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"rules\":[{\"type\":\"INCLUDE\",\"placeId\":999}]}",
            "{\"rules\":[{\"type\":\"FREE_DAY\",\"day\":2}]}",
            "{\"rules\":[{\"type\":\"INCLUDE\",\"placeId\":12,\"tripId\":7}]}",
            "{\"rules\":[{\"type\":\"FIRST\",\"day\":1.5,\"placeId\":12}]}",
            "{\"rules\":[],\"rules\":[]}"
    })
    void stopsBeforeRecommendationForMalformedOrOutOfScopeRules(String rules) {
        var run = run();
        when(plans.getPlan(run.tripId(), run.userId())).thenReturn(run.plan());
        when(chat.call(any())).thenReturn(tool("registeredPlan", "{}"), tool("placeDetails", "{}"),
                new ChatResponse(List.of(new Generation(new AssistantMessage(rules)))));

        assertThatThrownBy(() -> client.generate(run)).isInstanceOf(RuntimeException.class);
        verify(chat, times(3)).call(any());
    }

    @Test
    void rejectsOtherwiseValidOutputThatViolatesTheExtractedPreferenceWithoutRetrying() {
        var run = run();
        when(plans.getPlan(run.tripId(), run.userId())).thenReturn(run.plan());
        var rules = new AssistantMessage("""
                {"rules":[{"type":"EXCLUDE","placeId":12}]}
                """);
        var answer = new AssistantMessage("""
                {"title":"여행","summaryReason":"첫날","visits":[
                {"placeId":12,"dayNumber":1,"visitOrder":1,"reason":"카페"}]}
                """);
        when(chat.call(any())).thenReturn(tool("registeredPlan", "{}"), tool("placeDetails", "{}"),
                new ChatResponse(List.of(new Generation(rules))), new ChatResponse(List.of(new Generation(answer))));

        assertThatThrownBy(() -> client.generate(run)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.AI_GENERATION_FAILED);
        verify(chat, times(4)).call(any());
    }

    @Test
    void repairsOnlyPreferenceMismatchesWithoutReusingInconsistentReasonsOrCallingAgain() {
        var date = LocalDate.of(2027, 1, 8);
        var trip = new PlanResponse(789L, date, date.plusDays(2), 3, 7, java.util.stream.LongStream
                .rangeClosed(1, 9).mapToObj(id -> new PlanPlace(id, "장소 " + id,
                        id == 6 || id == 8 || id == 9 ? "CAFE" : "ATTRACTION", null,
                        BigDecimal.valueOf(33), BigDecimal.valueOf(126), null, null)).toList(), List.of());
        when(plans.getPlan(789L, 456L)).thenReturn(trip);
        for (var sample : PreferenceCases.all()) {
            var request = new GenerationRun(11L, 456L, null, List.of(), sample.prompt(), trip, "test", System.nanoTime());
            var rules = new AssistantMessage(json.writeValueAsString(Map.of("rules", sample.expected())));
            // 의도적으로 불완전한 응답. 실제 모델 호출 실패의 원인을 가정하지 않는다.
            var partial = new AssistantMessage("""
                    {"title":"불완전한 일정","summaryReason":"이날만 방문","visits":[
                    {"placeId":1,"dayNumber":1,"visitOrder":1,"reason":"하루만 방문"}]}
                    """);
            when(chat.call(any())).thenReturn(tool("registeredPlan", "{}"), tool("placeDetails", "{}"),
                    new ChatResponse(List.of(new Generation(rules))), new ChatResponse(List.of(new Generation(partial))));
            var result = client.generate(request);
            assertThat(ItineraryConstraints.violations(sample.expected(), result, trip)).as(sample.id()).isEmpty();
            assertThat(result.summaryReason()).contains("서버");
            assertThat(result.visits()).noneMatch(visit -> visit.reason().contains("하루만"));
        }
        verify(chat, times(4 * PreferenceCases.all().size())).call(any());
    }

    @Test
    void enrichesToolContextWithWeatherAtmosphereEnvironmentAndDistances() {
        var date = LocalDate.of(2027, 1, 8);
        var plan = new PlanResponse(789L, date, date.plusDays(1), 2, 7, List.of(
                new PlanPlace(1L, "가문이오름", "ATTRACTION", null, new BigDecimal("33.4018"), new BigDecimal("126.6876"), null, null),
                new PlanPlace(2L, "감따남", "CAFE", null, new BigDecimal("33.2620"), new BigDecimal("126.4945"), null, null)
        ), List.of());
        var run = new GenerationRun(11L, 456L, null, List.of(), "둘째 날 비 오니 실내 카페로 가고 첫날은 야외 오름으로 가줘",
                plan, "test", System.nanoTime());
        when(plans.getPlan(789L, 456L)).thenReturn(plan);
        PlaceService placeService = mock(PlaceService.class);
        when(placeService.getPlaceItineraryContexts(List.of(1L, 2L))).thenReturn(Map.of(
                1L, new PlaceItineraryContext(1L, "제주", "제주시", "탁 트인 제주 동부 오름", "맑은 날 능선 산책이 좋은 오름"),
                2L, new PlaceItineraryContext(2L, "제주", "서귀포시", "감귤밭 전망 카페", "비 오는 날 따뜻한 감귤 디저트가 어울리는 실내 카페")));
        TripWeatherProvider weather = p -> List.of(
                new TripWeatherProvider.DailyWeather(1, date, "CLEAR", "맑음", 6.0, 14.0, 10),
                new TripWeatherProvider.DailyWeather(2, date.plusDays(1), "RAIN", "비", 5.0, 11.0, 85));
        var captured = new CopyOnWriteArrayList<Prompt>();
        when(chat.call(any(Prompt.class))).thenAnswer(inv -> {
            captured.add(inv.getArgument(0));
            return switch (captured.size()) {
                case 1 -> tool("registeredPlan", "{}");
                case 2 -> tool("placeDetails", "{}");
                case 3 -> new ChatResponse(List.of(new Generation(new AssistantMessage("""
                        {"rules":[{"type":"PREFER_OUTDOOR","day":1},{"type":"PREFER_INDOOR","day":2}]}"""))));
                default -> new ChatResponse(List.of(new Generation(new AssistantMessage("""
                        {"title":"날씨 맞춤 제주","summaryReason":"맑은 첫날 오름, 비 오는 둘째 날 실내 카페","visits":[
                        {"placeId":1,"dayNumber":1,"visitOrder":1,"reason":"맑은 날 야외 산책"},
                        {"placeId":2,"dayNumber":2,"visitOrder":1,"reason":"비 오는 날 아늑한 실내 카페"}]}"""))));
            };
        });
        var enrichedClient = new ItineraryModelClient(chat, plans, placeService, weather, json, chatProperties);

        var result = enrichedClient.generate(run);

        assertThat(result.visits()).hasSize(2);
        String finalPrompt = captured.getLast().getInstructions().toString();
        assertThat(finalPrompt).contains("dailyWeather", "RAIN", "INDOOR", "OUTDOOR", "nearbyDistances",
                "감귤 디저트", "PREFER_INDOOR");
    }

    private PlanPlace stop(long id, String latitude, String longitude) {
        return new PlanPlace(id, "장소" + id, "ATTRACTION", null, new BigDecimal(latitude),
                new BigDecimal(longitude), null, null);
    }

    @Test
    void springAiSendsOnlyScopedToolResultsAndRedactedPreferencesToMockProvider() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new CopyOnWriteArrayList<JsonNode>();
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(json.readTree(exchange.getRequestBody()));
                byte[] body = response(requests.size()).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            var model = new ItineraryChat("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "test-only");
            var run = run();
            when(plans.getPlan(789L, 456L)).thenReturn(run.plan());
            var result = new ItineraryModelClient(model, plans, json, chatProperties).generate(run);
            assertThat(result.visits().getFirst().placeId()).isEqualTo(12L);
            verify(plans, times(2)).getPlan(789L, 456L);
            assertThat(requests).hasSize(4);
            assertThat(requests).allSatisfy(request -> {
                assertThat(request.path("model").asString()).isEqualTo("gpt-4o-mini");
                assertThat(request.path("reasoning_effort").isMissingNode()).isTrue();
            });
            for (int i = 0; i < 2; i++) {
                assertThat(requests.get(i).path("tool_choice").asString()).isEqualTo("required");
                assertThat(requests.get(i).path("tools").size()).isOne();
                assertThat(requests.get(i).at("/tools/0/function/name").asString())
                        .isEqualTo(i == 0 ? "registeredPlan" : "placeDetails");
            }
            assertThat(requests.get(2).path("messages").toString()).contains("MIN_CATEGORY", "여유롭게")
                    .doesNotContain("010-1234", "example.test", "secret", "private");
            JsonNode last = requests.getLast();
            assertThat(last.at("/response_format/type").asString()).isEqualTo("json_object");
            assertThat(last.path("tools").isMissingNode() || last.path("tools").isEmpty()).isTrue();
            assertThat(last.path("messages").toString())
                    .contains("2026-12-01", "base", "placeId", "카페", "33.1", "여유롭게")
                    .doesNotContain("tripId", "userId", "thumbnailUrl", "private", "planningVersion",
                            "789", "456", "010-1234", "example.test", "secret");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsUnexpectedNumberOfToolCallsAndToolCallsInsteadOfFinalAnswer() {
        var first = tool("registeredPlan", "{}");
        var call = first.getResult().getOutput().getToolCalls().getFirst();
        var duplicate = AssistantMessage.builder().toolCalls(List.of(call, call)).build();
        when(chat.call(any())).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("none")))),
                new ChatResponse(List.of(new Generation(duplicate))), first, tool("placeDetails", "{}"), first);
        var run = run();
        when(plans.getPlan(789L, 456L)).thenReturn(run.plan());
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> client.generate(run)).isInstanceOfSatisfying(BusinessException.class,
                    ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_GENERATION_FAILED));
        }
        verify(chat, times(5)).call(any());
        verify(plans, times(2)).getPlan(789L, 456L);
    }

    @ParameterizedTest
    @ValueSource(ints = {408, 429, 500, 504})
    void classifiesProviderErrorsWithoutRetries(int status) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var count = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                count.incrementAndGet();
                exchange.getRequestBody().readAllBytes();
                byte[] body = "{\"error\":{\"message\":\"private\"}}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            var model = new ItineraryChat("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "test-only");
            assertThatThrownBy(() -> new ItineraryModelClient(model, plans, json, chatProperties).generate(run()))
                    .isInstanceOfSatisfying(RuntimeException.class, error -> {
                        var failure = AiGenerationFailure.classify(error);
                        assertThat(failure.timeout()).isEqualTo(status == 408 || status == 504);
                        assertThat(failure.getMessage()).doesNotContain("private");
                    });
            assertThat(count.get()).isOne();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void blocksToolSubstitutionOrModelSuppliedScope() {
        when(chat.call(any(Prompt.class))).thenReturn(tool("write", "{}"),
                tool("registeredPlan", "{\"tripId\":999}"));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.generate(run())).isInstanceOf(BusinessException.class);
        }
        verifyNoInteractions(plans);
    }

    @Test
    void refusesAChangedRegistrationSetBeforeReturningToolData() {
        var run = run();
        var old = run.plan();
        var empty = new PlanResponse(old.tripId(), old.startDate(), old.endDate(), old.totalDays(),
                old.planningVersion() + 1, List.of(), List.of());
        when(chat.call(any(Prompt.class))).thenReturn(tool("registeredPlan", "{}"));
        when(plans.getPlan(789L, 456L)).thenReturn(empty);
        assertThatThrownBy(() -> client.generate(run)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_GENERATION_FAILED));
        verify(chat).call(any(Prompt.class));
    }

    @Test
    void stopsChainWhenSecondMembershipCheckFails() {
        var run = run();
        when(chat.call(any(Prompt.class))).thenReturn(tool("registeredPlan", "{}"), tool("placeDetails", "{}"));
        when(plans.getPlan(789L, 456L)).thenReturn(run.plan())
                .thenThrow(new BusinessException(ErrorCode.TRIP_FORBIDDEN));
        assertThatThrownBy(() -> client.generate(run)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TRIP_FORBIDDEN));
        verify(chat, times(2)).call(any(Prompt.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"gpt-6-luna", "gpt-5.4-nano"})
    void setsNoneReasoningEffortByDefaultForReasoningModels(String modelName) throws Exception {
        var requests = recordRequests(modelName, null);
        assertThat(requests).hasSize(4);
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.path("model").asString()).isEqualTo(modelName);
            assertThat(request.path("reasoning_effort").asString()).isEqualTo("none");
        });
    }

    @Test
    void keepsToolCallsAtNoneWhileRespectingConfiguredFinalReasoningEffort() throws Exception {
        var requests = recordRequests("gpt-6-luna", "low");
        assertThat(requests).hasSize(4);
        assertThat(requests.get(0).path("reasoning_effort").asString()).isEqualTo("none");
        assertThat(requests.get(1).path("reasoning_effort").asString()).isEqualTo("none");
        assertThat(requests.get(2).path("reasoning_effort").asString()).isEqualTo("low");
        assertThat(requests.get(3).path("reasoning_effort").asString()).isEqualTo("low");
    }

    private List<JsonNode> recordRequests(String modelName, String configuredReasoningEffort) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new CopyOnWriteArrayList<JsonNode>();
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                requests.add(json.readTree(exchange.getRequestBody()));
                byte[] body = response(requests.size(), modelName).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            var properties = new OpenAiChatProperties();
            properties.setModel(modelName);
            properties.setReasoningEffort(configuredReasoningEffort);
            var model = new ItineraryChat("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "test-only");
            var run = run(modelName);
            when(plans.getPlan(789L, 456L)).thenReturn(run.plan());
            new ItineraryModelClient(model, plans, json, properties).generate(run);
            return List.copyOf(requests);
        } finally {
            server.stop(0);
        }
    }

    private GenerationRun run() {
        return run("gpt-4o-mini");
    }

    private GenerationRun run(String modelName) {
        LocalDate date = LocalDate.of(2026, 12, 1);
        var place = new PlanPlace(12L, "카페 private@example.test", "CAFE", "https://private", new BigDecimal("33.1"),
                new BigDecimal("126.1"), null, null);
        var plan = new PlanResponse(789L, date, date, 1, 7, List.of(place), List.of());
        return new GenerationRun(11L, 456L, 123L, List.of(new Placement(1, 1, 12L)),
                "여유롭게 010-1234-5678 me@example.test Bearer secret", plan, modelName, System.nanoTime());
    }

    private ChatResponse tool(String name, String args) {
        var call = new ToolCall("id", "function", name, args);
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().toolCalls(List.of(call)).build())));
    }

    private String response(int step) {
        return response(step, "gpt-4o-mini");
    }

    private String response(int step, String modelName) {
        String name = step == 1 ? "registeredPlan" : "placeDetails";
        String answer = """
                {"title":"여행","summaryReason":"가까운 순서","visits":[
                {"placeId":12,"dayNumber":1,"visitOrder":1,"reason":"첫 방문"}]}
                """;
        var message = step < 3
                ? Map.of("role", "assistant", "tool_calls", List.of(Map.of("id", "call_" + step, "type", "function",
                        "function", Map.of("name", name, "arguments", "{}"))))
                : Map.of("role", "assistant", "content", step == 3 ? "{\"rules\":[]}" : answer);
        return json.writeValueAsString(Map.of("id", "test", "model", modelName, "created", 1,
                "object", "chat.completion", "choices", List.of(Map.of("index", 0,
                        "finish_reason", step < 3 ? "tool_calls" : "stop", "message", message))));
    }
}
