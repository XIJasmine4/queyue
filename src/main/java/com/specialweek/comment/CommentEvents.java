package com.specialweek.comment;

import com.specialweek.comment.CommentModels.Event;
import com.specialweek.comment.CommentModels.PendingEvent;
import com.specialweek.comment.CommentModels.Target;
import com.specialweek.comment.mapper.CommentMapper;
import com.specialweek.counter.service.CounterService;
import com.specialweek.work.service.WorkDetailService;
import com.specialweek.work.service.WorkFeedService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CommentEvents implements ApplicationRunner {
    private final CommentMapper mapper;
    private final CommentCache cache;
    private final WorkDetailService details;
    private final WorkFeedService feed;
    private final CounterService counters;
    private final TransactionTemplate transactions;
    private final CommentEventTasks tasks;

    /**
     * 记录待处理的评论变化
     * @param sid
     * @param root
     * @param id
     * @param kind
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(long sid, long root, long id, String kind) {
        mapper.bump(sid);
        PendingEvent event = new PendingEvent(sid, root, id, kind);
        if (mapper.event(event) != 1 || event.getId() <= 0) {
            throw new IllegalStateException("评论事件写入失败");
        }
        tasks.afterCommit(event.getId(), this::deliver);
    }

    @Override
    public void run(ApplicationArguments args) {
        tasks.recover(this::deliver);
    }

    /**
     * 保存点赞数并通知热门榜
     * @param id
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void checkpoint(long id) {
        Long sid = mapper.subjectOf(id);
        if (sid == null) return;
        var subject = mapper.lockSubject(sid);
        var row = mapper.row(sid, id);
        if (subject == null || row == null || row.deleted()) return;
        // 先锁再读，多个实例同时写回时也会读到当前的赞数。
        long count = counters.getCounts("comment", Long.toString(id), List.of("like")).get("like");
        boolean authorLiked = counters.isLiked("comment", Long.toString(id), subject.owner());
        boolean flagChanged = ((row.auth() & CommentModels.AUTHOR_LIKED) != 0) != authorLiked;
        if (flagChanged) mapper.flag(id, CommentModels.AUTHOR_LIKED, authorLiked);
        if (mapper.likes(id, count) > 0 || flagChanged) record(sid, row.rootId(), id, "LIKES_CHANGED");
    }

    /**
     * 处理已提交的评论事件
     */
    private void deliver(long id) {
        transactions.executeWithoutResult(status -> {
            Event event = mapper.lockEvent(id);
            if (event == null) return;
            if ("AUTHOR_SYNC".equals(event.kind())) syncAuthorLike(event);
            else refresh(event);
            mapper.ack(id);
        });
    }

    /**
     * 刷新评论影响的缓存
     * @param event
     */
    private void refresh(Event event) {
        cache.refresh(event);
        if (event.type() != Target.PRODUCT && ("CREATED".equals(event.kind()) || "DELETED".equals(event.kind()))) {
            details.invalidate(event.objId());
            feed.invalidateCache(event.objId());
            feed.contentsChanged();
        }
    }
    /**
     * 按已有点赞记录补上作者赞过的标记
     * @param event
     */
    private void syncAuthorLike(Event event) {
        var s = mapper.lockSubject(event.subjectId());
        if (s == null) return;
        var row = mapper.row(s.id(), event.commentId());
        if (row == null || row.deleted()) return;
        boolean liked = counters.isLiked("comment", Long.toString(row.id()), s.owner());
        if (((row.auth() & CommentModels.AUTHOR_LIKED) != 0) != liked) {
            mapper.flag(row.id(), CommentModels.AUTHOR_LIKED, liked);
            record(s.id(), row.rootId(), row.id(), "AUTHOR_LIKE");
        }
    }
}
