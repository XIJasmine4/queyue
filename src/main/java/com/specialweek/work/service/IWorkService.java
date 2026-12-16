package com.specialweek.work.service;

import com.specialweek.work.domain.Work;
import com.baomidou.mybatisplus.extension.service.IService;
import com.specialweek.common.web.Result;
import com.specialweek.common.web.ScrollResult;

import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author specialweek
 * @since 2026-08-15
 */
public interface IWorkService extends IService<Work> {

    /**
     * 批量填充作品列表的图片和视频预览地址
     * @param works
     */
    void fillListMedia(List<Work> works);

    Result delete(long userid, long id);

    ScrollResult queryFeedOfFollow(long userId, LocalDateTime cursorTime, Long cursorId);

    List<Work> deletelist(long userId, Integer current, int maxPageSize);

    Result workDeleteForever(Long workId, long userId);

    Result revive(Long workId, long userId);
}
