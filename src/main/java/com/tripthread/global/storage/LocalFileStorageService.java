package com.tripthread.global.storage;

import com.tripthread.global.config.StorageProperties;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Service
public class LocalFileStorageService implements FileStorageService {

    private static final long MAX_IMAGE_SIZE_BYTES = 5L * 1024L * 1024L;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp");
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> ALLOWED_CATEGORIES = Set.of("posts", "profiles");
    private static final String URL_PREFIX = "/uploads/";
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final Path rootPath;

    public LocalFileStorageService(StorageProperties storageProperties) {
        String dir = (storageProperties.uploadDir() == null || storageProperties.uploadDir().isBlank())
                ? "./uploads"
                : storageProperties.uploadDir();
        this.rootPath = Paths.get(dir).toAbsolutePath().normalize();
    }

    @Override
    public String storeImage(MultipartFile file, String category) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.FILE_EMPTY);
        }
        if (file.getSize() > MAX_IMAGE_SIZE_BYTES) {
            throw new BusinessException(ErrorCode.FILE_SIZE_EXCEEDED);
        }
        if (!ALLOWED_CATEGORIES.contains(category)) {
            throw new BusinessException(ErrorCode.COMMON_BAD_REQUEST);
        }

        String extension = extractAndValidateExtension(file.getOriginalFilename());
        validateContentType(file.getContentType());

        LocalDate today = LocalDate.now(KST);
        String year = String.valueOf(today.getYear());
        String month = String.format("%02d", today.getMonthValue());
        String filename = UUID.randomUUID() + "." + extension;

        Path targetDir = rootPath.resolve(category).resolve(year).resolve(month).normalize();
        Path targetFile = targetDir.resolve(filename).normalize();
        if (!targetFile.startsWith(rootPath)) {
            throw new BusinessException(ErrorCode.FILE_STORAGE_FAILED);
        }

        try {
            Files.createDirectories(targetDir);
            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, targetFile, StandardCopyOption.REPLACE_EXISTING);
            }
            return URL_PREFIX + category + "/" + year + "/" + month + "/" + filename;
        } catch (IOException ex) {
            try {
                Files.deleteIfExists(targetFile);
            } catch (IOException cleanupFailure) {
                ex.addSuppressed(cleanupFailure);
            }
            log.error("Failed to store image file into {}", targetFile, ex);
            throw new BusinessException(ErrorCode.FILE_STORAGE_FAILED);
        }
    }

    @Override
    public void deleteQuietly(String storedUrl) {
        if (!StringUtils.hasText(storedUrl) || !storedUrl.startsWith(URL_PREFIX)) {
            return;
        }
        String relativePath = storedUrl.substring(URL_PREFIX.length());
        Path target = rootPath.resolve(relativePath).normalize();
        if (!target.startsWith(rootPath)) {
            log.warn("Blocked path traversal attempt during file cleanup: {}", storedUrl);
            return;
        }
        try {
            Files.deleteIfExists(target);
        } catch (IOException ex) {
            log.warn("Failed to clean up stored file {}: {}", target, ex.getMessage());
        }
    }

    private String extractAndValidateExtension(String originalFilename) {
        if (!StringUtils.hasText(originalFilename)) {
            throw new BusinessException(ErrorCode.FILE_INVALID_TYPE);
        }
        int dotIndex = originalFilename.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == originalFilename.length() - 1) {
            throw new BusinessException(ErrorCode.FILE_INVALID_TYPE);
        }
        String ext = originalFilename.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BusinessException(ErrorCode.FILE_INVALID_TYPE);
        }
        return ext;
    }

    private void validateContentType(String contentType) {
        if (!StringUtils.hasText(contentType)) {
            throw new BusinessException(ErrorCode.FILE_INVALID_TYPE);
        }
        String normalized = contentType.toLowerCase(Locale.ROOT).split(";")[0].trim();
        if (!ALLOWED_CONTENT_TYPES.contains(normalized)) {
            throw new BusinessException(ErrorCode.FILE_INVALID_TYPE);
        }
    }
}
