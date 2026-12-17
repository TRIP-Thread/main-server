package com.tripthread.domain.bootstrap.client;

import com.tripthread.domain.bootstrap.client.TourApiResponse.Invalid;
import com.tripthread.domain.bootstrap.client.TourApiResponse.Stop;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties;
import com.tripthread.domain.bootstrap.config.TourApiProperties;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("bootstrap")
@RequiredArgsConstructor
public class TourApiClient {

    private final TourApiProperties api;
    private final PlaceSeedProperties settings;
    @Value("${app.bootstrap.places.max-requests:2147483647}")
    private int maxRequests = Integer.MAX_VALUE;

    private int lists;
    private int details;
    private int retries;
    private long lastStart;

    public record Counts(int lists, int details, int retries) {}

    public Counts counts() {
        return new Counts(lists, details, retries);
    }

    public String list(String type, int page) {
        String query = "areaBasedList2?lDongRegnCd=" + settings.regionCode() + "&lDongSignguCd=" + settings.cityCode()
                + "&contentTypeId=" + type + "&arrange=A&pageNo=" + page + "&numOfRows=" + settings.pageSize();
        return request(query, true, raw -> TourApiResponse.page(raw, page, settings.pageSize()));
    }

    public String detail(String id) {
        if (!id.matches("[0-9]{1,100}")) {
            throw new IllegalArgumentException("잘못된 contentId");
        }
        return request("detailCommon2?contentId=" + id, false, raw -> TourApiResponse.overview(raw, id));
    }

    private String request(String query, boolean list, Consumer<String> validate) {
        if ((long) lists + details >= maxRequests) {
            throw new Stop("이번 실행의 최초 요청 상한에 도달했습니다.");
        }
        HttpRequest request = buildRequest(query);
        for (int attempt = 0; ; attempt++) {
            try {
                waitForSlot(attempt);
                if (attempt > 0) {
                    retries++;
                } else if (list) {
                    lists++;
                } else {
                    details++;
                }
                String raw = send(request);
                validate.accept(raw);
                return raw;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Stop("TourAPI 실행 중단");
            } catch (Invalid e) {
                if (!e.retryable || attempt >= settings.retries()) {
                    throw e;
                }
            }
        }
    }

    private HttpRequest buildRequest(String query) {
        if (api.serviceKey() == null || api.serviceKey().isBlank()) {
            throw new Stop("TourAPI 인증키 누락");
        }
        try {
            String key = api.serviceKey().strip();
            if (key.contains("%")) {
                key = URLDecoder.decode(key, StandardCharsets.UTF_8);
            }
            URI uri = URI.create(api.baseUrl() + "/" + query + "&MobileOS=ETC&MobileApp=TripThread&_type=json&serviceKey="
                    + URLEncoder.encode(key, StandardCharsets.UTF_8));
            if (!"https".equals(uri.getScheme()) && !"127.0.0.1".equals(uri.getHost())) {
                throw new Stop("TourAPI HTTPS 주소 필요");
            }
            return HttpRequest.newBuilder(uri).timeout(settings.requestTimeout()).GET().build();
        } catch (IllegalArgumentException e) {
            throw new Stop("TourAPI 설정 오류");
        }
    }

    private void waitForSlot(int attempt) throws InterruptedException {
        if (lastStart != 0) {
            Duration delay = settings.interval().minusNanos(System.nanoTime() - lastStart);
            if (attempt > 0 && delay.compareTo(Duration.ofSeconds(attempt)) < 0) {
                delay = Duration.ofSeconds(attempt);
            }
            if (delay.isPositive()) {
                Thread.sleep(delay);
            }
        }
        lastStart = System.nanoTime();
    }

    private String send(HttpRequest request) throws InterruptedException {
        // Do not reuse stale pooled connections, follow redirects or expose transport exceptions with the key.
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(settings.connectTimeout()).build()) {
            var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            HttpResponse<String> response;
            try {
                response = pending.get(settings.requestTimeout().toMillis(), TimeUnit.MILLISECONDS);
            } finally {
                pending.cancel(true);
            }
            int status = response.statusCode();
            if (status == 401 || status == 403 || status == 429) {
                throw new Stop("TourAPI 인증 또는 호출 한도 확인 필요");
            }
            TourApiResponse.checkGateway(response.body());
            if (status != 200) {
                throw new Invalid("TourAPI HTTP " + status, status >= 500 || status == 408);
            }
            return response.body();
        } catch (ExecutionException | TimeoutException e) {
            throw new Invalid("TourAPI 통신 실패", true);
        }
    }
}
