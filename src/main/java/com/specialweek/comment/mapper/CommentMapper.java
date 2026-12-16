package com.specialweek.comment.mapper;

import com.specialweek.comment.CommentModels.*;
import org.apache.ibatis.annotations.Param;
import java.util.List;

public interface CommentMapper {
    /**
     * 查询公开对象的作者
     * @param type
     * @param objId
     * @param lock
     * @return
     */
    Long owner(@Param("type") Target type, @Param("objId") long objId, @Param("lock") boolean lock);

    /**
     * 创建评论区
     * @param owner
     * @param type
     * @param objId
     */
    void ensure(@Param("type") Target type, @Param("objId") long objId, @Param("owner") long owner);

    /**
     * 读取评论区
     * @param type
     * @param objId
     * @return
     */
    Subject subject(@Param("type") Target type, @Param("objId") long objId);

    /**
     * 查询评论区更新时间
     * @param type
     * @param objId
     * @return
     */
    Long version(@Param("type") Target type, @Param("objId") long objId);

    /**
     * 按评论查归属
     * @param id
     * @return
     */
    Long subjectOf(@Param("id") long id);

    /**
     * 锁定评论区
     * @param sid
     * @return
     */
    Subject lockSubject(@Param("sid") long sid);

    /**
     * 查询一条评论
     * @param sid
     * @param id
     * @return
     */
    Row row(@Param("sid") long sid, @Param("id") long id);

    /**
     * 查询发送记录
     * @param sid
     * @param uid
     * @param requestId
     * @return
     */
    Long sent(@Param("sid") long sid, @Param("uid") long uid, @Param("requestId") String requestId);

    /**
     * 保存评论索引
     * @param sid
     * @param uid
     * @param requestId
     * @param root
     * @param parent
     */
    void insert(@Param("sid") long sid, @Param("uid") long uid, @Param("requestId") String requestId, @Param("root") long root, @Param("parent") long parent);

    /**
     * 保存评论正文
     * @param id
     * @param content
     */
    void writeBody(@Param("id") long id, @Param("content") String content);

    /**
     * 查看楼里的作者回复
     * @param sid
     * @param root
     * @return
     */
    boolean hasAuthorReply(@Param("sid") long sid, @Param("root") long root);

    /**
     * 更新评论数量
     * @param sid
     * @param delta
     * @param roots
     */
    void counts(@Param("sid") long sid, @Param("delta") int delta, @Param("roots") int roots);

    /**
     * 同步作品评论数
     * @param objId
     * @param sid
     */
    void workCount(@Param("objId") long objId, @Param("sid") long sid);

    /**
     * 删除单条回复或整楼评论
     * @param type
     * @param objId
     * @param id
     * @param wholeFloor
     * @return
     */
    int hide(@Param("type") Target type, @Param("objId") long objId,
             @Param("id") long id, @Param("wholeFloor") boolean wholeFloor);

    /**
     * 更新评论的作者标记
     * @param id
     * @param mask
     * @param enabled
     */
    void flag(@Param("id") long id, @Param("mask") int mask, @Param("enabled") boolean enabled);

    /**
     * 刷新评论区版本
     * @param sid
     */
    void bump(@Param("sid") long sid);

    /**
     * 更新评论赞数
     * @param id
     * @param count
     * @return
     */
    int likes(@Param("id") long id, @Param("count") long count);

    /**
     * 分页查询评论编号
     * @param sid
     * @param root
     * @param hot
     * @param cursor
     * @param score
     * @param size
     * @return
     */
    List<Rank> ranks(@Param("sid") long sid, @Param("root") long root, @Param("hot") boolean hot, @Param("cursor") Long cursor, @Param("score") Long score, @Param("size") int size);

    /**
     * 批量读取评论信息
     * @param sid
     * @param ids
     * @return
     */
    List<Row> rows(@Param("sid") long sid, @Param("ids") List<Long> ids);

    int event(PendingEvent event);

    List<Long> pendingIds(@Param("after") long after, @Param("limit") int limit);

    Event lockEvent(@Param("id") long id);

    /**
     * 确认事件已处理
     * @param id
     */
    void ack(@Param("id") long id);
}
