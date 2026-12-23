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
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
            assertThat(requests).hasSize(3);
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
        assertThat(requests).hasSize(3);
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.path("model").asString()).isEqualTo(modelName);
            assertThat(request.path("reasoning_effort").asString()).isEqualTo("none");
        });
    }

    @Test
    void keepsToolCallsAtNoneWhileRespectingConfiguredFinalReasoningEffort() throws Exception {
        var requests = recordRequests("gpt-6-luna", "low");
        assertThat(requests).hasSize(3);
        assertThat(requests.get(0).path("reasoning_effort").asString()).isEqualTo("none");
        assertThat(requests.get(1).path("reasoning_effort").asString()).isEqualTo("none");
        assertThat(requests.get(2).path("reasoning_effort").asString()).isEqualTo("low");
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
                : Map.of("role", "assistant", "content", answer);
        return json.writeValueAsString(Map.of("id", "test", "model", modelName, "created", 1,
                "object", "chat.completion", "choices", List.of(Map.of("index", 0,
                        "finish_reason", step < 3 ? "tool_calls" : "stop", "message", message))));
    }
}
