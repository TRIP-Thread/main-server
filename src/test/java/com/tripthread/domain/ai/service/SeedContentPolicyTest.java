package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SeedContentPolicyTest {

    private SeedPlace place(String description) {
        return new SeedPlace(9, "가게", PlaceCategory.RESTAURANT, "서귀포시 표선면 성읍리",
                description, 33.2, 126.5, "image");
    }

    @Test
    void removesBothDistrictsWhenAdministrativeLocationConflictsWithAddress() {
        var p = place("행정구역상 성산읍 신풍리에 해당된다. 전통차를 만든다.");
        var facts = SeedContentPolicy.summaryFacts(p);
        assertThat(facts.address()).isNull();
        assertThat(facts.description()).isEqualTo("전통차를 만든다.");
        for (String town : List.of("표선면", "성산읍")) {
            assertThatThrownBy(() -> SeedContentPolicy.validate("가게는 " + town + "에 있다.", List.of(p)))
                    .hasMessageContaining("위치");
        }
        assertThat(SeedContentPolicy.summaryFacts(place("성산읍으로 가는 길에 있다.")).address())
                .isEqualTo("서귀포시 표선면");
    }

    @Test
    void correctsUnambiguousTopicParticlesOnly() {
        assertThat(SeedContentPolicy.correctTopicParticle("덴드리은 카페다.", "덴드리")).isEqualTo("덴드리는 카페다.");
        assertThat(SeedContentPolicy.correctTopicParticle("식당는 넓다.", "식당")).isEqualTo("식당은 넓다.");
        assertThat(SeedContentPolicy.correctTopicParticle("갈중이(천연염색체험)은 넓다.", "갈중이(천연염색체험)"))
                .isEqualTo("갈중이(천연염색체험)는 넓다.");
        assertThat(SeedContentPolicy.correctTopicParticle("ABC은 카페다.", "ABC")).isEqualTo("ABC은 카페다.");
        assertThat(SeedContentPolicy.correctTopicParticle("제주는커녕", "제주")).isEqualTo("제주는커녕");
        assertThatThrownBy(() -> SeedContentPolicy.validateSummary("가게은 넓다.", place(null)))
                .hasMessageContaining("조사");
    }

    @ParameterizedTest
    @ValueSource(strings = {"차로 2분 거리에 있다.", "30분가량 오르면 정상이다.", "도보 10분이다.",
            "저렴한 가격으로 제공한다.", "가성비가 좋다.", "한 그릇에 8,000원이다."})
    void filtersTravelTimeAndPriceButKeepsCookingTimes(String sentence) {
        String cooking = "12시간 우린 육수를 쓴다.";
        var p = place(sentence + " " + cooking);
        assertThat(SeedContentPolicy.summaryFacts(p).description()).isEqualTo(cooking);
        assertThatThrownBy(() -> SeedContentPolicy.validateSummary(sentence, p)).hasMessageContaining("이동 시간 또는 가격");
        SeedContentPolicy.validateSummary(cooking, p);
    }

    @Test
    void normalizesLongRunsOfTheSamePlaceName() {
        assertThat(SeedContentPolicy.normalize("가게 ".repeat(8192) + "가게는 카페다.", List.of(place(null))))
                .isEqualTo("가게는 카페다.");
    }

    @Test
    void scansLongNonPriceNumbersWithoutRescanningFromEachDigit() {
        String description = "번호는 " + "123,".repeat(20_000) + "123이다.";
        assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> assertThat(SeedContentPolicy.summaryFacts(place(description)).description()).isEqualTo(description));
    }

    @Test
    void rejectsUnsubstantiatedServiceAndWalkingDirections() {
        assertThatThrownBy(() -> SeedContentPolicy.validateSummary("서귀포시에서 운영하는 식당이다.", place("서귀포시 소재 식당이다.")))
                .hasMessageContaining("운영 주체");
        assertThatThrownBy(() -> SeedContentPolicy.validateSummary("미역국이 함께 나온다.", place("미역국이 인기다.")))
                .hasMessageContaining("기본 제공");
        SeedContentPolicy.validateSummary("밥이 함께 나온다.", place("밥이 함께 나와 든든하다."));
        assertThatThrownBy(() -> SeedContentPolicy.validateSummary("산책로를 따라 올라가면 섬이 보인다.",
                place("정원에 산책로가 있고 섬이 보인다."))).hasMessageContaining("이동 방향");
    }
}
