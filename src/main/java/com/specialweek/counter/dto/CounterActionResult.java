package com.specialweek.counter.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CounterActionResult(
        long workId,
        boolean active,
        boolean changed,
        long count) {
    /**
     * 兼容旧客户端的作品编号
     * @return
     */
    @JsonProperty("blogId")
    public long legacyWorkId() {
        return workId;
    }
}
