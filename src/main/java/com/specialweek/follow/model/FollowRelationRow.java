package com.specialweek.follow.model;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class FollowRelationRow {
    private Long relatedUserId;
    private LocalDateTime createTime;
}
