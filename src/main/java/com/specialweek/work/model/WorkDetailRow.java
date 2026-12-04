package com.specialweek.work.model;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class WorkDetailRow {
    private Long id;
    private Long userId;
    private String title;
    private String description;
    private String videoObjectKey;
    private String workType;
    private String images;
    private String coverUrl;
    private String contentObjectKey;
    private Integer comments;
    private Integer status;
    private Long version;
    private LocalDateTime publishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private String name;
    private String icon;
}
