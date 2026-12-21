package com.tripthread.domain.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.openai.errors.OpenAIServiceException;
import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.net.SocketTimeoutException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import tools.jackson.databind.json.JsonMapper;

class AiContentGenerationServiceTest {
    private final ChatModel chat = mock(ChatModel.class);
    private final AiContentGenerationService ai = new AiContentGenerationServiceImpl(chat,
            JsonMapper.builder().build(), "test-model", "test-key");
    private final SeedPlace place = new SeedPlace(1234, "가게", PlaceCategory.CAFE, "서귀포시",
            null, 33.2, 126.5, "https://image");

    private void respond(String text) {
        when(chat.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void limitsInputAndUsesConfiguredModelWhenMetadataMissing() {
        respond("가게는 서귀포시에 있다. 카페로 분류된다.");
        assertThat(ai.generatePlaceSummary(place).model()).isEqualTo("test-model");
        var prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chat).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions().getFirst().getText())
                .contains("해라체", "두 문장").doesNotContain("SNS");
        assertThat(prompt.getValue().getInstructions().getLast().getText())
                .contains("가게", "CAFE", "서귀포시", "description")
                .doesNotContain("1234", "33.2", "126.5", "https://image");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "한 문장이다.", "첫째. 둘째. 셋째. 넷째.", "가게에 다녀왔어요. 직접 먹어봤어요."})
    void rejectsInvalidSummary(String text) {
        respond(text);
        assertThatThrownBy(() -> ai.generatePlaceSummary(place)).isInstanceOf(AiGenerationFailure.class);
    }

    @Test
    void preventsGeneralizedSlopeAdviceInCourse() {
        var mountain = attraction("가시오름", "동남쪽은 가파르고 서북쪽은 완만하다.");
        respond("가시오름은 동남쪽을 제외한 다른 방향이 완만하다. 이어서 가게에 들른다.");
        assertThatThrownBy(() -> ai.generateInitialFeed(List.of(mountain, place))).hasMessageContaining("경사");
        respond("가시오름에서 풍경을 감상하고 가게에서 쉬어 가자.");
        assertThat(ai.generateInitialFeed(List.of(mountain, place)).text()).contains("가시오름", "가게");
    }

    @Test
    void keepsFeedLineBreaksAndEmojiButSummariesRemainOneParagraph() {
        respond("  뭐 마실래? ☕  \r\n\r\n\r\n 가게에서   만나자! ");
        assertThat(ai.generateInitialFeed(List.of(place)).text()).isEqualTo("뭐 마실래? ☕\n\n가게에서 만나자!");
        var prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chat).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions().getFirst().getText())
                .contains("SNS", "경험담").doesNotContain("해라체", "장소명으로 시작");

        respond("가게는 카페다.\n음료를 판다.");
        assertThat(ai.generatePlaceSummary(place).text()).isEqualTo("가게는 카페다. 음료를 판다.");
    }

    @Test
    void rejectsOversizedFeedMissingPlaceAndFakeReviews() {
        for (String text : List.of("가게" + "가".repeat(999), "다른 장소 소개", "가게에서 먹어봤어요.",
                "주말에\n가게 갔다 왔어 ☕", "가게에서\n커피 마셨어!", "가게\n먹어 봤는데 맛있어")) {
            respond(text);
            assertThatThrownBy(() -> ai.generateInitialFeed(List.of(place))).isInstanceOf(AiGenerationFailure.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"가게에 갔어요. 커피가 있다.", "가게에는 커피가 있다. 커피를 마셨다.", "가게에는 국수가 있다. 국수를 먹었다."})
    void rejectsBasicPastVisitExpressionsInSummaryAndFeed(String text) {
        respond(text);
        assertThatThrownBy(() -> ai.generatePlaceSummary(place)).hasMessageContaining("체험 표현");
        assertThatThrownBy(() -> ai.generateInitialFeed(List.of(place))).hasMessageContaining("체험 표현");
    }

    @Test
    void allowsSuggestionsWithoutClaimingAVisit() {
        String text = "가게에 가면 커피 한 잔 마시고 가자.";
        respond(text);
        assertThat(ai.generateInitialFeed(List.of(place)).text()).isEqualTo(text);
    }

    @Test
    void excludesDisputedLocationsAndKeepsTheRealAlias() {
        var mountain = attraction("가문이오름(감은이오름)", "제주시 구좌읍에 있는 봉우리다. 숲이 울창하다. 근처에 다른 오름이 있다.");
        respond("가문이오름(감은이오름)은 오름이다. 숲이 울창하다.");
        assertThat(ai.generatePlaceSummary(mountain).text()).contains("가문이오름(감은이오름)");
        var prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chat).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions().getLast().getText())
                .contains("숲이 울창하다").doesNotContain("제주시", "구좌읍", "서귀포", "표선면", "근처");

        respond("가문이오름(감은이오름)은 표선면에 있다. 숲이 울창하다.");
        assertThatThrownBy(() -> ai.generatePlaceSummary(mountain)).hasMessageContaining("위치");
    }

    @Test
    void limitsAddressToDistrictWhenDescriptionIsAvailable() {
        var cafe = new SeedPlace(1, "카페", PlaceCategory.CAFE, "제주특별자치도 서귀포시 대정읍 신영로 60-7",
                "정원 카페다.", 33.2, 126.5, "image");
        assertThat(SeedContentPolicy.facts(cafe).address()).isEqualTo("서귀포시 대정읍");
    }

    @Test
    void keepsDescriptionsThatExplicitlyCoverBothCities() {
        var border = attraction("두산봉", "서귀포시와 제주시에 걸쳐 있는 오름이다.");
        assertThat(SeedContentPolicy.facts(border).description()).isEqualTo(border.description());
        assertThat(SeedContentPolicy.facts(border).address()).isEqualTo(border.address());
    }

    @Test
    void avoidsReversingTrailRestrictionsOrGeneralizingThemToTheEntireMountain() {
        var mountain = attraction("가세오름", "봉우리가 두 갈래다. 이 봉우리들은 탐방로도 있지 않아 찾기 어렵다. 탐방로가 복잡하다.");
        assertThat(SeedContentPolicy.facts(mountain).description()).isEqualTo("봉우리가 두 갈래다.");
        respond("가세오름은 봉우리가 두 갈래다. 탐방로가 있어 찾기 쉽다.");
        assertThatThrownBy(() -> ai.generatePlaceSummary(mountain)).hasMessageContaining("경로");
        respond("가세오름 전체에 탐방로가 없다.");
        assertThatThrownBy(() -> ai.generateInitialFeed(List.of(mountain))).hasMessageContaining("경로");
    }

    @ParameterizedTest
    @ValueSource(strings = {"가게(가게)는 카페다. 음료를 판다.", "가게 가게는 카페다. 음료를 판다.",
            "소개문에 따르면 가게는 카페다. 음료를 판다.", "가게는 카페다. 소개문에 따르면, 음료를 판다."})
    void removesOnlyRedundantNamesAndSourcePrefixes(String text) {
        respond(text);
        assertThat(ai.generatePlaceSummary(place).text()).isEqualTo("가게는 카페다. 음료를 판다.");
        assertThat(ai.generateInitialFeed(List.of(place)).text()).isEqualTo("가게는 카페다. 음료를 판다.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"가게(가게는 카페다. 음료를 판다.", "가게는 카페로 소개되어 있다. 음료를 판다."})
    void rejectsMalformedDuplicatesAndRemainingAttribution(String text) {
        respond(text);
        assertThatThrownBy(() -> ai.generatePlaceSummary(place)).isInstanceOf(AiGenerationFailure.class);
        assertThatThrownBy(() -> ai.generateInitialFeed(List.of(place))).isInstanceOf(AiGenerationFailure.class);
    }

    private SeedPlace attraction(String name, String description) {
        return new SeedPlace(1, name, PlaceCategory.ATTRACTION, "서귀포시 표선면", description, 33.2, 126.5, "image");
    }

    @Test
    void distinguishesTimeoutAndFatalQuotaWithoutLeakingProviderMessage() {
        assertThat(AiGenerationFailure.classify(new RuntimeException(new SocketTimeoutException())).timeout()).isTrue();
        var quota = mock(OpenAIServiceException.class);
        when(quota.statusCode()).thenReturn(429);
        var failure = AiGenerationFailure.classify(new RuntimeException("sensitive", quota));
        assertThat(failure.stop()).isTrue();
        assertThat(failure.getMessage()).contains("429").doesNotContain("sensitive");
    }
}
