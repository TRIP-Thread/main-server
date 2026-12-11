package com.tripthread.global.storage;

import org.springframework.web.multipart.MultipartFile;

public interface FileStorageService {

    /**
     * 허용 이미지(jpg, jpeg, png, webp / 최대 5MB)를 검증 후 로컬 저장소에 저장하고
     * 정적 접근 URL(/uploads/{category}/{yyyy}/{MM}/{uuid}.{ext})을 반환합니다.
     */
    String storeImage(MultipartFile file, String category);

    /**
     * DB 저장 실패 시 방금 업로드한 파일을 보상 삭제합니다.
     */
    void deleteQuietly(String storedUrl);
}
