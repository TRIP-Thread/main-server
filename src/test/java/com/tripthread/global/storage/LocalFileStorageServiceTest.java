package com.tripthread.global.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tripthread.global.config.StorageProperties;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class LocalFileStorageServiceTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService storageService;

    @BeforeEach
    void setUp() {
        storageService = new LocalFileStorageService(new StorageProperties(tempDir.toString()));
    }

    @Test
    @DisplayName("허용된 이미지 파일 저장 시 UUID 경로로 저장되고 보상 삭제가 동작한다")
    void storeAndDeleteValidImage() {
        MockMultipartFile file = new MockMultipartFile(
                "image",
                "jeju.webp",
                "image/webp",
                "fake-image-bytes".getBytes()
        );

        String url = storageService.storeImage(file, "posts");

        assertThat(url).startsWith("/uploads/posts/").endsWith(".webp");
        Path stored = tempDir.resolve(url.substring("/uploads/".length()));
        assertThat(Files.exists(stored)).isTrue();

        storageService.deleteQuietly(url);
        assertThat(Files.exists(stored)).isFalse();
    }

    @Test
    @DisplayName("빈 파일 업로드 시 FILE_EMPTY 예외가 발생한다")
    void rejectEmptyFile() {
        MockMultipartFile empty = new MockMultipartFile("image", "a.jpg", "image/jpeg", new byte[0]);

        assertThatThrownBy(() -> storageService.storeImage(empty, "profiles"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FILE_EMPTY);
    }

    @Test
    @DisplayName("허용되지 않은 확장자나 MIME 타입은 FILE_INVALID_TYPE 예외가 발생한다")
    void rejectDisallowedFileType() {
        MockMultipartFile executable = new MockMultipartFile(
                "image",
                "shell.sh",
                "text/plain",
                "#!/bin/sh".getBytes()
        );

        assertThatThrownBy(() -> storageService.storeImage(executable, "posts"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FILE_INVALID_TYPE);
    }

    @Test
    @DisplayName("5MB 초과 파일은 FILE_SIZE_EXCEEDED 예외가 발생한다")
    void rejectOversizedFile() {
        byte[] oversized = new byte[5 * 1024 * 1024 + 1];
        MockMultipartFile file = new MockMultipartFile("image", "big.png", "image/png", oversized);

        assertThatThrownBy(() -> storageService.storeImage(file, "posts"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FILE_SIZE_EXCEEDED);
    }
}
