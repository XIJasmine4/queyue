package com.specialweek.work.mapper;

import com.specialweek.work.domain.Work;
import com.specialweek.work.model.WorkFeedRow;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import com.specialweek.work.model.WorkDetailRow;
import com.specialweek.work.model.PendingWorkRow;

import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author specialweek
 * @since 2026-08-15
 */
public interface WorkMapper extends BaseMapper<Work> {

    /**
     * 批量查询图文内容。
     */
    List<Work> selectImageTexts(@Param("ids") List<Long> ids);

    int updateCounterCheckpoint(@Param("workId") long workId,
                                @Param("likeCount") int likeCount,
                                @Param("favoriteCount") int favoriteCount);

    List<Work> selectFeedOfFollow(@Param("userId") long userId,
                                  @Param("maxTime") LocalDateTime maxTime,
                                  @Param("offset") int offset,
                                  @Param("size") int size);

    List<WorkFeedRow> selectHotFeed(@Param("limit") int limit,
                                    @Param("offset") int offset);

    List<WorkFeedRow> selectFeedByIds(@Param("workIds") List<Long> workIds);

    /**
     * 联表查询同时获取work和作者的信息
     * @param workId
     * @return
     */
    WorkDetailRow selectDetailById(@Param("workId") long workId);

    /**
     * 保存作品的图文内容。
     */
    void saveImageText(@Param("workId") long workId, @Param("images") String images,
                       @Param("contentKey") String contentKey);

    /**
     * 查询已完成上传的视频键。
     */
    String selectCompletedVideoKey(@Param("workId") long workId, @Param("uploadId") String uploadId);

    /**
     * 保存作品的视频绑定。
     */
    void saveVideoBinding(@Param("workId") long workId, @Param("objectKey") String objectKey);

    /**
     * 移除作品的视频绑定。
     */
    void deleteVideoBinding(@Param("workId") long workId);

    /**
     * 检查作品有没有视频。
     */
    boolean hasVideo(@Param("workId") long workId);

    /**
     * 检查作品有没有图片或正文。
     */
    boolean hasImageText(@Param("workId") long workId);

    /**
     * 提交作品审核。
     */
    void submitForReview(@Param("workId") long workId);

    /**
     * 查询待审核作品。
     */
    List<PendingWorkRow> selectPendingWorks(@Param("after") long after);

    /**
     * 查询本次送审的作者。
     */
    Long selectPendingOwner(@Param("workId") long workId, @Param("token") String token);

    /**
     * 更新本次审核结果。
     */
    int updateReview(@Param("workId") long workId, @Param("token") String token,
                     @Param("approved") boolean approved);

}
