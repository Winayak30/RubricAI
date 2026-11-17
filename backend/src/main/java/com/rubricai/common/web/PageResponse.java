package com.rubricai.common.web;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/** Paginated list envelope: {@code {content, page, size, totalElements, totalPages}}. */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    /** Converts a Spring Data page of entities into a page of DTOs, so entities never leave the service layer. */
    public static <E, T> PageResponse<T> from(Page<E> page, Function<E, T> mapper) {
        return new PageResponse<>(
                page.getContent().stream().map(mapper).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
