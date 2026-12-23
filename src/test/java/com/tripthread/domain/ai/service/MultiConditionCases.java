package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.service.ItineraryConstraints.Rule;
import com.tripthread.domain.ai.service.TripWeatherProvider.DailyWeather;
import com.tripthread.domain.place.dto.PlaceItineraryContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

final class MultiConditionCases {

    static final LocalDate START = LocalDate.of(2027, 1, 8);

    record Scenario(
            String id,
            String title,
            String prompt,
            List<DailyWeather> weather,
            List<Rule> expected
    ) {}

    static Map<Long, PlaceItineraryContext> placeContexts() {
        return Map.of(
                1L, new PlaceItineraryContext(1L, "제주", "제주시 구좌읍", "동부 한적한 능선 산책로가 있는 야외 오름",
                        "맑은 날 탁 트인 동부 전경과 능선 산책을 즐기기 좋은 야외 오름"),
                2L, new PlaceItineraryContext(2L, "제주", "서귀포시 표선면", "억새와 초원이 펼쳐진 완만한 오름",
                        "화창한 날 여유롭게 걷기 좋은 제주 동부 야외 오름"),
                3L, new PlaceItineraryContext(3L, "제주", "서귀포시 표선면", "드넓은 초원과 풍력발전기가 어우러진 드라이브 명소",
                        "맑은 하늘 아래 풍력발전기 전망과 사진 촬영에 어울리는 야외 명소"),
                4L, new PlaceItineraryContext(4L, "제주", "서귀포시 남원읍", "감귤 체험과 포토존이 있는 야외 감귤 농장",
                        "햇살 좋은 날 감귤 따기 체험과 산책을 즐기는 야외 감귤밭"),
                5L, new PlaceItineraryContext(5L, "제주", "서귀포시 남원읍", "숲길과 암벽 풍경이 어우러진 야외 오름",
                        "자연 숲길 트레킹을 즐기는 한적한 야외 오름"),
                6L, new PlaceItineraryContext(6L, "제주", "서귀포시 남원읍", "감귤 디저트와 따뜻한 음료를 즐기는 감성 실내 카페",
                        "비 오는 날에도 창밖 감귤밭을 보며 쉬기 좋은 아늑한 실내 카페"),
                7L, new PlaceItineraryContext(7L, "제주", "서귀포시 안덕면", "서남부 한라산과 바다 전망이 트이는 야외 오름",
                        "맑은 날 서남부 풍경을 조망하기 좋은 야외 산책 오름"),
                8L, new PlaceItineraryContext(8L, "제주", "서귀포시 안덕면", "차분한 정원 뷰와 커피를 즐기는 실내 카페",
                        "비 오는 날 조용히 머물며 정원 분위기를 느끼기 좋은 실내 감성 카페"),
                9L, new PlaceItineraryContext(9L, "제주", "제주시 한림읍", "그림과 소품이 어우러진 갤러리 감성의 실내 카페",
                        "날씨가 궂을 때 따뜻한 조명 아래 머물기 좋은 아기자기한 실내 그림 카페")
        );
    }

    static List<Scenario> all() {
        var clearAll = List.of(
                weather(1, "CLEAR", "맑음", 6.0, 14.0, 10),
                weather(2, "CLEAR", "맑음", 7.0, 15.0, 10),
                weather(3, "CLEAR", "맑음", 6.5, 14.5, 15));
        return List.of(
                new Scenario("weather-rain-indoor-mix",
                        "날씨 맞춤 실내·야외 + 방문 상한 + 필수 장소",
                        """
                        첫날은 날씨가 맑으니 가문이오름(감은이오름)에서 시작해 야외 관광지 위주로 둘러보고 싶어요.
                        둘째 날은 비 예보가 있으니 실내에서 아늑하게 쉬기 좋은 카페 위주로 짜 주시고, 감따남은 둘째 날에 꼭 넣어 주세요.
                        셋째 날은 가을동화 감귤밭에 꼭 들르고, 매일 방문 장소는 최대 세 곳까지만 동선 짧게 추천해 주세요.
                        """,
                        List.of(
                                weather(1, "CLEAR", "맑음", 6.0, 14.0, 10),
                                weather(2, "RAIN", "비", 5.0, 11.0, 85),
                                weather(3, "CLEAR", "맑음", 6.0, 14.5, 15)),
                        List.of(
                                new Rule("FIRST", 1, 1L, null, null, null),
                                new Rule("PREFER_OUTDOOR", 1, null, null, null, null),
                                new Rule("PREFER_INDOOR", 2, null, null, null, null),
                                new Rule("INCLUDE", 2, 6L, null, null, null),
                                new Rule("INCLUDE", 3, 4L, null, null, null),
                                new Rule("MAX_VISITS", null, null, null, null, 3))),

                new Scenario("rainy-final-day-vibe",
                        "우천일 실내 분위기 + 카테고리 상한 + 선후 순서",
                        """
                        첫날은 관광지를 최대 한 곳만 여유롭게 넣어 주세요.
                        둘째 날은 날씨가 맑으니 야외 위주로 세 곳 이상 방문하고, 그날 각시바위오름을 감따남보다 먼저 방문해 주세요.
                        셋째 날은 비가 오니 실내 분위기 좋은 곳 위주로 구성하고, 마지막은 날쌘카페 제주그림카페점으로 마무리해 주세요.
                        """,
                        List.of(
                                weather(1, "CLOUDY", "흐림", 6.5, 13.0, 20),
                                weather(2, "CLEAR", "맑음", 7.0, 15.0, 10),
                                weather(3, "RAIN", "비", 5.0, 10.5, 90)),
                        List.of(
                                new Rule("MAX_CATEGORY", 1, null, null, "ATTRACTION", 1),
                                new Rule("PREFER_OUTDOOR", 2, null, null, null, null),
                                new Rule("MIN_VISITS", 2, null, null, null, 3),
                                new Rule("BEFORE", 2, 5L, 6L, null, null),
                                new Rule("PREFER_INDOOR", 3, null, null, null, null),
                                new Rule("LAST", 3, 9L, null, null, null))),

                new Scenario("free-day-and-limits",
                        "휴식일 + 장소 제외 + 시작·선후 + 일별 상한",
                        """
                        둘째 날은 하루 종일 쉬고 싶어서 방문 일정을 비워 주세요. 각시바위오름은 이번 여행에서 빼 주세요.
                        첫날은 가문이오름(감은이오름)에서 시작하고, 그날 가세오름을 감따남보다 먼저 방문해 주세요.
                        셋째 날에는 가을동화 감귤밭에 꼭 들르고, 그날 방문하는 곳은 모두 합쳐 세 곳을 넘기지 말아 주세요.
                        """,
                        clearAll,
                        List.of(
                                new Rule("FREE_DAY", 2, null, null, null, null),
                                new Rule("EXCLUDE", null, 5L, null, null, null),
                                new Rule("FIRST", 1, 1L, null, null, null),
                                new Rule("BEFORE", 1, 2L, 6L, null, null),
                                new Rule("INCLUDE", 3, 4L, null, null, null),
                                new Rule("MAX_VISITS", 3, null, null, null, 3))),

                new Scenario("daily-cafe-pace-order",
                        "매일 카페 필수 + 일별 최대 3곳 + 첫/마지막·선후",
                        """
                        매일 카페에 적어도 한 곳은 들르고 싶어요. 카페까지 포함해서 하루에 최대 세 곳만 방문하게 짜 주세요.
                        첫날 마지막 방문지는 감따남으로 하고, 둘째 날엔 가을동화 감귤밭에 꼭 들러 주세요.
                        셋째 날은 가시오름에서 시작해 주세요. 여행 전체 순서로 봤을 때 가시리국산화풍력발전단지는 가을동화 감귤밭보다 먼저 방문하고 싶어요.
                        """,
                        clearAll,
                        List.of(
                                new Rule("MIN_CATEGORY", null, null, null, "CAFE", 1),
                                new Rule("MAX_VISITS", null, null, null, null, 3),
                                new Rule("LAST", 1, 6L, null, null, null),
                                new Rule("INCLUDE", 2, 4L, null, null, null),
                                new Rule("FIRST", 3, 7L, null, null, null),
                                new Rule("BEFORE", null, 3L, 4L, null, null))),

                new Scenario("rainy-start-rest-end",
                        "첫날 우천 실내 + 둘째 날 야외 + 셋째 날 휴식",
                        """
                        첫날은 비가 와서 실내 카페 분위기 위주로 일정 짜고 마지막은 나비정원으로 해 주세요.
                        둘째 날은 날씨가 맑으니 야외 관광지 위주로 돌고, 여행 전체 순서에서 가을동화 감귤밭을 가시오름보다 먼저 방문해 주세요.
                        셋째 날에는 쉬려고 하니 방문할 곳을 하나도 잡지 말아 주세요. 날쌘카페 제주그림카페점도 여행 중에 꼭 들러 주세요.
                        """,
                        List.of(
                                weather(1, "RAIN", "비", 5.5, 11.0, 80),
                                weather(2, "CLEAR", "맑음", 7.0, 15.0, 10),
                                weather(3, "CLOUDY", "흐림", 6.0, 13.0, 30)),
                        List.of(
                                new Rule("PREFER_INDOOR", 1, null, null, null, null),
                                new Rule("LAST", 1, 8L, null, null, null),
                                new Rule("PREFER_OUTDOOR", 2, null, null, null, null),
                                new Rule("BEFORE", null, 4L, 7L, null, null),
                                new Rule("FREE_DAY", 3, null, null, null, null),
                                new Rule("INCLUDE", null, 9L, null, null, null))),

                new Scenario("daily-min-visits-cafe-cap",
                        "매일 최소 2곳 + 카페 상한 + 필수·특정일 제외",
                        """
                        하루에 두 곳 이상은 둘러보고 싶어요. 카페는 하루에 한 곳까지만 넣어 주세요.
                        가시리국산화풍력발전단지는 날짜에 상관없이 꼭 들르고, 가을동화 감귤밭은 첫날에 방문해 주세요.
                        가시오름은 둘째 날 일정에서 빼 주세요.
                        """,
                        clearAll,
                        List.of(
                                new Rule("MIN_VISITS", null, null, null, null, 2),
                                new Rule("MAX_CATEGORY", null, null, null, "CAFE", 1),
                                new Rule("INCLUDE", null, 3L, null, null, null),
                                new Rule("INCLUDE", 1, 4L, null, null, null),
                                new Rule("EXCLUDE", 2, 7L, null, null, null)))
        );
    }

    private static DailyWeather weather(int day, String cond, String label, double min, double max, int prob) {
        return new DailyWeather(day, START.plusDays(day - 1L), cond, label, min, max, prob);
    }
}
