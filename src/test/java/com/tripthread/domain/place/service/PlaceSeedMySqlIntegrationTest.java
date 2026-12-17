package com.tripthread.domain.place.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.place.dto.PlaceSeed;
import com.tripthread.domain.place.enums.PlaceCategory;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "PLACE_IT_DB_URL", matches = "jdbc:mysql://[^/]+/place_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=place-integration-test-secret-with-at-least-32-bytes",
        "app.storage.upload-dir=./target/test-uploads"
})
class PlaceSeedMySqlIntegrationTest {

    @Autowired private PlaceSeedService service;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("PLACE_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("PLACE_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("PLACE_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void initializePlacesOnly() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("place_it_[a-z0-9_]+");
        String ddl = new ClassPathResource("db/schema.sql").getContentAsString(StandardCharsets.UTF_8);
        int start = ddl.indexOf("CREATE TABLE IF NOT EXISTS places (");
        jdbc.execute(ddl.substring(start, ddl.indexOf(';', start)));
    }

    @Test
    void preservesInternalIdAndExistingDescriptionAcrossUpserts() {
        String id = UUID.randomUUID().toString();
        var original = service.applyBasicPlaces(List.of(place(id, "첫 이름")));
        assertThat(original).containsOnlyKeys(id);
        assertThat(service.findDescribedIds(List.of(id))).isEmpty();
        service.applyDescription(id, "소개");
        assertThat(service.applyBasicPlaces(List.of(place(id, "새 이름")))).isEqualTo(original);
        service.applyDescription(id, "덮어쓰기");
        assertThat(service.findDescribedIds(List.of(id))).containsExactly(id);
        assertThat(jdbc.queryForObject("SELECT CONCAT(name, description) FROM places WHERE id = ?",
                String.class, original.get(id))).isEqualTo("새 이름소개");
        assertThat(service.findDescribedIds(List.of())).isEmpty();
        assertThatThrownBy(() -> service.applyDescription("missing-" + id, "소개"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMON_INTERNAL_ERROR));
        assertThatThrownBy(() -> service.applyDescription(id, " "))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMON_INVALID_INPUT));
    }

    @Test
    void mismatchedIdCountRollsBackUpsert() {
        String id = UUID.randomUUID().toString();
        assertThatThrownBy(() -> service.applyBasicPlaces(List.of(place(id, "첫 이름"), place(id, "중복"))))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMON_INTERNAL_ERROR));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM places WHERE external_id = ?", Integer.class, id))
                .isZero();
    }

    @Test
    void rollsBackEarlierBatchWhenSecondInsertFails() {
        String prefix = UUID.randomUUID().toString();
        List<PlaceSeed> places = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            places.add(place(prefix + i, "정상"));
        }
        places.add(place(prefix + 100, null));
        assertThatThrownBy(() -> service.applyBasicPlaces(places)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM places WHERE external_id LIKE ?",
                Integer.class, prefix + "%")).isZero();
    }

    private PlaceSeed place(String id, String name) {
        return new PlaceSeed(id, name, "제주특별자치도 서귀포시", PlaceCategory.CAFE, "서귀포시",
                new BigDecimal("33.3"), new BigDecimal("126.5"), "https://example.com/photo");
    }
}
