package com.tripthread.domain.bootstrap;

import com.tripthread.domain.bootstrap.client.TourApiResponse;
import com.tripthread.domain.bootstrap.client.TourApiResponse.Page;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties;
import com.tripthread.domain.bootstrap.config.PlaceSeedProperties.Mode;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

final class TourApiSnapshotStore implements AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final PlaceSeedProperties settings;
    private final FileChannel lock;
    private final Path manifestPath;
    private final Path failedPath;
    private final Manifest manifest;

    record Conditions(String regionCode, String cityCode, List<String> types, String arrange, int pageSize) {}
    record Manifest(Conditions conditions, String collectedAt, Map<String, Integer> totals,
                    Set<String> httpsHosts, Set<String> uncheckedHosts, Set<String> completed) {}

    TourApiSnapshotStore(PlaceSeedProperties settings) throws IOException {
        this.settings = settings;
        Path directory = settings.directory();
        manifestPath = directory.resolve("manifest.json");
        failedPath = directory.resolve("failed-content-ids.json");
        boolean create = settings.mode() == Mode.SAMPLE || settings.mode() == Mode.COLLECT;
        if (create) {
            Files.createDirectories(directory);
        }
        Path lockPath = directory.resolve(".lock");
        lock = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (lock.tryLock() == null) {
                throw new IllegalStateException("이미 실행 중인 회차입니다.");
            }
            var conditions = new Conditions(settings.regionCode(), settings.cityCode(), settings.types(),
                    "A", settings.pageSize());
            if (Files.exists(manifestPath)) {
                manifest = read(manifestPath, Manifest.class);
                if (!conditions.equals(manifest.conditions()) || manifest.totals() == null
                        || manifest.httpsHosts() == null || manifest.uncheckedHosts() == null
                        || manifest.completed() == null) {
                    throw new IllegalStateException("회차 조건 불일치 또는 manifest 손상");
                }
            } else {
                try (var paths = Files.list(directory)) {
                    if (!create || paths.anyMatch(path -> !path.equals(lockPath))) {
                        throw new IllegalStateException("새 회차에는 빈 폴더가 필요합니다.");
                    }
                }
                manifest = new Manifest(conditions, Instant.now().toString(), new LinkedHashMap<>(),
                        new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
                saveManifest();
            }
        } catch (OverlappingFileLockException e) {
            lock.close();
            throw new IllegalStateException("이미 실행 중인 회차입니다.");
        } catch (IOException | RuntimeException e) {
            lock.close();
            throw e;
        }
    }

    private <T> T read(Path path, Class<T> type) throws IOException {
        try {
            T value = JSON.readValue(Files.readString(path), type);
            if (value != null) {
                return value;
            }
        } catch (JacksonException ignored) {
            // Never include the original response in errors.
        }
        throw new IllegalStateException("회차 파일 손상: " + path.getFileName());
    }

    Set<String> httpsHosts() {
        return Set.copyOf(manifest.httpsHosts());
    }

    void checkedHost(String host, boolean success) throws IOException {
        (success ? manifest.httpsHosts() : manifest.uncheckedHosts()).add(host);
        if (success) {
            manifest.uncheckedHosts().remove(host);
        }
        saveManifest();
    }

    boolean completed(String stage) {
        return manifest.completed().contains(stage);
    }

    void complete(String stage) throws IOException {
        manifest.completed().add(stage);
        saveManifest();
    }

    private void saveManifest() throws IOException {
        write(manifestPath, JSON.writeValueAsString(manifest));
    }

    private Path pagePath(String type, int number) {
        if (!settings.types().contains(type) || number < 1) {
            throw new IllegalArgumentException("목록 경로 오류");
        }
        return settings.directory().resolve("list").resolve(type).resolve("page-%03d.json".formatted(number));
    }

    Optional<Page> page(String type, int number) throws IOException {
        Path path = pagePath(type, number);
        if (Files.notExists(path)) {
            return Optional.empty();
        }
        try {
            Page page = TourApiResponse.page(Files.readString(path), number, settings.pageSize());
            checkTotal(type, page);
            return Optional.of(page);
        } catch (TourApiResponse.Invalid | TourApiResponse.Stop e) {
            return Optional.empty();
        }
    }

    Page savePage(String type, int number, String raw) throws IOException {
        Page page = TourApiResponse.page(raw, number, settings.pageSize());
        checkTotal(type, page);
        if (manifest.totals().putIfAbsent(type, page.total()) == null) {
            saveManifest();
        }
        write(pagePath(type, number), raw);
        return page;
    }

    private void checkTotal(String type, Page page) {
        Integer previous = manifest.totals().get(type);
        if (previous != null && previous != page.total()) {
            throw new IllegalStateException("목록 총건수 변경, 새 회차 필요: " + type);
        }
    }

    private Path detailPath(String id) {
        if (id == null || !id.matches("[0-9]{1,100}")) {
            throw new IllegalArgumentException("잘못된 상세 ID");
        }
        return settings.directory().resolve("detail").resolve(id + ".json");
    }

    Optional<String> overview(String id) throws IOException {
        Path path = detailPath(id);
        if (Files.notExists(path)) {
            return Optional.empty();
        }
        try {
            return Optional.of(TourApiResponse.overview(Files.readString(path), id));
        } catch (TourApiResponse.Invalid | TourApiResponse.Stop e) {
            return Optional.empty();
        }
    }

    String saveDetail(String id, String raw) throws IOException {
        String overview = TourApiResponse.overview(raw, id);
        write(detailPath(id), raw);
        return overview;
    }

    Set<String> failures() throws IOException {
        Set<String> ids = new LinkedHashSet<>();
        if (Files.exists(failedPath)) {
            for (String id : read(failedPath, String[].class)) {
                detailPath(id);
                ids.add(id);
            }
        }
        return ids;
    }

    void saveFailures(Set<String> ids) throws IOException {
        write(failedPath, JSON.writeValueAsString(ids));
    }

    private void write(Path path, String raw) throws IOException {
        if (settings.mode() == Mode.REPLAY) {
            throw new IllegalStateException("replay는 읽기 전용입니다.");
        }
        Files.createDirectories(path.getParent());
        Path tmp = Files.createTempFile(path.getParent(), ".snapshot-", ".tmp");
        try {
            Files.writeString(tmp, raw);
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Override
    public void close() throws IOException {
        lock.close();
    }
}
