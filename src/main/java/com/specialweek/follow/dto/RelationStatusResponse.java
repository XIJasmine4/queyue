package com.specialweek.follow.dto;

public record RelationStatusResponse(
        long userId,
        long otherUserId,
        boolean following,
        boolean followedBy,
        boolean mutual) {
}
