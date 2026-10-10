package com.specialweek.follow.service;

import com.specialweek.follow.mapper.FollowMapper;
import com.specialweek.follow.model.FollowRelationRow;
import com.specialweek.follow.schema.RelationKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
public class RelationCacheService {

    private static final Duration LIST_TTL = Duration.ofHours(2);
    private static final int MAX_CACHED_PREFIX = 1000;

    private final StringRedisTemplate redis;
    private final FollowMapper followMapper;
    private final DefaultRedisScript<Long> changeScript;

    public RelationCacheService(StringRedisTemplate redis,
                                FollowMapper followMapper) {
        this.redis = redis;
        this.followMapper = followMapper;
        this.changeScript = new DefaultRedisScript<>();
        this.changeScript.setResultType(Long.class);
        this.changeScript.setScriptText(CHANGE_LUA);
    }

    public List<Long> following(long userId, int offset, int limit) {
        return readList(
                RelationKeys.following(userId),
                RelationKeys.followingComplete(userId),
                userId, offset, limit, true);
    }

    public List<Long> followers(long userId, int offset, int limit) {
        return readList(
                RelationKeys.followers(userId),
                RelationKeys.followersComplete(userId),
                userId, offset, limit, false);
    }

    /**
     * 直接重建ZSET。
     * @param zsetKey
     * @param completeKey
     * @param userId
     * @param offset
     * @param limit
     * @param followingDirection
     * @return
     */
    private List<Long> readList(String zsetKey,
                                String completeKey,
                                long userId,
                                int offset,
                                int limit,
                                boolean followingDirection) {
        int safeOffset = Math.max(0, offset);
        // 最高是100条，这里依旧多取一条，用来判断hasmore
        int safeLimit = Math.min(Math.max(1, limit), 101);
        int need = safeOffset + safeLimit;

        if (need > MAX_CACHED_PREFIX) {
            List<FollowRelationRow> rows = followingDirection
                    ? followMapper.selectFollowingRows(userId, safeLimit, safeOffset)
                    : followMapper.selectFollowerRows(userId, safeLimit, safeOffset);
            return rowIds(rows);
        }

        Long size = redis.opsForZSet().zCard(zsetKey);
        boolean complete = Boolean.TRUE.equals(redis.hasKey(completeKey));
        if ((size == null || size < need) && !complete) {
            refillPrefix(zsetKey, completeKey, userId, need, followingDirection);
        }

        Set<String> members = redis.opsForZSet().reverseRange(
                zsetKey, safeOffset, safeOffset + safeLimit - 1L);
        if (members == null || members.isEmpty()) {
            return List.of();
        }
        List<Long> result = new ArrayList<>(members.size());
        for (String member : members) {
            result.add(Long.parseLong(member));
        }
        return result;
    }

    /**
     * 缓存未命中时的填补缓存，填补的是最新的。
     * @param zsetKey
     * @param completeKey
     * @param userId
     * @param need
     * @param followingDirection
     */
    private void refillPrefix(String zsetKey,
                              String completeKey,
                              long userId,
                              int need,
                              boolean followingDirection) {
        int fetchSize = Math.min(Math.max(need, 100), MAX_CACHED_PREFIX);
        List<FollowRelationRow> rows = followingDirection
                ? followMapper.selectFollowingRows(userId, fetchSize, 0)
                : followMapper.selectFollowerRows(userId, fetchSize, 0);

        // 用数据库前缀完整替换缓存前缀，顺便清掉可能存在的旧成员。
        redis.delete(zsetKey);
        redis.delete(completeKey);
        if (!rows.isEmpty()) {
            for (FollowRelationRow row : rows) {
                long score = row.getCreateTime()
                        .atZone(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli();
                redis.opsForZSet().add(
                        zsetKey,
                        String.valueOf(row.getRelatedUserId()),
                        score);
            }
            redis.expire(zsetKey, LIST_TTL);
        }
        if (rows.size() < fetchSize) {
            redis.opsForValue().set(completeKey, "1", LIST_TTL);
        }
    }

    /**
     * 更新Redis中的关系缓存
     * @param fromUserId
     * @param toUserId
     * @param following
     * @param scoreMillis
     */
    public void onRelationChanged(long fromUserId,
                                  long toUserId,
                                  boolean following,
                                  long scoreMillis) {
        try {
            redis.execute(
                    changeScript,
                    List.of(
                            RelationKeys.following(fromUserId),
                            RelationKeys.followers(toUserId),
                            RelationKeys.followingComplete(fromUserId),
                            RelationKeys.followersComplete(toUserId),
                            RelationKeys.state(fromUserId, toUserId)),
                    following ? "1" : "0",
                    String.valueOf(fromUserId),
                    String.valueOf(toUserId),
                    String.valueOf(scoreMillis),
                    String.valueOf(LIST_TTL.toMillis()),
                    String.valueOf(Duration.ofMinutes(12).toMillis()));
        } catch (RuntimeException e) {
            // 防止只更新了一个方向。删除列表缓存后，下一次读取会从 DB 回填。
            redis.delete(List.of(
                    RelationKeys.following(fromUserId),
                    RelationKeys.followers(toUserId),
                    RelationKeys.followingComplete(fromUserId),
                    RelationKeys.followersComplete(toUserId),
                    RelationKeys.state(fromUserId, toUserId)));
            log.warn("关系缓存更新失败，已失效相关缓存: from={}, to={}",
                    fromUserId, toUserId, e);
        }
    }

    private static List<Long> rowIds(List<FollowRelationRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> result = new ArrayList<>(rows.size());
        for (FollowRelationRow row : rows) {
            result.add(row.getRelatedUserId());
        }
        return result;
    }

    private static final String CHANGE_LUA = """
            local followingKey = KEYS[1]
            local followersKey = KEYS[2]
            local followingComplete = KEYS[3]
            local followersComplete = KEYS[4]
            local stateKey = KEYS[5]
            local active = ARGV[1]
            local fromUser = ARGV[2]
            local toUser = ARGV[3]
            local score = tonumber(ARGV[4])
            local listTtl = tonumber(ARGV[5])
            local stateTtl = tonumber(ARGV[6])

            if active == '1' then
              -- 只更新已经建立过的缓存；complete 存在表示空列表也已被完整缓存。
              if redis.call('EXISTS', followingKey) == 1
                    or redis.call('EXISTS', followingComplete) == 1 then
                redis.call('ZADD', followingKey, score, toUser)
                redis.call('PEXPIRE', followingKey, listTtl)
              end
              if redis.call('EXISTS', followersKey) == 1
                    or redis.call('EXISTS', followersComplete) == 1 then
                redis.call('ZADD', followersKey, score, fromUser)
                redis.call('PEXPIRE', followersKey, listTtl)
              end
              redis.call('SET', stateKey, '1', 'PX', stateTtl)
            else
              redis.call('ZREM', followingKey, toUser)
              redis.call('ZREM', followersKey, fromUser)
              redis.call('SET', stateKey, '0', 'PX', stateTtl)
            end

            if redis.call('EXISTS', followingComplete) == 1 then
              redis.call('PEXPIRE', followingComplete, listTtl)
            end
            if redis.call('EXISTS', followersComplete) == 1 then
              redis.call('PEXPIRE', followersComplete, listTtl)
            end
            return 1
            """;
}
