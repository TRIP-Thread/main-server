package com.tripthread.domain.ai.service;

import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;

@Slf4j
final class SeedContentPolicy {
    record Facts(String name, PlaceCategory category, String address, String description) {}

    private static final Pattern SENTENCE_BREAK = Pattern.compile("(?<=[.!?。])\\s+|\\R+");
    private static final Pattern DISTRICT = Pattern.compile("서귀포시(?:\\s+[가-힣]+[읍면](?=\\s|$))?");
    private static final Pattern TOWN = Pattern.compile("대정읍|남원읍|성산읍|안덕면|표선면");
    private static final Pattern ADMIN_AREA = Pattern.compile(
            "행정구역\\s*상(?:으로)?(?:은|는)?\\s*(?:서귀포시\\s*)?(" + TOWN.pattern() + ")");
    private static final Pattern LOCATION = Pattern.compile(
            "제주시|서귀포|제주특별자치도|인근|근처|주변|마주하|마주한|군락|동쪽|서쪽|남쪽|북쪽");
    private static final Pattern TRAIL = Pattern.compile("(?:탐방로|등산로|산책로|탐방길|등산길)");
    private static final Pattern RESTRICTED_TRAIL = Pattern.compile(
            TRAIL.pattern() + "[^.!?。\\n]{0,20}(?:없|있지\\s*않|금지|불가|통제)");
    private static final Pattern ATTRIBUTION = Pattern.compile(
            "소개문|설명문|원문|제공된 자료|자료에 따르|소개되[어었]|언급되|알려져 있|다고 한다|라고 한다");
    private static final Pattern SOURCE_PREFIX = Pattern.compile(
            "(^|(?<=[.!?。] ))(?:소개문|설명문|원문)에 따르면,?\\s+");
    private static final Pattern SLOPE = Pattern.compile("가파르|가파른|완만|경사도|등반 난이도|오르기 쉽");
    private static final Pattern PRICE = Pattern.compile(
            "저렴|가성비|합리적(?:인)?\\s*가격|가격이?\\s*(?:싸|비싸|착한)"
            + "|(?<![0-9,]),*[0-9][0-9,]*+\\s*+(?:만|천)?원(?!단)");
    private static final Pattern TRAVEL_TIME = Pattern.compile(
            "(?:도보|차로|자동차로|차량으로|걸어서|걸어|이동|소요)[^.!?]{0,12}\\d+\\s*(?:시간|분)"
            + "|\\d+\\s*(?:시간|분)(?:가량|정도|쯤|여|이면|만에|\\s)*(?:걸리|걸려|소요|거리|이동|걷|걸으|오르|올라|도착|도달|내외)");

    private SeedContentPolicy() {}

    static Facts facts(SeedPlace place) {
        String description = place.description();
        var district = DISTRICT.matcher(place.address());
        String address = district.find() ? district.group() : place.address();
        if (description == null || description.isBlank()) {
            return new Facts(place.name(), place.category(), place.address(), null);
        }
        boolean conflict = locationConflict(place);
        boolean restricted = RESTRICTED_TRAIL.matcher(description).find();
        if (conflict || restricted) {
            log.warn("AI 입력 일부 제외 placeId={} locationConflict={} restrictedTrail={}",
                    place.id(), conflict, restricted);
            description = SENTENCE_BREAK.splitAsStream(description)
                    .filter(sentence -> !conflict || !mentionsLocation(sentence, place))
                    .filter(sentence -> !restricted || !TRAIL.matcher(sentence).find())
                    .collect(Collectors.joining(" "));
        }
        if (conflict && description.isBlank()) {
            throw new AiGenerationFailure("위치 충돌로 설명 근거 부족", false, false);
        }
        return new Facts(place.name(), place.category(), conflict ? null : address, description);
    }

    // 두 시의 경계에 걸친 장소와 두 시를 잇는 도로는 오탐하지 않는다.
    private static boolean locationConflict(SeedPlace place) {
        if (!place.address().contains("서귀포") || place.description() == null) {
            return false;
        }
        var area = ADMIN_AREA.matcher(place.description());
        var town = TOWN.matcher(place.address());
        if (area.find() && town.find() && !area.group(1).equals(town.group())) {
            return true;
        }
        return place.description().contains("제주시") && !place.description().contains("서귀포");
    }

    private static boolean mentionsLocation(String text, SeedPlace place) {
        return LOCATION.matcher(text).find() || TOWN.matcher(text).find()
                || Arrays.stream(place.address().strip().split("\\s+"))
                        .filter(part -> part.length() >= 2).anyMatch(text::contains);
    }

    static Facts summaryFacts(SeedPlace place) {
        Facts facts = facts(place);
        if (facts.description() == null) {
            return facts;
        }
        String evidence = SENTENCE_BREAK.splitAsStream(facts.description())
                .filter(sentence -> !PRICE.matcher(sentence).find() && !TRAVEL_TIME.matcher(sentence).find())
                .collect(Collectors.joining(" "));
        if (evidence.isBlank() && facts.address() == null) {
            throw new AiGenerationFailure("요약 근거 부족", false, false);
        }
        return new Facts(facts.name(), facts.category(), facts.address(), evidence.isBlank() ? null : evidence);
    }

    // 괄호 안의 부연 설명을 제외한 이름의 받침을 사용한다. 숫자·외국어의 발음은 추정하지 않는다.
    static String correctTopicParticle(String text, String name) {
        int end = name.length();
        if (!text.startsWith(name) || end == 0 || text.length() <= end || (text.length() > end + 1
                && !Character.isWhitespace(text.charAt(end + 1)))) {
            return text;
        }
        int suffix = name.endsWith(")") ? name.lastIndexOf('(') : -1;
        String spoken = suffix > 0 ? name.substring(0, suffix).stripTrailing() : name;
        if (spoken.isEmpty()) {
            return text;
        }
        char last = spoken.charAt(spoken.length() - 1);
        if (last < '가' || last > '힣' || "은는".indexOf(text.charAt(end)) < 0) {
            return text;
        }
        return name + ((last - '가') % 28 == 0 ? "는" : "은") + text.substring(end + 1);
    }

    static void validateSummary(String text, SeedPlace place) {
        if (TRAVEL_TIME.matcher(text).find() || PRICE.matcher(text).find()) {
            throw new AiGenerationFailure("이동 시간 또는 가격 표현", false, false);
        }
        if (!text.equals(correctTopicParticle(text, place.name()))) {
            throw new AiGenerationFailure("장소명 조사 오류", false, false);
        }
        String source = place.description() == null ? "" : place.description();
        if (text.contains("서귀포시에서 운영") && !source.contains("서귀포시에서 운영")) {
            throw new AiGenerationFailure("운영 주체 추정", false, false);
        }
        if (place.category() == PlaceCategory.RESTAURANT
                && text.matches(".*(?:함께 나[오온와]|기본(?:으로)? 제공|기본 상차림).*")
                && !source.matches("(?s).*(?:함께 나[오온와]|함께 제공|기본(?:으로)? 제공|기본 상차림).*")) {
            throw new AiGenerationFailure("근거 없는 기본 제공 표현", false, false);
        }
        if (text.matches(".*(?:산책로|탐방로)를 따라 (?:올라|내려).*")
                && !source.matches("(?s).*(?:산책로|탐방로)를 따라 (?:올라|내려).*")) {
            throw new AiGenerationFailure("근거 없는 이동 방향", false, false);
        }
    }

    static String normalizeFeed(String raw, List<SeedPlace> places) {
        return raw.strip().lines()
                .map(line -> normalize(line, places))
                .collect(Collectors.joining("\n"))
                .replaceAll("\n{3,}", "\n\n");
    }

    static String normalize(String raw, List<SeedPlace> places) {
        String text = SOURCE_PREFIX.matcher(raw.strip().replaceAll("\\s+", " ")).replaceAll("");
        for (SeedPlace place : places) {
            // DB의 전체 이름과 정확히 일치하는 반복만 축약한다. 서로 다른 별칭은 그대로 둔다.
            String name = Pattern.quote(place.name());
            String copy = "(?:\\s*[(（]\\s*" + name + "\\s*[)）]|\\s+" + name + ")";
            // 반복을 되돌려 검사할 필요가 없으므로 긴 응답에서 정규식 스택이 깊어지지 않게 한다.
            text = text.replaceAll(name + copy + "++", Matcher.quoteReplacement(place.name()));
        }
        return text;
    }

    static void validate(String text, List<SeedPlace> places) {
        if (places.size() > 1 && SLOPE.matcher(text).find()) {
            throw new AiGenerationFailure("추천 코스에 경사 또는 난이도 설명 포함", false, false);
        }
        if (ATTRIBUTION.matcher(text).find()) {
            throw new AiGenerationFailure("원문 인용 표현", false, false);
        }
        int offset = 0;
        for (SeedPlace place : places) {
            String name = place.name();
            int index = text.indexOf(name, offset);
            if (index < 0) {
                throw new AiGenerationFailure("장소명 누락 또는 코스 순서 오류", false, false);
            }
            offset = index + name.length();
            String literal = Pattern.quote(name);
            if (Pattern.compile(literal + "\\s*(?:[(（]\\s*)?" + literal).matcher(text).find()) {
                throw new AiGenerationFailure("장소명 중복", false, false);
            }
            if (locationConflict(place) && mentionsLocation(text, place)) {
                throw new AiGenerationFailure("상충하는 위치 정보 포함", false, false);
            }
            if (place.description() != null && RESTRICTED_TRAIL.matcher(place.description()).find()
                    && TRAIL.matcher(text).find()) {
                throw new AiGenerationFailure("제한된 경로 정보 포함", false, false);
            }
        }
    }
}
