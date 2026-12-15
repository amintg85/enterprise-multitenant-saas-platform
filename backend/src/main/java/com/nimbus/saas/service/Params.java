package com.nimbus.saas.service;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Parsing of user-supplied enum, paging and sort parameters into safe values (allow-listed, bounded). */
public final class Params {
    public static final int MAX_PAGE_SIZE = 100;

    private Params() {}

    public static <E extends Enum<E>> E parse(Class<E> type, String value, String field) {
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest(field + " is required.");
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(field + " must be one of " + Arrays.toString(type.getEnumConstants()) + ".");
        }
    }

    public static <E extends Enum<E>> E parseOptional(Class<E> type, String value, String field) {
        return value == null || value.isBlank() ? null : parse(type, value, field);
    }

    /**
     * Builds a page request. {@code sort} is "field" or "field,asc|desc"; fields outside {@code allowed}
     * are rejected rather than passed to the query.
     */
    public static Pageable page(int page, int size, String sort, Set<String> allowed, Sort fallback) {
        if (page < 0) throw ApiException.badRequest("page must be 0 or greater.");
        int bounded = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        Sort order = fallback;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String field = parts[0].trim();
            if (!allowed.contains(field)) {
                throw ApiException.badRequest("Cannot sort by '" + field + "'. Allowed: " + String.join(", ", allowed) + ".");
            }
            Sort.Direction direction = parts.length > 1 && parts[1].trim().equalsIgnoreCase("asc") ? Sort.Direction.ASC : Sort.Direction.DESC;
            order = Sort.by(direction, field).and(Sort.by(Sort.Direction.ASC, "id"));
        }
        return PageRequest.of(page, bounded, order);
    }

    /** Escapes LIKE wildcards so a search for "50%" matches literally. */
    public static String likePattern(String q) {
        String escaped = q.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
