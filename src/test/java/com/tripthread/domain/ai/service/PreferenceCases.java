package com.tripthread.domain.ai.service;

import java.util.List;

final class PreferenceCases {

    record Case(String id, String prompt, List<ItineraryConstraints.Rule> expected) {}

    static List<Case> all() {
        return List.of(
                // 방문 예시: 1일 차 [1, 2, 6], 2일 차 [], 3일 차 [7, 4, 8]
                new Case("free-day", """
                        둘째 날은 하루 종일 쉬고 싶어서 방문 일정을 비워 주세요. 각시바위오름은 이번 여행에서 빼 주세요.
                        첫날은 가문이오름(감은이오름)에서 시작하고, 그날 가세오름을 감따남보다 먼저 방문해 주세요.
                        셋째 날에는 가을동화 감귤밭에 꼭 들르고, 그날 방문하는 곳은 모두 합쳐 세 곳을 넘기지 말아 주세요.
                        """, List.of(
                        new ItineraryConstraints.Rule("FREE_DAY", 2, null, null, null, null),
                        new ItineraryConstraints.Rule("EXCLUDE", null, 5L, null, null, null),
                        new ItineraryConstraints.Rule("FIRST", 1, 1L, null, null, null),
                        new ItineraryConstraints.Rule("BEFORE", 1, 2L, 6L, null, null),
                        new ItineraryConstraints.Rule("INCLUDE", 3, 4L, null, null, null),
                        new ItineraryConstraints.Rule("MAX_VISITS", 3, null, null, null, 3))),

                // 방문 예시: 1일 차 [1, 3, 6], 2일 차 [4, 8, 5], 3일 차 [7, 9, 2]
                new Case("daily-cafe", """
                        매일 카페에 적어도 한 곳은 들르고 싶어요. 카페까지 포함해서 하루에 최대 세 곳만 방문하게 짜 주세요.
                        첫날 마지막 방문지는 감따남으로 하고, 둘째 날엔 가을동화 감귤밭에 꼭 들러 주세요.
                        셋째 날은 가시오름에서 시작해 주세요. 여행 전체 순서로 봤을 때 가시리국산화풍력발전단지는 가을동화 감귤밭보다 먼저 방문하고 싶어요.
                        """, List.of(
                        new ItineraryConstraints.Rule("MIN_CATEGORY", null, null, null, "CAFE", 1),
                        new ItineraryConstraints.Rule("MAX_VISITS", null, null, null, null, 3),
                        new ItineraryConstraints.Rule("LAST", 1, 6L, null, null, null),
                        new ItineraryConstraints.Rule("INCLUDE", 2, 4L, null, null, null),
                        new ItineraryConstraints.Rule("FIRST", 3, 7L, null, null, null),
                        new ItineraryConstraints.Rule("BEFORE", null, 3L, 4L, null, null))),

                // 방문 예시: 1일 차 [1, 8], 2일 차 [4, 5, 6], 3일 차 [7, 3, 9]
                new Case("day-specific-pace", """
                        첫날은 관광지를 최대 한 곳만 넣어 주세요. 둘째 날은 세 곳 이상 방문하고 싶고, 나비정원은 그날 일정에서 빼 주세요.
                        둘째 날에는 각시바위오름을 감따남보다 먼저 방문해 주세요.
                        셋째 날은 가시리국산화풍력발전단지에 꼭 들르고, 마지막 방문지는 날쌘카페 제주그림카페점으로 해 주세요.
                        """, List.of(
                        new ItineraryConstraints.Rule("MAX_CATEGORY", 1, null, null, "ATTRACTION", 1),
                        new ItineraryConstraints.Rule("MIN_VISITS", 2, null, null, null, 3),
                        new ItineraryConstraints.Rule("EXCLUDE", 2, 8L, null, null, null),
                        new ItineraryConstraints.Rule("BEFORE", 2, 5L, 6L, null, null),
                        new ItineraryConstraints.Rule("INCLUDE", 3, 3L, null, null, null),
                        new ItineraryConstraints.Rule("LAST", 3, 9L, null, null, null))),

                // 방문 예시: 1일 차 [4, 8], 2일 차 [3, 5, 6], 3일 차 [7, 9]
                new Case("daily-visit-minimum", """
                        하루에 두 곳 이상은 둘러보고 싶어요. 카페는 하루에 한 곳까지만 넣어 주세요.
                        가시리국산화풍력발전단지는 날짜에 상관없이 꼭 들르고, 가을동화 감귤밭은 첫날에 방문해 주세요.
                        가시오름은 둘째 날 일정에서 빼 주세요.
                        """, List.of(
                        new ItineraryConstraints.Rule("MIN_VISITS", null, null, null, null, 2),
                        new ItineraryConstraints.Rule("MAX_CATEGORY", null, null, null, "CAFE", 1),
                        new ItineraryConstraints.Rule("INCLUDE", null, 3L, null, null, null),
                        new ItineraryConstraints.Rule("INCLUDE", 1, 4L, null, null, null),
                        new ItineraryConstraints.Rule("EXCLUDE", 2, 7L, null, null, null))),

                // 방문 예시: 1일 차 [5, 6], 2일 차 [1, 2, 9], 3일 차 [7, 8]
                new Case("first-day-endpoints", """
                        첫날은 각시바위오름에서 시작하고 감따남에서 방문 일정을 마치고 싶어요.
                        둘째 날에는 관광지를 두 곳 이상 들러 주세요. 셋째 날에는 나비정원에 꼭 가고,
                        날쌘카페 제주그림카페점은 셋째 날 일정에서 빼 주세요.
                        """, List.of(
                        new ItineraryConstraints.Rule("FIRST", 1, 5L, null, null, null),
                        new ItineraryConstraints.Rule("LAST", 1, 6L, null, null, null),
                        new ItineraryConstraints.Rule("MIN_CATEGORY", 2, null, null, "ATTRACTION", 2),
                        new ItineraryConstraints.Rule("INCLUDE", 3, 8L, null, null, null),
                        new ItineraryConstraints.Rule("EXCLUDE", 3, 9L, null, null, null))),

                // 방문 예시: 1일 차 [4, 9, 8], 2일 차 [7, 2, 6], 3일 차 []
                new Case("last-day-free", """
                        셋째 날에는 쉬려고 하니 방문할 곳을 하나도 잡지 말아 주세요. 첫날 마지막은 나비정원으로 해 주세요.
                        둘째 날에는 카페를 적어도 한 곳 들르고, 관광지는 최대 두 곳만 방문하고 싶어요.
                        날짜와 상관없이 여행 전체 순서에서 가을동화 감귤밭을 가시오름보다 먼저 방문하고,
                        날쌘카페 제주그림카페점도 여행 중에 꼭 들러 주세요.
                        """, List.of(
                        new ItineraryConstraints.Rule("FREE_DAY", 3, null, null, null, null),
                        new ItineraryConstraints.Rule("LAST", 1, 8L, null, null, null),
                        new ItineraryConstraints.Rule("MIN_CATEGORY", 2, null, null, "CAFE", 1),
                        new ItineraryConstraints.Rule("MAX_CATEGORY", 2, null, null, "ATTRACTION", 2),
                        new ItineraryConstraints.Rule("BEFORE", null, 4L, 7L, null, null),
                        new ItineraryConstraints.Rule("INCLUDE", null, 9L, null, null, null))));
    }
}
