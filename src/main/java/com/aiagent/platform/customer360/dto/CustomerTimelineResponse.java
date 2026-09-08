package com.aiagent.platform.customer360.dto;

import java.util.List;

/**
 * A paginated slice of one customer's unified activity timeline -- {@code totalElements} is the
 * full merged-and-sorted count across every source type, not just this page's size, so the
 * frontend can render "page X of Y" without a second round trip.
 */
public record CustomerTimelineResponse(List<CustomerTimelineEntry> entries, int page, int size, int totalElements, boolean hasMore) {
}
