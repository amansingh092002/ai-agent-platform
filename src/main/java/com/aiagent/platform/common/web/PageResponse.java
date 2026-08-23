package com.aiagent.platform.common.web;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/**
 * A stable, hand-shaped pagination envelope for API responses -- deliberately not {@code
 * org.springframework.data.domain.Page} itself. Spring Data's own Jackson support for {@code
 * Page} targets classic {@code com.fasterxml.jackson}; this project runs on Boot 4.1.1's default
 * Jackson 3 ({@code tools.jackson}), and a prior phase already hit a real mismatch from assuming
 * classic-Jackson infrastructure was wired up (see {@code AuthTokenResponse}-era history). A
 * plain record sidesteps that class of risk entirely and gives the frontend a fixed, predictable
 * shape regardless of how Spring Data's paging module evolves.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages, boolean last) {

    public static <T> PageResponse<T> of(Page<T> page) {
        return new PageResponse<>(
                page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages(), page.isLast());
    }

    public static <S, T> PageResponse<T> of(Page<S> page, Function<S, T> mapper) {
        return of(page.map(mapper));
    }
}
