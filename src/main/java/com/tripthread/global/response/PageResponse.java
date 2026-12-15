package com.tripthread.global.response;

import java.util.List;

public record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {
    public static <T> PageResponse<T> of(List<T> items, int page, int size, long totalElements) {
        List<T> safeItems = items == null ? List.of() : items;
        int totalPages = size <= 0 ? 0 : (int) Math.ceil((double) totalElements / size);
        boolean hasNext = (long) page + 1 < totalPages;
        return new PageResponse<>(safeItems, page, size, totalElements, totalPages, hasNext);
    }
}
