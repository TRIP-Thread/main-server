package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.service.PlanService;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;
import tools.jackson.databind.json.JsonMapper;

/** Explicit opt-in only. Uses a fixed, public-place fixture, no database and no provider retries. */
@EnabledIfEnvironmentVariable(named = "TRIP_RUN_PREFERENCE_BENCHMARK", matches = "GMS_6_PAIRS")
class LivePreferenceBenchmarkTest {
    private static final int MAX_CALLS = 42;
    private static final Path DIR = Path.of("target/preference-benchmark");
    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicInteger total = new AtomicInteger();

    @Test
    void compareSamePromptsAgainstPredefinedRules() throws IOException {
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("src/main/resources/application-local.yml"));
        var settings = Objects.requireNonNull(yaml.getObject());
        String base = settings.getProperty("spring.ai.openai.base-url");
        URI endpoint = URI.create(base);
        if (!"https".equals(endpoint.getScheme()) || !"gms.ssafy.io".equals(endpoint.getHost())) {
            throw new IllegalStateException("Expected local GMS configuration");
        }
        var properties = new OpenAiChatProperties();
        properties.setModel(settings.getProperty("spring.ai.openai.chat.options.model"));
        assertThat(properties.getModel()).isEqualTo("gpt-6-luna");
        var live = new ItineraryChat(base, settings.getProperty("spring.ai.openai.api-key"));
        var plan = fixture();
        var plans = mock(PlanService.class);
        when(plans.getPlan(1L, 1L)).thenReturn(plan);
        var cases = PreferenceCases.all();
        assertThat(cases).hasSize(6);
        Files.createDirectories(DIR);
        Files.writeString(DIR.resolve("cases.json"), json.writerWithDefaultPrettyPrinter().writeValueAsString(cases),
                StandardOpenOption.CREATE_NEW);
        for (int i = 0; i < cases.size(); i++) {
            // Alternate which version goes first to reduce the effect of provider warm-up.
            for (boolean v3 : List.of(i % 2 == 1, i % 2 == 0)) {
                execute(cases.get(i), v3, properties, plans, plan, live);
            }
        }
    }

    private void execute(PreferenceCases.Case sample, boolean v3, OpenAiChatProperties properties,
                         PlanService plans, PlanResponse plan, ItineraryChat live) throws IOException {
        String version = v3 ? "v3" : "v1";
        int startCalls = total.get();
        var proxy = mock(ItineraryChat.class);
        var interpretations = new ArrayList<ItineraryConstraints.Rule>();
        when(proxy.call(any(Prompt.class))).thenAnswer(invocation -> {
            int calls = total.incrementAndGet();
            if (calls > MAX_CALLS || calls - startCalls > (v3 ? 4 : 3)) {
                throw new AssertionError("Model invocation limit exceeded");
            }
            var response = live.call(invocation.getArgument(0));
            if (v3 && calls - startCalls == 3) {
                interpretations.addAll(ItineraryOutput.parseRules(response.getResult().getOutput().getText(), plan));
            }
            return response;
        });
        var client = new ItineraryModelClient(proxy, plans, json, properties);
        var run = new GenerationRun(1, 1L, null, List.of(), sample.prompt(), plan, properties.getModel(),
                System.nanoTime());
        GeneratedItinerary output = null;
        String error = null;
        try {
            output = v3 ? client.generate(run) : client.recommend(run, client.readContext(run));
        } catch (RuntimeException ex) {
            error = AiGenerationFailure.classify(ex).getMessage();
        }
        int elapsed = run.durationMillis();
        var violations = output == null ? List.<Integer>of()
                : ItineraryConstraints.violations(sample.expected(), output, plan);
        int matched = output == null ? 0 : sample.expected().size() - violations.size();
        var row = new Observation(sample.id(), version, run.model(), total.get() - startCalls, elapsed,
                matched, sample.expected().size(), violations, interpretations, output, error);
        Files.writeString(DIR.resolve(sample.id() + "-" + version + ".json"),
                json.writerWithDefaultPrettyPrinter().writeValueAsString(row), StandardOpenOption.CREATE_NEW);
        System.out.printf("%s %s %d/%d, %d ms, calls=%d, status=%s%n", sample.id(), version, matched,
                sample.expected().size(), elapsed, total.get(), error == null ? "OK" : error);
        if (error != null && error.startsWith("AI HTTP 4")) {
            throw new AssertionError(error);
        }
    }

    private PlanResponse fixture() throws IOException {
        Path dir = Path.of("src/test/resources/benchmark");
        var names = json.readTree(Files.readString(dir.resolve("replay-02.json"))).path("places");
        var places = Files.readAllLines(dir.resolve("itineraries.csv")).stream()
                .filter(row -> row.startsWith("REPLAY-02,")).map(row -> {
                    String[] f = row.split(",");
                    var p = names.path(f[4]);
                    return new PlanPlace(Long.valueOf(f[4]), p.path("name").asString(), p.path("category").asString(),
                            null, new BigDecimal(f[5]), new BigDecimal(f[6]), null, null);
                }).toList();
        assertThat(places).hasSize(9);
        LocalDate start = LocalDate.of(2027, 1, 8);
        return new PlanResponse(1L, start, start.plusDays(2), 3, 1, places, List.of());
    }

    private record Observation(String id, String version, String model, int calls, int elapsedMs,
                               int matched, int possible, List<Integer> violations,
                               List<ItineraryConstraints.Rule> extracted, GeneratedItinerary output, String error) {}
}
