package com.specialweek.follow.service;

import com.specialweek.follow.dto.RelationCounts;
import com.specialweek.follow.mapper.FollowMapper;
import com.specialweek.follow.schema.RelationKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
public class RelationCounterService {

    private static final int BYTE_LENGTH = 8;
    private static final int FOLLOWEE_INDEX = 1;
    private static final int FANS_INDEX = 2;

    private final StringRedisTemplate redis;
    private final FollowMapper followMapper;
    private final DefaultRedisScript<Long> incrementScript;
    private final DefaultRedisScript<Long> unlockScript;

    public RelationCounterService(StringRedisTemplate redis,
                                  FollowMapper followMapper) {
        this.redis = redis;
        this.followMapper = followMapper;

        this.incrementScript = new DefaultRedisScript<>();
        this.incrementScript.setResultType(Long.class);
        this.incrementScript.setScriptText(INCREMENT_LUA);

        this.unlockScript = new DefaultRedisScript<>();
        this.unlockScript.setResultType(Long.class);
        this.unlockScript.setScriptText(UNLOCK_LUA);
    }

    /**
     * 获得关系计数
     * @param userId
     * @return
     */
    public RelationCounts get(long userId) {
        RelationCounts cached = read(userId);
        if (cached == null) {
            return rebuild(userId);
        }

        // 一个用户最多每 5分钟用 MySQL 抽样校验一次，使用Redis锁
        Boolean check = redis.opsForValue().setIfAbsent(
                RelationKeys.counterCheck(userId),
                "1",
                Duration.ofSeconds(300));
        if (Boolean.TRUE.equals(check)) {
            long dbFollowee = followMapper.countFollowing(userId);
            long dbFans = followMapper.countFollowers(userId);
            if (cached.followee() != dbFollowee || cached.fans() != dbFans) {
                log.warn("关系计数不一致，执行重建: user={}, redis=({},{}), db=({},{})",
                        userId, cached.followee(), cached.fans(), dbFollowee, dbFans);
                return write(userId, dbFollowee, dbFans);
            }
        }
        return cached;
    }

    public void incrementFollowee(long userId, int delta) {
        incrementOrRebuild(userId, FOLLOWEE_INDEX, delta);
    }

    public void incrementFans(long userId, int delta) {
        incrementOrRebuild(userId, FANS_INDEX, delta);
    }

    /**
     * 增加Rdis计数，Lua脚本计数
     * @param userId
     * @param index
     * @param delta
     */
    private void incrementOrRebuild(long userId, int index, int delta) {
        Long result = redis.execute(
                incrementScript,
                List.of(RelationKeys.counter(userId)),
                String.valueOf(index),
                String.valueOf(delta));
        if (result == null || result == -1L) {
            rebuild(userId);
        }
    }

    /**
     * 重建重新写入SDS
     * @param userId
     * @return
     */
    public RelationCounts rebuild(long userId) {
        String lockKey = RelationKeys.counterLock(userId);
        String token = UUID.randomUUID().toString();
        Boolean locked = redis.opsForValue().setIfAbsent(
                lockKey, token, Duration.ofSeconds(5));

        if (!Boolean.TRUE.equals(locked)) {
            RelationCounts cached = read(userId);
            if (cached != null) {
                return cached;
            }
            // 另一线程正在重建时，本次直接返回数据库真值，接口不失败。
            return new RelationCounts(
                    followMapper.countFollowing(userId),
                    followMapper.countFollowers(userId));
        }

        try {
            return write(
                    userId,
                    followMapper.countFollowing(userId),
                    followMapper.countFollowers(userId));
        } finally {
            redis.execute(unlockScript, List.of(lockKey), token);
        }
    }

    private RelationCounts read(long userId) {
        byte[] raw = redis.execute((RedisCallback<byte[]>) connection ->
                connection.stringCommands().get(
                        RelationKeys.counter(userId).getBytes(StandardCharsets.UTF_8)));
        if (raw == null || raw.length != BYTE_LENGTH) {
            return null;
        }
        return new RelationCounts(read32be(raw, 0), read32be(raw, 4));
    }

    private RelationCounts write(long userId, long followee, long fans) {
        byte[] value = new byte[BYTE_LENGTH];
        write32be(value, 0, followee);
        write32be(value, 4, fans);
        redis.execute((RedisCallback<Void>) connection -> {
            connection.stringCommands().set(
                    RelationKeys.counter(userId).getBytes(StandardCharsets.UTF_8),
                    value);
            return null;
        });
        return new RelationCounts(followee, fans);
    }

    private static long read32be(byte[] value, int offset) {
        long n = 0;
        for (int i = 0; i < 4; i++) {
            n = (n << 8) | (value[offset + i] & 0xFFL);
        }
        return n;
    }

    private static void write32be(byte[] value, int offset, long number) {
        long n = Math.max(0L, Math.min(0xFFFF_FFFFL, number));
        value[offset] = (byte) ((n >>> 24) & 0xFF);
        value[offset + 1] = (byte) ((n >>> 16) & 0xFF);
        value[offset + 2] = (byte) ((n >>> 8) & 0xFF);
        value[offset + 3] = (byte) (n & 0xFF);
    }

    private static final String INCREMENT_LUA = """
            local key = KEYS[1]
            local idx = tonumber(ARGV[1])
            local delta = tonumber(ARGV[2])
            local raw = redis.call('GET', key)
            if (not raw) or string.len(raw) ~= 8 then
                return -1
            end
            local function read32be(s, off)
              local b1, b2, b3, b4 = string.byte(s, off + 1, off + 4)
              return ((b1 * 256 + b2) * 256 + b3) * 256 + b4
            end
            local function write32be(n)
              n = math.max(0, math.min(4294967295, n))
              local b4 = n % 256; n = math.floor(n / 256)
              local b3 = n % 256; n = math.floor(n / 256)
              local b2 = n % 256; n = math.floor(n / 256)
              local b1 = n % 256
              return string.char(b1, b2, b3, b4)
            end
            local off = (idx - 1) * 4
            local next = read32be(raw, off) + delta
            if next < 0 then next = 0 end
            local segment = write32be(next)
            raw = string.sub(raw, 1, off)
                  .. segment
                  .. string.sub(raw, off + 5)
            redis.call('SET', key, raw)
            return next
            """;

    private static final String UNLOCK_LUA = """
            if redis.call('GET', KEYS[1]) == ARGV[1] then
              return redis.call('DEL', KEYS[1])
            end
            return 0
            """;
}
