package com.specialweek.counter.job;

import com.specialweek.work.mapper.WorkMapper;
import com.specialweek.comment.CommentEvents;
import com.specialweek.product.mapper.ProductMapper;
import com.specialweek.work.service.WorkFeedService;
import com.specialweek.counter.service.CounterService;
import com.specialweek.counter.util.RedisScanUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class CounterCheckpointJob {

    private static final String ENTITY_WORK = "work";

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> dirtyConfirmScript;
    private final CounterService counterService;
    private final WorkMapper workMapper;
    private final ProductMapper productMapper;
    private final WorkFeedService workFeedService;
    private final CommentEvents commentEvents;

    @Value("${queyue.counter.checkpoint-batch:200}")
    private int batchSize;

    /**
     * 注入计数检查点任务所需依赖。
     * @param redis
     * @param counterDirtyConfirmScript
     * @param counterService
     * @param workMapper
     * @param productMapper
     * @param workFeedService
     * @param commentEvents
     */
    public CounterCheckpointJob(
            StringRedisTemplate redis,
            @Qualifier("counterDirtyConfirmScript") DefaultRedisScript<Long> counterDirtyConfirmScript,
            CounterService counterService,
            WorkMapper workMapper,
            ProductMapper productMapper,
            WorkFeedService workFeedService, CommentEvents commentEvents) {
        this.redis = redis;
        this.dirtyConfirmScript = counterDirtyConfirmScript;
        this.counterService = counterService;
        this.workMapper = workMapper;
        this.productMapper = productMapper;
        this.workFeedService = workFeedService;
        this.commentEvents = commentEvents;
    }

    /**
     * 批量将作品和商品的 Redis 脏计数同步到数据库。
     */
    @Scheduled(fixedDelayString = "${queyue.counter.checkpoint-ms:30000}",
            initialDelayString = "${queyue.counter.checkpoint-initial-ms:15000}")
    public void checkpoint() {
        int batch = Math.max(1, batchSize);
        checkpoint(ENTITY_WORK, batch);
        checkpoint("product", batch);
        checkpoint("comment", batch);
    }

    /**
     * 同步当前类型的待回写计数
     * @param entityType
     * @param batch
     */
    private void checkpoint(String entityType, int batch) {
        List<String> dirtyKeys = RedisScanUtil.scanKeysOrEmpty(redis, "dirty:v1:" + entityType + ":*", batch);
        for (String dirtyKey : dirtyKeys) {
            String[] parts = dirtyKey.split(":", 4);
            if (parts.length < 4) {
                log.warn("无法解析脏版本 key，跳过: {}", dirtyKey);
                continue;
            }
            long entityIdAsLong;
            try {
                entityIdAsLong = Long.parseLong(parts[3]);
            } catch (NumberFormatException e) {
                log.warn("脏版本 key 的实体 ID 非数字，跳过: {}", dirtyKey);
                continue;
            }
            if (syncOne(entityIdAsLong, parts[2], parts[3], dirtyKey)) {
            }
        }
    }

    /**
     * 同步单个实体的计数并按版本确认脏键。
     * @param entityIdAsLong
     * @param entityType
     * @param entityId
     * @param dirtyKey
     * @return
     */
    private boolean syncOne(long entityIdAsLong, String entityType, String entityId, String dirtyKey) {
        String version = redis.opsForValue().get(dirtyKey);
        if (version == null) {
            return false;
        }
        try {
            if ("comment".equals(entityType)) {
                commentEvents.checkpoint(entityIdAsLong);
            } else if (ENTITY_WORK.equals(entityType)) {
                Map<String, Long> counts = counterService.getCounts(entityType, entityId, List.of("like", "fav"));
                workMapper.updateCounterCheckpoint(
                        entityIdAsLong,
                        clampInt(counts.getOrDefault("like", 0L)),
                        clampInt(counts.getOrDefault("fav", 0L)));
            } else {
                Map<String, Long> counts = counterService.getCounts(entityType, entityId, List.of("fav"));
                productMapper.updateFavoriteCheckpoint(
                        entityIdAsLong, clampInt(counts.getOrDefault("fav", 0L)));
            }
        } catch (RuntimeException e) {
            log.error("检查点写库失败，保留脏键: id={}", entityIdAsLong, e);
            return false;
        }
        redis.execute(dirtyConfirmScript, List.of(dirtyKey), version);
        return true;
    }

    /**
     * 把计数限制在数据库整数字段的有效范围内。
     * @param value
     * @return
     */
    private static int clampInt(long value) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, value));
    }
}
