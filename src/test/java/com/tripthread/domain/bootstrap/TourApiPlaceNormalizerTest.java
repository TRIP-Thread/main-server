package com.tripthread.domain.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.place.enums.PlaceCategory;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class TourApiPlaceNormalizerTest {

    private final TourApiPlaceNormalizer normalizer = new TourApiPlaceNormalizer();

    static ObjectNode item() {
        return new JsonMapper().createObjectNode().put("contentid", "123").put("contenttypeid", "39")
                .put("title", " 찻집 ").put("addr1", "서귀포시").put("lDongRegnCd", "50").put("lDongSignguCd", "130")
                .put("lclsSystm2", "FD05").put("mapy", "33.05").put("mapx", "127.00")
                .put("firstimage", "http://example.com/a?q=%23");
    }

    @Test
    void categoriesBoundsAndVerifiedHostOnly() {
        var cafe = normalizer.normalize(item(), "39", Set.of()).place();
        assertThat(cafe.name()).isEqualTo("찻집");
        assertThat(cafe.category()).isEqualTo(PlaceCategory.CAFE);
        assertThat(cafe.thumbnailUrl()).isEqualTo("http://example.com/a?q=%23");
        var other = item().put("lclsSystm2", "FD01").put("mapy", "33.65").put("mapx", "126.10");
        var restaurant = normalizer.normalize(other, "39", Set.of("example.com")).place();
        assertThat(restaurant.category()).isEqualTo(PlaceCategory.RESTAURANT);
        assertThat(restaurant.thumbnailUrl()).isEqualTo("https://example.com/a?q=%23");
        assertThat(normalizer.normalize(item().put("contenttypeid", "12"), "12", Set.of()).place().category())
                .isEqualTo(PlaceCategory.ATTRACTION);
    }

    @Test
    void rejectsRequiredFieldsInvalidCoordinatesAndExcessLength() {
        for (String key : List.of("lDongRegnCd", "lDongSignguCd", "title", "addr1", "mapx", "mapy",
                "contenttypeid", "lclsSystm2", "contentid", "firstimage")) {
            assertThat(normalizer.normalize(item().put(key, " "), "39", Set.of()).place()).as(key).isNull();
        }
        for (String lat : List.of("0", "NaN", "Infinity", "126.1", "33.04999999", "33.6501")) {
            assertThat(normalizer.normalize(item().put("mapy", lat), "39", Set.of()).excluded()).isEqualTo("coordinates");
        }
        for (ObjectNode invalid : List.of(item().put("mapx", "0").put("mapy", "0"),
                item().put("mapx", "33.3").put("mapy", "126.5"), item().put("firstimage", "file:///bad"),
                item().put("addr1", "가".repeat(501)), item().put("title", "a".repeat(201)),
                item().put("firstimage", "https://example.com/" + "a".repeat(1000)),
                item().put("contentid", "1".repeat(101)), item().put("lclsSystm2", "bad"))) {
            assertThat(normalizer.normalize(invalid, "39", Set.of()).place()).isNull();
        }
    }

    @Test
    void convertsOnlyVerifiedHttpsPorts() {
        for (String port : List.of(":80", ":8080", ":443", "")) {
            String url = "http://example.com" + port + "/a?q=%23";
            var result = normalizer.normalize(item().put("firstimage", url), "39", Set.of("example.com"));
            String expected = port.isEmpty() || port.equals(":443") ? url.replace("http:", "https:") : url;
            assertThat(result.place().thumbnailUrl()).isEqualTo(expected);
        }
    }

    @Test
    void parsesHtmlAndDecodesOnlyOnce() {
        assertThat(normalizer.description("<p>바다&nbsp; 전망<br>커피 &amp; 차</p><p>&#65;<br/> &amp;lt;</p>"))
                .isEqualTo("바다 전망\n커피 & 차\n\nA\n&lt;");
        assertThat(normalizer.description("<style>bad</style><script>bad</script><br> &nbsp;")).isEmpty();
        assertThat(normalizer.description("a\r\n\n\n<b>b</b>")).isEqualTo("a\n\nb");
        assertThatThrownBy(() -> normalizer.description("가".repeat(22000))).isInstanceOf(IllegalArgumentException.class);
    }
}
