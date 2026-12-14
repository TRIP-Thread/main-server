package com.tripthread.global.response;

import java.util.List;

public record CursorResponse<T>(
        List<T> items,
        Long nextCursor,
        boolean hasNext
) {
    public static <T> CursorResponse<T> of(List<T> items, Long nextCursor, boolean hasNext) {
        List<T> safeItems = items == null ? List.of() : items;
        return new CursorResponse<>(safeItems, nextCursor, hasNext);
    }
}
