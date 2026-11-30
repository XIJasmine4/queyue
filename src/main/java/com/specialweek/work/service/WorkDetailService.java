package com.specialweek.work.service;

import com.specialweek.work.api.dto.WorkDetailResponse;

public interface WorkDetailService {
    WorkDetailResponse detail(long workId, Long currentUserId);
    void invalidate(long workId);
}
