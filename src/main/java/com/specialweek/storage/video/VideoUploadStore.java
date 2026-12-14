package com.specialweek.storage.video;

import com.specialweek.work.model.VideoUploadSession;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class VideoUploadStore {
    private static final Duration TTL = Duration.ofDays(7);
    private static final DefaultRedisScript<String> CREATE = new DefaultRedisScript<>("""
            local current = redis.call('GET', KEYS[2])
            if current and current ~= ARGV[1] then return current end
            redis.call('HMSET', KEYS[1], 'objectKey', ARGV[3], 'fileSize', ARGV[4],
                       'fingerprint', ARGV[5], 'completed', '0')
            redis.call('EXPIRE', KEYS[1], ARGV[6])
            redis.call('SETEX', KEYS[2], ARGV[6], ARGV[2])
            return ARGV[2]
            """, String.class);
    private static final DefaultRedisScript<Long> COMPLETE = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 0 then return 0 end
            redis.call('HSET', KEYS[1], 'completed', '1')
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> UNLOCK = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    private String sessionKey(long uid, String id) {
        return "video:upload:{" + uid + "}:" + id;
    }

    private String resumeKey(long uid, String fingerprint, long size) {
        return "video:resume:{" + uid + "}:" + fingerprint + ":" + size;
    }

    private String lockKey(long uid, String id) {
        return "video:merge:{" + uid + "}:" + id;
    }

    public String resumeId(long uid, String fingerprint, long size) {
        return redis.opsForValue().get(resumeKey(uid, fingerprint, size));
    }

    public VideoUploadSession find(long uid, String id) {
        Map<String, String> data = redis.<String, String>opsForHash().entries(sessionKey(uid, id));
        if (data.isEmpty()) return null;
        return new VideoUploadSession(id, data.get("objectKey"), Long.parseLong(data.get("fileSize")),
                data.get("fingerprint"), "1".equals(data.get("completed")));
    }

    public String saveSession(long uid, VideoUploadSession session, String previousId) {
        var keys = List.of(sessionKey(uid, session.uploadId()), resumeKey(uid, session.fingerprint(), session.fileSize()));
        return redis.execute(CREATE, keys, previousId == null ? "" : previousId, session.uploadId(),
                session.objectKey(), Long.toString(session.fileSize()), session.fingerprint(), Long.toString(TTL.toSeconds()));
    }

    public String lockCompletion(long uid, String id) {
        String token = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lockKey(uid, id), token, Duration.ofMinutes(2)))) {
            throw new IllegalArgumentException("视频正在合并，请稍后重试");
        }
        return token;
    }

    public void unlockCompletion(long uid, String id, String token) {
        redis.execute(UNLOCK, List.of(lockKey(uid, id)), token);
    }

    public void completeSession(long uid, String id) {
        if (!Long.valueOf(1).equals(redis.execute(COMPLETE, List.of(sessionKey(uid, id))))) {
            throw new IllegalArgumentException("上传会话已过期，请重新选择文件");
        }
    }

    public String completedVideoKey(long uid, String id) {
        VideoUploadSession session = find(uid, id);
        if (session == null || !session.completed()) {
            throw new IllegalArgumentException("视频上传未完成或已过期，请重新选择文件");
        }
        return session.objectKey();
    }
}
