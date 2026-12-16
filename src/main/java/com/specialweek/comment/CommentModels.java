package com.specialweek.comment;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CommentModels {
    private CommentModels() {}

    public static final int PINNED = 1;
    public static final int AUTHOR_LIKED = 2;
    public static final int AUTHOR_REPLIED = 4;
    public enum Target { IMAGE_TEXT, VIDEO, PRODUCT }
    public enum Sort { HOT, NEW }
    public record Draft(UUID requestId, Long parentId, String content) {}
    public record Subject(long id, Target type, long objId, long owner, int count, int roots, long pinned, long revision) {}
    public record Rank(long id, long score) {}
    public record Row(long id, long userId, String name, Long replyUserId, String replyTo, long rootId, long parentId,
                      long likeCount, int replies, boolean deleted, int auth, LocalDateTime created, long timeScore,
                      String content) {
        /** 判断这一楼是否有作者回复。 */
        @JsonProperty(value = "authorReplied", access = JsonProperty.Access.READ_ONLY)
        public boolean authorReplied() { return (auth & AUTHOR_REPLIED) != 0; }
    }
    public record Item(Row row, String content, boolean liked, boolean authorLiked, long likes) {}
    public record LikeResult(boolean liked, boolean authorLiked, long likes) {}
    public record Preview(List<Item> items, Long nextId, Long nextLikes) {}
    public record Page(List<Item> items, int count, long owner, long pinned, Long nextId, Long nextLikes,
                       Map<Long, Preview> previews) {}
    public record Event(long id, long subjectId, Target type, long objId, long rootId, long commentId, String kind) {}

    @Getter
    @RequiredArgsConstructor
    public static class PendingEvent {
        @Setter
        private long id;
        private final long subjectId;
        private final long rootId;
        private final long commentId;
        private final String kind;
    }
}
