package com.rubricai.common.web;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Builds the page request a list endpoint actually runs.
 *
 * <p>Only the page number and size come from the client. The sort is fixed by the endpoint: a
 * client-supplied {@code sort=} parameter would let callers order by (or crash on) any entity property,
 * for example the embedding column.
 */
public final class PageRequests {

    /** Same cap as {@code spring.data.web.pageable.max-page-size}; repeated so a service cannot be called around it. */
    public static final int MAX_PAGE_SIZE = 100;

    private PageRequests() {
    }

    public static Pageable of(Pageable requested, Sort sort) {
        int size = Math.max(1, Math.min(requested.getPageSize(), MAX_PAGE_SIZE));
        return PageRequest.of(requested.getPageNumber(), size, sort);
    }
}
