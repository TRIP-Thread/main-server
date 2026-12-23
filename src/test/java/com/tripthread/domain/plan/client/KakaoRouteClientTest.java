package com.tripthread.domain.plan.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.tripthread.domain.plan.dto.response.DayRouteResponse.Point;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class KakaoRouteClientTest {
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final KakaoRouteClient client = new KakaoRouteClient("test", builder.build());

    private PlanPlace place(int order) {
        return new PlanPlace((long) order, "비공개", "CAFE", null, BigDecimal.valueOf(33),
                BigDecimal.valueOf(126 + order), 1, order);
    }

    @Test
    void preservesWaypointOrderAndConvertsLongitudeFirstPairs() {
        server.expect(requestTo("https://apis-navi.kakaomobility.com/v1/waypoints/directions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "KakaoAK test"))
                .andExpect(content().json("""
                        {"origin":{"x":127,"y":33},"waypoints":[{"x":128,"y":33}],
                         "destination":{"x":129,"y":33},"summary":false}
                        """))
                .andRespond(withSuccess("""
                        {"routes":[{"result_code":0,"summary":{},"sections":[
                          {"distance":100,"duration":30,"roads":[{"vertexes":[127,33,127.5,33.1]},
                          {"vertexes":[127.5,33.1,128,33]}]},
                          {"distance":200,"duration":40,"roads":[{"vertexes":[128,33,129,33]}]}
                        ]}]}
                        """, MediaType.APPLICATION_JSON));
        var legs = client.fetch(List.of(place(1), place(2), place(3)));
        assertThat(legs).hasSize(2);
        assertThat(legs.getFirst().path()).containsExactly(
                new Point(33, 127), new Point(33.1, 127.5), new Point(33, 128));
        assertThat(legs.getLast().fromPlaceId()).isEqualTo(2L);
        assertThat(legs.getLast().toPlaceId()).isEqualTo(3L);
        assertThat(legs.getLast().durationSeconds()).isEqualTo(40);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"routes\":[{\"result_code\":104}]}",
            "{\"routes\":[{\"result_code\":0,\"sections\":[]}]}",
            """
            {"routes":[{"result_code":0,"sections":[{"distance":10,"duration":1,
            "roads":[{"vertexes":[127,33,128,33,129]}]}]}]}
            """})
    void rejectsPartialOrInvalidRoutes(String response) {
        server.expect(anything()).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.fetch(List.of(place(1), place(2))))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PLAN_ROUTE_UNAVAILABLE));
    }

    @Test
    void hidesExternalErrorsAndSkipsCallsWithoutKey() {
        var stops = List.of(place(1), place(2));
        assertThatThrownBy(() -> new KakaoRouteClient("", builder.build()).fetch(stops))
                .isInstanceOf(BusinessException.class);
        server.expect(anything()).andRespond(withServerError().body("internal provider details"));
        assertThatThrownBy(() -> client.fetch(stops)).isInstanceOf(BusinessException.class)
                .hasMessage(ErrorCode.PLAN_ROUTE_UNAVAILABLE.getMessage());
        server.verify();
    }
}
