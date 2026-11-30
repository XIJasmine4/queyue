package com.specialweek.work.service;

import cn.hutool.core.util.StrUtil;
import com.specialweek.work.api.dto.WorkDraftRequest;
import com.specialweek.work.domain.Work;
import com.specialweek.work.domain.WorkType;
import com.specialweek.storage.OssStorageService;
import lombok.RequiredArgsConstructor;
import com.specialweek.work.mapper.WorkMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkPublishingService {
    private final IWorkService works;
    private final WorkMapper workMapper;
    private final OssStorageService storage;

    /**
     * 校验归属并锁定作品
     * @param id
     * @param userId
     * @return
     */
    public Work lockOwned(long id, long userId) {
        Work work = works.lambdaQuery().eq(Work::getId, id).eq(Work::getUserId, userId)
                .last("FOR UPDATE").one();
        if (work == null) throw new IllegalArgumentException("作品不存在或无权限");
        return work;
    }

    /**
     * 保存作品草稿
     * @param userId
     * @param request
     * @return
     */
    @Transactional
    public long save(long userId, WorkDraftRequest request) {
        Work work = request.id() == null ? new Work() : lockOwned(request.id(), userId);
        if (Integer.valueOf(2).equals(work.getStatus())) throw new IllegalArgumentException("请先恢复作品");
        if (Integer.valueOf(3).equals(work.getStatus())) throw new IllegalArgumentException("请等待作品审核完成");
        if (work.getId() == null) {
            if (request.workType() == null) throw new IllegalArgumentException("请选择作品类型");
            work.setWorkType(request.workType());
            work.setUserId(userId);
        } else if (request.workType() != null && request.workType() != work.getWorkType()) {
            throw new IllegalArgumentException("草稿类型不能修改");
        }

        if (request.title() != null) work.setTitle(request.title());
        if (request.description() != null) work.setDescription(request.description());
        if (StrUtil.isBlank(work.getDescription()) && StrUtil.isNotBlank(request.contentText())) {
            work.setDescription(StrUtil.subPre(request.contentText().trim(), 50));
        }
        if (request.coverUrl() != null) work.setCoverUrl(request.coverUrl());
        if (work.getWorkType() == WorkType.IMAGE_TEXT && StrUtil.isBlank(work.getCoverUrl())
                && StrUtil.isNotBlank(request.images())) {
            work.setCoverUrl(request.images().split(",", 2)[0].trim());
        }

        work.setStatus(0);
        works.saveOrUpdate(work);
        if (work.getWorkType() == WorkType.IMAGE_TEXT) {
            workMapper.saveImageText(work.getId(), request.images(), request.contentObjectKey());
        } else if (StrUtil.isNotBlank(request.images()) || StrUtil.isNotBlank(request.contentObjectKey())) {
            throw new IllegalArgumentException("视频作品只接收视频和封面");
        } else if (request.videoUploadId() != null) {
            saveVideo(work.getId(), request.videoUploadId());
        }
        return work.getId();
    }

    /**
     * 保存草稿的视频绑定
     * @param workId
     * @param uploadId
     */
    private void saveVideo(long workId, String uploadId) {
        if (uploadId.isEmpty()) {
            workMapper.deleteVideoBinding(workId);
            return;
        }
        String source = workMapper.selectCompletedVideoKey(workId, uploadId);
        if (source == null) throw new IllegalArgumentException("视频上传记录已失效，请重新选择文件");
        String target = "works/" + workId + "/videos/" + source.substring(source.lastIndexOf('/') + 1);
        storage.promoteVideo(source, target);
        workMapper.saveVideoBinding(workId, target);
    }

    /**
     * 校验内容并提交审核
     * @param userId
     * @param id
     */
    @Transactional
    public void publish(long userId, long id) {
        Work work = lockOwned(id, userId);
        if (Integer.valueOf(1).equals(work.getStatus()) || Integer.valueOf(3).equals(work.getStatus())) return;
        if (!Integer.valueOf(0).equals(work.getStatus()) && !Integer.valueOf(4).equals(work.getStatus())) {
            throw new IllegalArgumentException("只能提交草稿或退回的作品");
        }
        boolean hasContent = work.getWorkType() == WorkType.VIDEO
                ? workMapper.hasVideo(id) : workMapper.hasImageText(id);
        if (!hasContent) {
            throw new IllegalArgumentException("请先保存图文内容或完成视频上传");
        }
        workMapper.submitForReview(id);
    }

    /**
     * 处理本次作品审核
     * @param id
     * @param token
     * @param approved
     */
    @Transactional
    public void review(long id, String token, boolean approved) {
        if (workMapper.updateReview(id, token, approved) != 1) {
            throw new IllegalArgumentException("审核记录已变化，请刷新列表");
        }
    }
}
