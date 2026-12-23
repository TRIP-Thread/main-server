package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tripthread.domain.place.dto.PlaceItineraryContext;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlaceContextEnricherTest {

    @Test
    void classifiesIndoorOutdoorEnvironmentsAndComputesNearestDistances() {
        var oreum = new PlanPlace(1L, "가문이오름", "ATTRACTION", null,
                new BigDecimal("33.4018"), new BigDecimal("126.6876"), null, null);
        var cafe = new PlanPlace(2L, "감따남", "CAFE", null,
                new BigDecimal("33.2620"), new BigDecimal("126.4945"), null, null);
        var museum = new PlanPlace(3L, "제주현대미술관", "ATTRACTION", null,
                new BigDecimal("33.3396"), new BigDecimal("126.2656"), null, null);
        var nearOreum = new PlanPlace(4L, "가세오름", "ATTRACTION", null,
                new BigDecimal("33.3931"), new BigDecimal("126.7231"), null, null);

        var plan = new PlanResponse(1L, LocalDate.of(2027, 1, 8), LocalDate.of(2027, 1, 10),
                3, 1, List.of(oreum, cafe, museum, nearOreum), List.of());
        Map<Long, PlaceItineraryContext> contexts = Map.of(
                2L, new PlaceItineraryContext(2L, "제주", "서귀포시", "설명",
                        "비 오는 날 쉬어가기 좋은 따뜻한 감귤 디저트 카페. 연락처 010-1234-5678"),
                3L, new PlaceItineraryContext(3L, "제주", "제주시", "현대 예술 실내 전시 공간", null));

        var profiles = PlaceContextEnricher.buildProfiles(plan, contexts,
                s -> s.replaceAll("010-\\d{4}-\\d{4}", "[삭제]"));

        assertThat(profiles.get(1L).environment()).isEqualTo(PlaceContextEnricher.OUTDOOR);
        assertThat(profiles.get(2L).environment()).isEqualTo(PlaceContextEnricher.INDOOR);
        assertThat(profiles.get(3L).environment()).isEqualTo(PlaceContextEnricher.INDOOR);
        assertThat(profiles.get(2L).atmosphere()).contains("감귤 디저트 카페").doesNotContain("010-1234-5678");
        assertThat(profiles.get(1L).nearbyDistances()).isNotEmpty();
        assertThat(profiles.get(1L).nearbyDistances().getFirst().placeId()).isEqualTo(4L);
        assertThat(profiles.get(1L).nearbyDistances().getFirst().distanceKm()).isBetween(3.0, 4.0);
    }
}
