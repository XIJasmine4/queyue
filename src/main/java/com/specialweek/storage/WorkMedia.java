package com.specialweek.storage;

import java.util.UUID;

public enum WorkMedia {
    // 首帧沿用封面的确认流程，用文件名前缀区分自动封面和用户上传的封面。
    IMAGE("images/"), COVER("cover."), VIDEO_FRAME("cover.frame-"), CONTENT("content.");

    private final String segment;

    WorkMedia(String segment) {
        this.segment = segment;
    }

    private String temporaryPrefix(long userId) {
        return "unconfirmed/works/users/" + userId + "/" + segment;
    }

    public String temporaryKey(long userId, String ext) {
        return temporaryPrefix(userId) + UUID.randomUUID() + ext;
    }

    public String formalKey(long userId, long workId, String key) {
        String source = temporaryPrefix(userId);
        String target = "works/" + workId + "/" + segment;
        String prefix = key.startsWith(source) ? source : target;
        if (!key.startsWith(prefix) || !key.substring(prefix.length()).matches("[a-zA-Z0-9_-]+\\.[a-zA-Z0-9]{1,10}")) {
            throw new IllegalArgumentException("文件不属于当前用户或作品");
        }
        return target + key.substring(prefix.length());
    }
}
