package com.specialweek.comment;

import com.specialweek.comment.CommentModels.*;
import com.specialweek.counter.service.BitmapStateReader;
import com.specialweek.counter.service.CounterService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CommentQueries {
    private static final int ROOT_PAGE_SIZE = 20;
    private static final int REPLY_PAGE_SIZE = 10;
    private static final int PREVIEW_SIZE = 3;
    private final CommentService service;
    private final CommentCache cache;
    private final BitmapStateReader bits;
    private final CounterService counters;
    private final Executor executor;

    public CommentQueries(CommentService service, CommentCache cache, BitmapStateReader bits,
                          CounterService counters, @Qualifier("applicationTaskExecutor") Executor executor) {
        this.service = service;
        this.cache = cache;
        this.bits = bits;
        this.counters = counters;
        this.executor = executor;
    }

    /**
     * 查询一级评论或指定楼层的回复
     * @param type
     * @param objId
     * @param root
     * @param sort
     * @param cursor
     * @param score
     * @param viewer
     * @return
     */
    public Page page(Target type, long objId, long root, Sort sort, Long cursor, Long score, Long viewer) {
        long owner = service.owner(type, objId, false);
        if (root < 0 || (cursor != null && (cursor <= 0 || score == null || score < 0))) {
            throw new IllegalArgumentException("翻页位置有误");
        }
        Subject s = cache.subject(type, objId);
        if (s == null) return new Page(List.of(), 0, owner, 0, null, null, Map.of());
        int pageSize = root == 0 ? ROOT_PAGE_SIZE : REPLY_PAGE_SIZE;
        List<Rank> ranks = cache.page(s, root, sort, cursor, score, pageSize + 1);
        boolean more = ranks.size() > pageSize;
        List<Long> ids = new ArrayList<>();
        if (root == 0 && cursor == null && s.pinned() != 0) ids.add(s.pinned());
        ranks.stream().limit(pageSize).map(Rank::id).forEach(ids::add);
        List<Row> rows = cache.rows(s, ids);
        Map<Long, CompletableFuture<List<Rank>>> requests = new LinkedHashMap<>();
        if (root == 0) {
            for (Row row : rows) {
                if (row.replies() > 0) requests.put(row.id(), CompletableFuture.supplyAsync(
                        () -> cache.page(s, row.id(), Sort.HOT, null, null, PREVIEW_SIZE + 1), executor));
            }
        }
        List<Item> main = items(rows, viewer);
        Map<Long, List<Rank>> groups = new LinkedHashMap<>();
        requests.forEach((id, request) -> groups.put(id, request.join()));
        List<Long> replyIds = groups.values().stream().flatMap(group -> group.stream().limit(PREVIEW_SIZE))
                .map(Rank::id).toList();
        Map<Long, Item> replies = items(cache.rows(s, replyIds), viewer).stream()
                .collect(Collectors.toMap(item -> item.row().id(), Function.identity()));
        Map<Long, Preview> previews = new LinkedHashMap<>();
        groups.forEach((id, group) -> {
            List<Item> preview = group.stream().limit(PREVIEW_SIZE).map(rank -> replies.get(rank.id()))
                    .filter(Objects::nonNull).filter(item -> !item.row().deleted()).toList();
            Rank after = group.size() > PREVIEW_SIZE ? group.get(PREVIEW_SIZE - 1) : null;
            previews.put(id, new Preview(preview, after == null ? null : after.id(), after == null ? null : after.score()));
        });
        Rank last = more ? ranks.get(pageSize - 1) : null;
        return new Page(main, s.count(), owner, s.pinned(), more ? last.id() : null,
                more ? last.score() : null, previews);
    }

    /**
     * 补上当前用户的点赞状态和实时赞数
     * @param rows
     * @param viewer
     * @return
     */
    private List<Item> items(List<Row> rows, Long viewer) {
        if (rows.isEmpty()) return List.of();
        List<Long> visible = rows.stream().filter(row -> !row.deleted()).map(Row::id).toList();
        Set<Long> liked = viewer == null || visible.isEmpty() ? Set.of() : bits.likedComments(visible, viewer);
        var counts = counters.getCountsBatch("comment", visible.stream().map(String::valueOf).toList(), List.of("like"));
        return rows.stream().map(row -> new Item(row, row.content(), liked.contains(row.id()),
                !row.deleted() && (row.auth() & CommentModels.AUTHOR_LIKED) != 0,
                counts.getOrDefault(Long.toString(row.id()), Map.of()).getOrDefault("like", 0L))).toList();
    }
}
