package com.tripthread.domain.plan.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.tripthread.domain.plan.dto.response.DayRouteResponse.Leg;
import com.tripthread.domain.plan.dto.response.DayRouteResponse.Point;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class KakaoRouteClient {

    private final RestClient http;
    private final String key;

    @Autowired
    public KakaoRouteClient(@Value("${app.kakao.route-key:}") String key) {
        this(key, buildClient());
    }

    KakaoRouteClient(String key, RestClient http) {
        this.http = http;
        this.key = key.trim();
    }

    private static RestClient buildClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory).build();
    }

    public List<Leg> fetch(List<PlanPlace> places) {
        if (key.isBlank()) {
            throw unavailable();
        }
        List<Location> stops = places.stream().map(p -> new Location(p.longitude(), p.latitude())).toList();
        Request request = new Request(stops.getFirst(), stops.getLast(), stops.subList(1, stops.size() - 1), false);
        Result result;
        try {
            result = http.post().uri("https://apis-navi.kakaomobility.com/v1/waypoints/directions")
                    .header(HttpHeaders.AUTHORIZATION, "KakaoAK " + key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request).retrieve().body(Result.class);
        } catch (RestClientException exception) {
            throw unavailable();
        }

        if (result == null || result.routes() == null || result.routes().isEmpty()) {
            throw unavailable();
        }
        Route route = result.routes().getFirst();
        if (route == null || !Integer.valueOf(0).equals(route.code()) || route.sections() == null
                || route.sections().size() != places.size() - 1) {
            throw unavailable();
        }
        List<Leg> legs = new ArrayList<>();
        for (int i = 0; i < route.sections().size(); i++) {
            Section section = route.sections().get(i);
            if (section == null || section.distance() == null || section.distance() < 0
                    || section.duration() == null || section.duration() < 0 || section.roads() == null) {
                throw unavailable();
            }
            legs.add(new Leg(places.get(i).placeId(), places.get(i + 1).placeId(),
                    section.distance(), section.duration(), path(section.roads())));
        }
        return List.copyOf(legs);
    }

    private List<Point> path(List<Road> roads) {
        List<Point> points = new ArrayList<>();
        for (Road road : roads) {
            if (road == null || road.vertexes() == null || road.vertexes().size() < 4
                    || road.vertexes().size() % 2 != 0) {
                throw unavailable();
            }
            List<Double> values = road.vertexes();
            for (int i = 0; i < values.size(); i += 2) {
                Double lng = values.get(i);
                Double lat = values.get(i + 1);
                if (lat == null || lng == null || !Double.isFinite(lat) || !Double.isFinite(lng)
                        || Math.abs(lat) > 90 || Math.abs(lng) > 180 || (lat == 0 && lng == 0)) {
                    throw unavailable();
                }
                Point point = new Point(lat, lng);
                if (points.isEmpty() || !point.equals(points.getLast())) {
                    points.add(point);
                }
            }
        }
        if (points.size() < 2) {
            throw unavailable();
        }
        return List.copyOf(points);
    }

    private BusinessException unavailable() {
        return new BusinessException(ErrorCode.PLAN_ROUTE_UNAVAILABLE);
    }

    private record Location(BigDecimal x, BigDecimal y) {}
    private record Request(Location origin, Location destination, List<Location> waypoints, boolean summary) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Result(List<Route> routes) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Route(@JsonProperty("result_code") Integer code, List<Section> sections) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Section(Integer distance, Integer duration, List<Road> roads) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Road(List<Double> vertexes) {}
}
