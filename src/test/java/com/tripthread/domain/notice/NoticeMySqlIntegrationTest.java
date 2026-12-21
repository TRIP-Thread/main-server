package com.tripthread.domain.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.domain.notice.dto.request.NoticeWriteRequest;
import com.tripthread.domain.notice.dto.response.NoticeListItem;
import com.tripthread.domain.notice.service.NoticeService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

@Tag("integration")
@EnabledIfEnvironmentVariable(named = "NOTICE_IT_DB_URL", matches = "jdbc:mysql://[^/]+/notice_it_[a-z0-9_]+(\\?.*)?")
@SpringBootTest(properties = {
        "app.jwt.secret=notice-integration-test-key-with-at-least-32-bytes",
        "spring.ai.openai.api-key=notice-integration-test"
})
@Transactional
class NoticeMySqlIntegrationTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private NoticeService service;

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("NOTICE_IT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("NOTICE_IT_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("NOTICE_IT_DB_PASSWORD"));
    }

    @BeforeEach
    void insertAdmins() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).matches("notice_it_[a-z0-9_]+");
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, nickname, role, deleted_at) VALUES
                (1, 'first@example.test', 'fixture', '첫관리자', 'ADMIN', NULL),
                (2, 'other@example.test', 'fixture', '다른관리자', 'ADMIN', NULL),
                (3, 'gone@example.test', 'fixture', '이전닉네임', 'ADMIN', NOW())
                """);
    }

    @Test
    void ordersByCreationThenIdAndMasksWithdrawnAuthorsAcrossPages() {
        jdbc.update("""
                INSERT INTO notices (id, author_id, title, content, created_at, updated_at) VALUES
                (11, 1, '첫 글', '본문', '2026-12-11 09:00:00', '2026-12-11 09:00:00'),
                (12, 3, '공지', '보존', '2026-12-11 09:00:00', '2026-12-11 10:00:00'),
                (13, 2, '이전 글', '수정', '2026-12-10 12:00:00', '2026-12-12 12:00:00')
                """);

        var page = service.findNotices(0, 2);
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.hasNext()).isTrue();
        assertThat(page.items()).extracting(NoticeListItem::noticeId).containsExactly(12L, 11L);
        assertThat(page.items()).extracting(NoticeListItem::authorNickname).containsExactly("탈퇴한 사용자", "첫관리자");
        assertThat(service.findNotices(1, 2).items()).extracting(NoticeListItem::noticeId).containsExactly(13L);
        var detail = service.getNotice(12);
        assertThat(detail.authorId()).isEqualTo(3);
        assertThat(detail.authorNickname()).isEqualTo("탈퇴한 사용자");
        assertThat(detail.createdAt()).isEqualTo("2026-12-11T09:00:00+09:00");
        assertThat(detail.updatedAt()).isEqualTo("2026-12-11T10:00:00+09:00");
    }

    @Test
    void returnsGeneratedIdPreservesOriginalAuthorAndDeletesOnlyTarget() {
        var request = new NoticeWriteRequest("📢".repeat(200), "가".repeat(21_845));
        var created = service.createNotice(1, request);
        assertThat(created.noticeId()).isPositive();
        assertThat(created.title()).isEqualTo(request.title());
        assertThat(created.content()).isEqualTo(request.content());
        assertThat(created.createdAt()).isEqualTo(created.updatedAt());
        var other = service.createNotice(2, new NoticeWriteRequest("유지", "두 번째 공지"));

        var edit = new NoticeWriteRequest("점검 '변경'", "안내\n오후 3시");
        var updated = service.updateNotice(2, created.noticeId(), edit);
        assertThat(updated.title()).isEqualTo(edit.title());
        assertThat(updated.content()).isEqualTo(edit.content());
        assertThat(updated.authorId()).isEqualTo(1);
        assertThat(updated.authorNickname()).isEqualTo("첫관리자");
        assertThat(updated.createdAt()).isEqualTo(created.createdAt());
        assertThat(service.updateNotice(2, created.noticeId(), edit)).isEqualTo(updated);

        service.deleteNotice(2, created.noticeId());
        assertThat(service.findNotices(0, 1).items()).extracting(NoticeListItem::noticeId)
                .containsExactly(other.noticeId());
        assertThatThrownBy(() -> service.getNotice(created.noticeId()))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOTICE_NOT_FOUND));
    }

    @Test
    void rejectsWithdrawnAdminBeforeInsert() {
        assertThatThrownBy(() -> service.createNotice(3, new NoticeWriteRequest("제목", "내용")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COMMON_UNAUTHORIZED));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notices", Long.class)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"+00:00", "+09:00"})
    void storesSeoulTimesForCreationAndActualChangesRegardlessOfSessionZone(String timeZone) {
        String original = jdbc.queryForObject("SELECT @@session.time_zone", String.class);
        var creationTime = OffsetDateTime.parse("2026-12-11T08:30:00+09:00");
        var editTime = creationTime.plusHours(1);
        jdbc.update("SET SESSION time_zone = ?", timeZone);
        try {
            jdbc.update("SET SESSION timestamp = ?", creationTime.toEpochSecond());
            var created = service.createNotice(1, new NoticeWriteRequest("Notice", "본문"));
            assertThat(created.createdAt()).isEqualTo(creationTime);
            assertThat(created.updatedAt()).isEqualTo(creationTime);

            jdbc.update("SET SESSION timestamp = ?", editTime.toEpochSecond());
            var edit = new NoticeWriteRequest("NOTICE", "본문");
            var updated = service.updateNotice(2, created.noticeId(), edit);
            assertThat(updated.title()).isEqualTo("NOTICE");
            assertThat(updated.createdAt()).isEqualTo(creationTime);
            assertThat(updated.updatedAt()).isEqualTo(editTime);

            var contentEditTime = editTime.plusMinutes(1);
            jdbc.update("SET SESSION timestamp = ?", contentEditTime.toEpochSecond());
            assertThat(service.updateNotice(2, created.noticeId(), edit)).isEqualTo(updated);
            var contentEdit = service.updateNotice(2, created.noticeId(), new NoticeWriteRequest("NOTICE", "새 본문"));
            assertThat(contentEdit.content()).isEqualTo("새 본문");
            assertThat(contentEdit.updatedAt()).isEqualTo(contentEditTime);
            var item = service.findNotices(0, 1).items().getFirst();
            assertThat(item.createdAt()).isEqualTo(creationTime);
            assertThat(item.updatedAt()).isEqualTo(contentEditTime);
        } finally {
            jdbc.update("SET SESSION timestamp = 0");
            jdbc.update("SET SESSION time_zone = ?", original);
        }
    }
}
