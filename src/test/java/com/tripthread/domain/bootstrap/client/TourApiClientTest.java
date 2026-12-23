package com.tripthread.domain.bootstrap.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties;
import com.tripthread.domain.bootstrap.config.TourApiProperties;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TourApiClientTest {

    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private TourApiClient client;
    private String body;
    private int status = 200;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] bytes = body.getBytes();
            try (exchange) {
                exchange.sendResponseHeaders(status, bytes.length + (body.equals("truncated") ? 100 : 0));
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        var api = new TourApiProperties("http://127.0.0.1:" + server.getAddress().getPort(), "sensitive%2Bkey");
        var settings = new PlaceSeedProperties(null, null, "50", "130", null, List.of("12", "39"),
                100, Duration.ofMillis(300), Duration.ofSeconds(2), Duration.ofSeconds(3), 2);
        client = new TourApiClient(api, settings);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void truncatedBodyStopsAfterThreeActualRequests() {
        body = "truncated";
        assertThatThrownBy(() -> client.detail("1")).isInstanceOf(TourApiResponse.Invalid.class)
                .hasNoCause().hasMessageNotContaining("sensitive").hasMessageNotContaining("serviceKey");
        assertThat(requests.get()).isEqualTo(3);
        assertThat(client.counts()).isEqualTo(new TourApiClient.Counts(0, 1, 2));
    }

    @Test
    void firstRequestLimitStopsBeforeNetwork() {
        org.springframework.test.util.ReflectionTestUtils.setField(client, "maxRequests", 0);
        assertThatThrownBy(() -> client.detail("1")).isInstanceOf(TourApiResponse.Stop.class);
        assertThat(requests.get()).isZero();
    }

    @Test
    void validatesBodyAndId() {
        body = """
                {"response":{"header":{"resultCode":"10"}}}
                """;
        assertThatThrownBy(() -> client.list("12", 1)).isInstanceOf(TourApiResponse.Invalid.class);
        body = """
                {"response":{"header":{"resultCode":"0000"},"body":{"items":{"item":[{"contentid":"2"}]}}}}
                """;
        assertThatThrownBy(() -> client.detail("1")).hasMessageContaining("ID");
        assertThat(client.detail("2")).isEqualTo(body);
        assertThat(requests.get()).isEqualTo(3);
    }

    @Test
    void quotaAndAuthenticationStopWithoutRetry() {
        body = """
                {"response":{"header":{"resultCode":"22"}}}
                """;
        assertThatThrownBy(() -> client.detail("1")).isInstanceOf(TourApiResponse.Stop.class);
        body = "<returnReasonCode>30</returnReasonCode>";
        assertThatThrownBy(() -> client.detail("1")).isInstanceOf(TourApiResponse.Stop.class);
        status = 429;
        body = "";
        assertThatThrownBy(() -> client.detail("1")).isInstanceOf(TourApiResponse.Stop.class);
        assertThat(requests.get()).isEqualTo(3);
    }
}
