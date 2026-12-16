package com.specialweek.comment;

import com.specialweek.comment.mapper.CommentMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.LongConsumer;

@Slf4j
@Component
public class CommentEventTasks {
    private static final int BATCH_SIZE = 100;
    private static final int[] RETRY_SECONDS = {1, 5, 30};
    private final CommentMapper mapper;
    private final Executor executor;
    private final TaskScheduler scheduler;

    public CommentEventTasks(CommentMapper mapper, @Qualifier("applicationTaskExecutor") Executor executor,
                             TaskScheduler scheduler) {
        this.mapper = mapper;
        this.executor = executor;
        this.scheduler = scheduler;
    }

    void afterCommit(long id, LongConsumer handler) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                submit(Long.toString(id), () -> handler.accept(id), 0);
            }
        });
    }

    void recover(LongConsumer handler) {
        submit("启动补偿", () -> {
            long after = 0;
            List<Long> ids;
            do {
                ids = mapper.pendingIds(after, BATCH_SIZE);
                for (long id : ids) {
                    attempt(Long.toString(id), () -> handler.accept(id), 0);
                    after = id;
                }
            } while (ids.size() == BATCH_SIZE);
        }, 0);
    }

    private void submit(String name, Runnable task, int retry) {
        try {
            executor.execute(() -> attempt(name, task, retry));
        } catch (RejectedExecutionException ex) {
            log.error("评论任务未入队，保留至下次启动处理：{}", name, ex);
        }
    }

    private void attempt(String name, Runnable task, int retry) {
        try {
            task.run();
        } catch (RuntimeException ex) {
            if (retry == RETRY_SECONDS.length) {
                log.error("评论任务重试耗尽，保留至下次启动处理：{}", name, ex);
                return;
            }
            int delay = RETRY_SECONDS[retry];
            log.warn("评论任务失败，{} 秒后重试：{}", delay, name, ex);
            try {
                scheduler.schedule(() -> submit(name, task, retry + 1), Instant.now().plusSeconds(delay));
            } catch (RejectedExecutionException rejected) {
                log.error("评论任务无法安排重试，保留至下次启动处理：{}", name, rejected);
            }
        }
    }
}
