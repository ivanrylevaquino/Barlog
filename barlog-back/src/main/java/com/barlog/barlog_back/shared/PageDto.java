package com.barlog.barlog_back.shared;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/** One page of a list endpoint: the items plus what a client needs to ask for the next page. */
public record PageDto<T>(List<T> items, int page, int size, long totalItems, int totalPages, boolean hasNext) {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    public static <E, T> PageDto<T> of(Page<E> page, Function<E, T> map) {
        return new PageDto<>(page.getContent().stream().map(map).toList(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages(), page.hasNext());
    }

    /** Rejects nonsense paging values with a 400 instead of silently clamping them. */
    public static void check(int page, int size) {
        if (page < 0) throw new IllegalArgumentException("'page' must be 0 or more.");
        if (size < 1 || size > MAX_SIZE) throw new IllegalArgumentException("'size' must be between 1 and " + MAX_SIZE + ".");
    }
}
