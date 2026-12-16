package com.specialweek.comment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.specialweek.comment.CommentModels.*;
import com.specialweek.comment.mapper.CommentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.*;

@Component
@RequiredArgsConstructor
public class CommentCache {
    private static final int LIMIT = 100;
    private static final Duration TTL = Duration.ofMinutes(5);
    private static final DefaultRedisScript<Long> STORE = new DefaultRedisScript<>("""
            local previous = redis.call('GET', KEYS[2])
            if previous and tonumber(previous) > tonumber(ARGV[1]) then return 0 end
            redis.call('DEL', KEYS[1])
            for n=3,#ARGV,2 do redis.call('ZADD', KEYS[1], ARGV[n], ARGV[n+1]) end
            redis.call('ZREMRANGEBYRANK', KEYS[1], 0, -tonumber(ARGV[2])-1)
            redis.call('EXPIRE', KEYS[1], 300)
            redis.call('SETEX', KEYS[2], 300, ARGV[1])
            return 1
            """, Long.class);
    private final CommentMapper mapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    /**
     * 根据归属表的更新时间读取评论区信息
     * @param type
     * @param objId
     * @return
     */
    public Subject subject(Target type, long objId) {
        Long version = mapper.version(type, objId);
        if (version == null) return null;
        String key = "comment_subject:" + type + ":" + objId;
        String value = redis.opsForValue().get(key);
        if (value != null) {
            Subject cached = decode(value, Subject.class);
            if (cached.revision() == version) return cached;
        }
        Subject s = mapper.subject(type, objId);
        if (s != null) redis.opsForValue().set(key, encode(s), TTL);
        return s;
    }

    /**
     * 取指定楼层的热门或最新编号，超过缓存范围再从数据库接着找
     * @param s
     * @param root
     * @param sort
     * @param cursor
     * @param score
     * @param size
     * @return
     */
    public List<Rank> page(Subject s, long root, Sort sort, Long cursor, Long score, int size) {
        String key = indexKey(s, root, sort);
        String revision = Long.toString(s.revision());
        if (!revision.equals(redis.opsForValue().get(key + ":version"))) {
            rebuild(s, root, sort);
        }
        long start = 0;
        if (cursor != null) {
            String member = member(cursor);
            Long pos = redis.opsForZSet().reverseRank(key, member);
            Double cachedScore = redis.opsForZSet().score(key, member);
            if (pos == null || cachedScore == null || cachedScore.longValue() != score || pos + size >= LIMIT) {
                return mapper.ranks(s.id(), root, sort == Sort.HOT, cursor, score, size);
            }
            start = pos + 1;
        }
        var tuples = redis.opsForZSet().reverseRangeWithScores(key, start, start + size - 1);
        if (!revision.equals(redis.opsForValue().get(key + ":version"))) {
            return mapper.ranks(s.id(), root, sort == Sort.HOT, cursor, score, size);
        }
        if (tuples == null) return List.of();
        return tuples.stream().map(t -> new Rank(Long.parseLong(t.getValue()), t.getScore().longValue())).toList();
    }

    /**
     * 用数据库的前一百条重建排行榜
     * @param s
     * @param root
     * @param sort
     */
    private void rebuild(Subject s, long root, Sort sort) {
        List<Rank> ranks = mapper.ranks(s.id(), root, sort == Sort.HOT, null, null, LIMIT);
        List<String> args = new ArrayList<>();
        args.add(Long.toString(s.revision()));
        args.add(Integer.toString(LIMIT));
        for (Rank rank : ranks) {
            args.add(Long.toString(rank.score()));
            args.add(member(rank.id()));
        }
        String key = indexKey(s, root, sort);
        redis.execute(STORE, List.of(key, key + ":version"), args.toArray());
    }

    /**
     * 事件提交后刷新已经打开过的榜单
     * @param event
     */
    public void refresh(Event event) {
        Subject s = mapper.subject(event.type(), event.objId());
        if (s == null) return;
        String revision = Long.toString(s.revision());
        for (Sort sort : Sort.values()) {
            String key = indexKey(s, event.rootId(), sort);
            String cached = redis.opsForValue().get(key + ":version");
            if (cached != null && !revision.equals(cached)) rebuild(s, event.rootId(), sort);
        }
    }

    /**
     * 批量取评论 JSON，缺少的内容按编号一次查回
     * @param s
     * @param ids
     * @return
     */
    public List<Row> rows(Subject s, List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        String prefix = "comment_content:";
        var keys = ids.stream().map(id -> prefix + id + ":" + s.revision()).toList();
        var cached = redis.opsForValue().multiGet(keys);
        Map<Long, Row> result = new HashMap<>();
        List<Long> missing = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            String value = cached == null ? null : cached.get(i);
            if (value == null) missing.add(ids.get(i));
            else result.put(ids.get(i), decode(value, Row.class));
        }
        if (!missing.isEmpty()) {
            for (Row row : mapper.rows(s.id(), missing)) {
                result.put(row.id(), row);
                redis.opsForValue().set(prefix + row.id() + ":" + s.revision(), encode(row), TTL);
            }
        }
        return ids.stream().map(result::get).filter(Objects::nonNull).toList();
    }

    /**
     * 同分时按数字编号倒序排列
     * @param id
     * @return
     */
    private String member(long id) { return String.format(Locale.ROOT, "%019d", id); }

    private String indexKey(Subject s, long root, Sort sort) {
        String order = sort == Sort.HOT ? "like" : "sw";
        return "comment_index:" + order + ":" + s.type() + ":" + s.objId() + ":" + root;
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("评论缓存写入失败", ex); }
    }

    private <T> T decode(String value, Class<T> type) {
        try { return json.readValue(value, type); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("评论缓存读取失败", ex); }
    }
}
