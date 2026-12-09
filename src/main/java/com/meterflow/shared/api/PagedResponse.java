package com.meterflow.shared.api;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Standard paginated REST response envelope aligned with Phase 0 API conventions.
 */
public record PagedResponse<T>(
        List<T> content,
        PageMetadata page
) {

    public static <T> PagedResponse<T> from(Page<T> springPage) {
        return new PagedResponse<>(
                springPage.getContent(),
                new PageMetadata(
                        springPage.getNumber(),
                        springPage.getSize(),
                        springPage.getTotalElements(),
                        springPage.getTotalPages(),
                        springPage.hasNext(),
                        springPage.hasPrevious()
                )
        );
    }

    public record PageMetadata(
            int number,
            int size,
            long totalElements,
            int totalPages,
            boolean hasNext,
            boolean hasPrevious
    ) {
    }
}
