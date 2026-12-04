package com.specialweek.work.api.dto;

import com.specialweek.work.domain.WorkType;

/** 草稿提交上传会话编号，服务端根据会话绑定视频。 */
public record WorkDraftRequest(Long id, WorkType workType, String title, String description,
                               String coverUrl, String images, String contentObjectKey, String contentText,
                               String videoUploadId, Long version) {}
