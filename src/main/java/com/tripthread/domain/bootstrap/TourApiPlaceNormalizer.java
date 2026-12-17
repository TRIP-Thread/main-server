package com.tripthread.domain.bootstrap;

import com.tripthread.domain.place.dto.PlaceSeed;
import com.tripthread.domain.place.enums.PlaceCategory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeVisitor;
import tools.jackson.databind.JsonNode;

final class TourApiPlaceNormalizer {

    record Result(PlaceSeed place, String excluded) {
        static Result reject(String reason) {
            return new Result(null, reason);
        }
    }

    Result normalize(JsonNode item, String type, Set<String> httpsHosts) {
        if (!"50".equals(field(item, "lDongRegnCd")) || !"130".equals(field(item, "lDongSignguCd"))) {
            return Result.reject("region");
        }
        String id = field(item, "contentid");
        String name = field(item, "title");
        String address = field(item, "addr1");
        if (!id.matches("[0-9]{1,100}")) {
            return Result.reject("contentId");
        }
        if (invalid(name, 200)) {
            return Result.reject("title");
        }
        if (invalid(address, 500)) {
            return Result.reject("addr1");
        }
        PlaceCategory category = category(type, field(item, "lclsSystm2"));
        if (!type.equals(field(item, "contenttypeid")) || category == null) {
            return Result.reject("category");
        }
        BigDecimal lat = coordinate(field(item, "mapy"), "33.05", "33.65");
        BigDecimal lon = coordinate(field(item, "mapx"), "126.10", "127.00");
        if (lat == null || lon == null) {
            return Result.reject("coordinates");
        }
        String image = field(item, "firstimage");
        try {
            URI uri = URI.create(image);
            if (uri.getHost() == null || uri.getUserInfo() != null
                    || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
                return Result.reject("firstimage");
            }
            if ("http".equals(uri.getScheme()) && httpsHosts.contains(uri.getHost())
                    && TourApiImageProbe.supportsHttpsPort(uri)) {
                image = "https" + image.substring(4);
            }
        } catch (IllegalArgumentException e) {
            return Result.reject("firstimage");
        }
        if (invalid(image, 1000)) {
            return Result.reject("firstimage");
        }
        return new Result(new PlaceSeed(id, name, "제주특별자치도 서귀포시", category, address, lat, lon, image), null);
    }

    private String field(JsonNode item, String key) {
        JsonNode node = item.path(key);
        return node.isString() || node.isNumber() ? node.asString().replace('\u00a0', ' ').strip() : "";
    }

    private boolean invalid(String value, int limit) {
        return value.isBlank() || value.codePointCount(0, value.length()) > limit;
    }

    private PlaceCategory category(String type, String middle) {
        if ("12".equals(type)) {
            return PlaceCategory.ATTRACTION;
        }
        if (!"39".equals(type) || !middle.matches("FD[0-9]{2}")) {
            return null;
        }
        return "FD05".equals(middle) ? PlaceCategory.CAFE : PlaceCategory.RESTAURANT;
    }

    private BigDecimal coordinate(String value, String min, String max) {
        try {
            BigDecimal number = new BigDecimal(value);
            if (number.compareTo(new BigDecimal(min)) >= 0 && number.compareTo(new BigDecimal(max)) <= 0) {
                return number.setScale(7, RoundingMode.HALF_UP);
            }
        } catch (NumberFormatException ignored) {
            // Missing, non-numeric and non-finite values are excluded.
        }
        return null;
    }

    String description(String html) {
        Element body = Jsoup.parseBodyFragment(html).body();
        body.select("script,style").remove();
        StringBuilder text = new StringBuilder();
        body.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof TextNode value) {
                    text.append(value.getWholeText());
                } else if (node instanceof Element tag && (tag.isBlock() || tag.is("br"))) {
                    text.append('\n');
                }
            }

            @Override
            public void tail(Node node, int depth) {
                if (node instanceof Element tag && tag.isBlock()) {
                    text.append('\n');
                }
            }
        });
        String result = text.toString().replaceAll("\\R", "\n").replaceAll("\\h+", " ")
                .replaceAll(" *\\n *", "\n").replaceAll("\\n{3,}", "\n\n").strip();
        if (result.getBytes(StandardCharsets.UTF_8).length > 65535) {
            throw new IllegalArgumentException("소개문 TEXT 길이 초과");
        }
        return result;
    }
}
