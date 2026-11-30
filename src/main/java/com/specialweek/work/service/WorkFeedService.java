package com.specialweek.work.service;

import com.specialweek.work.api.dto.FeedPageResponse;
import com.specialweek.common.web.Result;

public interface WorkFeedService {

    FeedPageResponse getPublicFeed(int page, int size, Long currentUserIdNullable);

    void invalidateCache(long workId);

    /**
     * 更新作品列表缓存版本。
     */
    void contentsChanged();

    Result Myfavs(long userId, int page, int size);

//    全量失效
//    void invalidateFeedRanking();
}
