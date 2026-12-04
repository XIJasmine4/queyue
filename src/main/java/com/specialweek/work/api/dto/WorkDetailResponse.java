package com.specialweek.work.api.dto;

import java.time.LocalDateTime;

public record WorkDetailResponse(
        Long id,
        Long userId,
        String title,
        String description,
        String videoUrl,
        String workType,
        String images,
        String coverUrl,
        String contentObjectKey,
        String contentUrl,
        Integer comments,
        Integer status,
        Long version,
        LocalDateTime publishTime,
        LocalDateTime createTime,
        LocalDateTime updateTime,
        String name,
        String icon,
        long liked,
        long favorites,
        boolean isLike,
        boolean faved,
        boolean followed
) {}
