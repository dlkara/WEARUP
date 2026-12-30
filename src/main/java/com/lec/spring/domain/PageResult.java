package com.lec.spring.domain;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

/**
 * - 목록 한 페이지. 다음 페이지가 있는지는 한 건을 더 조회해서 확인
 */
public record PageResult<T>(List<T> rows, int page, boolean hasNext) {
    private static final int MAX_PAGE = 100_000;

    // - query: (limit, offset) -> 조회 결과
    public static <T> PageResult<T> of(int page, int size, BiFunction<Integer, Integer, List<T>> query) {
        int current = Math.min(Math.max(page, 1), MAX_PAGE);
        List<T> rows = query.apply(size + 1, (current - 1) * size);
        boolean hasNext = rows.size() > size;
        return new PageResult<>(hasNext ? rows.subList(0, size) : rows, current, hasNext);
    }

    public PageResult<T> map(UnaryOperator<T> change) {
        return new PageResult<>(rows.stream().map(change).toList(), page, hasNext);
    }
}
