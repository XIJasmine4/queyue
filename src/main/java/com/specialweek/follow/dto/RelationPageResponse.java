package com.specialweek.follow.dto;

import java.util.List;

public record RelationPageResponse(
        List<RelationUserResponse> items,
        int offset,
        int limit,
        boolean hasMore) {
}
