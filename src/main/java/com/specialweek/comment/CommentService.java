package com.specialweek.comment;

import com.specialweek.comment.CommentModels.*;
import com.specialweek.comment.mapper.CommentMapper;
import com.specialweek.counter.service.CounterService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class CommentService {
    private final CommentMapper mapper;
    private final CommentEvents events;
    private final CounterService counters;

    @Value("${queyue.comment.blocked-words:加微信刷单,代开发票}")
    private String[] blockedWords;

    /**
     * 检查作品或商品是否公开
     * @param type
     * @param objId
     * @param lock
     * @return
     */
    public long owner(Target type, long objId, boolean lock) {
        Long owner = mapper.owner(type, objId, lock);
        if (owner == null) throw new IllegalArgumentException("当前评论区不可用");
        return owner;
    }

    /**
     * 保存评论或楼中回复
     * @param type
     * @param objId
     * @param uid
     * @param draft
     * @return
     */
    @Transactional
    public long post(Target type, long objId, long uid, Draft draft) {
        long owner = owner(type, objId, true);
        if (draft == null || draft.requestId() == null) throw new IllegalArgumentException("缺少发送编号");
        String content = draft.content() == null ? "" : draft.content().strip();
        if (content.isBlank() || content.codePointCount(0, content.length()) > 255) {
            throw new IllegalArgumentException("评论请填写 1 到 255 个字");
        }
        String normalized = Normalizer.normalize(content, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        for (String word : blockedWords) {
            if (!word.isBlank() && normalized.contains(word.strip().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("评论含敏感词，请修改后发送");
            }
        }
        mapper.ensure(type, objId, owner);
        long sid = locked(type, objId).id();
        String requestId = draft.requestId().toString();
        Long sent = mapper.sent(sid, uid, requestId);
        if (sent != null) return sent;
        long parent = draft.parentId() == null ? 0 : draft.parentId();
        long root = 0;
        if (parent != 0) {
            Row target = visible(sid, parent);
            root = target.rootId() == 0 ? parent : target.rootId();
        }
        mapper.insert(sid, uid, requestId, root, parent);
        long id = mapper.sent(sid, uid, requestId);
        mapper.writeBody(id, content);
        if (root != 0 && uid == owner) mapper.flag(root, CommentModels.AUTHOR_REPLIED, true);
        mapper.counts(sid, 1, root == 0 ? 1 : 0);
        if (type != Target.PRODUCT) mapper.workCount(objId, sid);
        events.record(sid, root, id, "CREATED");
        return id;
    }

    /**
     * 删除自己的评论，删除一级评论时一并删除楼内回复
     * @param type
     * @param objId
     * @param uid
     * @param id
     */
    @Transactional
    public void remove(Target type, long objId, long uid, long id) {
        long owner = owner(type, objId, true);
        Subject subject = locked(type, objId);
        long sid = subject.id();
        Row row = mapper.row(sid, id);
        if (row == null || row.userId() != uid) throw new IllegalArgumentException("只能删除自己的评论");
        boolean wholeFloor = row.rootId() == 0;
        int removed = mapper.hide(type, objId, id, wholeFloor);
        if (removed == 0) return;
        if (!wholeFloor && uid == owner) {
            mapper.flag(row.rootId(), CommentModels.AUTHOR_REPLIED, mapper.hasAuthorReply(sid, row.rootId()));
        }
        mapper.counts(sid, -removed, wholeFloor ? -1 : 0);
        if (type != Target.PRODUCT) mapper.workCount(objId, sid);
        events.record(sid, row.rootId(), id, "DELETED");
    }

    /**
     * 设置或取消一级评论置顶
     * @param type
     * @param objId
     * @param uid
     * @param id
     * @param enabled
     */
    @Transactional
    public void pin(Target type, long objId, long uid, long id, boolean enabled) {
        long owner = owner(type, objId, true);
        if (owner != uid) throw new IllegalArgumentException("只有作者可以置顶");
        Subject s = locked(type, objId);
        if (visible(s.id(), id).rootId() != 0) throw new IllegalArgumentException("只能置顶一级评论");
        if (enabled == (s.pinned() == id)) return;
        if (s.pinned() != 0) mapper.flag(s.pinned(), CommentModels.PINNED, false);
        if (enabled) mapper.flag(id, CommentModels.PINNED, true);
        events.record(s.id(), 0, id, "PIN_CHANGED");
    }

    /**
     * 更新评论点赞状态
     * @param type
     * @param objId
     * @param uid
     * @param id
     * @param enabled
     */
    @Transactional
    public LikeResult like(Target type, long objId, long uid, long id, boolean enabled) {
        long owner = owner(type, objId, true);
        Subject subject = locked(type, objId);
        Row row = visible(subject.id(), id);
        if (enabled) counters.like("comment", Long.toString(id), uid);
        else counters.unlike("comment", Long.toString(id), uid);
        boolean authorLiked = (row.auth() & CommentModels.AUTHOR_LIKED) != 0;
        if (uid == owner && authorLiked != enabled) {
            mapper.flag(id, CommentModels.AUTHOR_LIKED, enabled);
            events.record(subject.id(), row.rootId(), id, "AUTHOR_LIKE");
            authorLiked = enabled;
        }
        long likes = counters.getCounts("comment", Long.toString(id), List.of("like")).getOrDefault("like", 0L);
        return new LikeResult(enabled, authorLiked, likes);
    }

    /**
     * 锁定当前评论区
     * @param type
     * @param objId
     * @return
     */
    private Subject locked(Target type, long objId) {
        Subject s = mapper.subject(type, objId);
        if (s == null) throw new IllegalArgumentException("评论区为空");
        return mapper.lockSubject(s.id());
    }

    /**
     * 检查回复对象
     * @param sid
     * @param id
     * @return
     */
    private Row visible(long sid, long id) {
        Row row = mapper.row(sid, id);
        if (row == null || row.deleted()) throw new IllegalArgumentException("评论已删除或不属于这里");
        return row;
    }
}
