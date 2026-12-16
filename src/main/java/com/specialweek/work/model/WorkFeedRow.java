package com.specialweek.work.model;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WorkFeedRow {
    private Long id;
    private Long userId;
    private String title;
    private String description;
    private String workType;
    private String images;
    private String coverUrl;
    private String videoObjectKey;
    private Integer comments;
    private LocalDateTime publishTime;
    private String name;
    private String icon;
}
