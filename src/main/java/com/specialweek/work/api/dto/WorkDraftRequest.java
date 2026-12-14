package com.specialweek.work.api.dto;

import com.specialweek.work.domain.WorkType;

import com.specialweek.storage.dto.ConfirmRequest;

/** 草稿提交上传会话编号，服务端根据会话绑定视频。 */
public record WorkDraftRequest(Long id, WorkType workType, String title, String description,
                               ConfirmRequest media, String contentText, String videoUploadId, Long version) {}
