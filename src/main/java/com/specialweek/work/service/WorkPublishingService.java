package com.specialweek.work.service;

import cn.hutool.core.util.StrUtil;
import com.specialweek.work.api.dto.WorkDraftRequest;
import com.specialweek.work.domain.Work;
import com.specialweek.work.domain.WorkType;
import com.specialweek.storage.OssStorageService;
import com.specialweek.storage.WorkMedia;
import com.specialweek.storage.dto.ConfirmRequest;
import com.specialweek.storage.dto.ConfirmResponse;
import com.specialweek.storage.dto.ConfirmedObject;
import com.specialweek.storage.video.VideoUploadStore;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import com.specialweek.work.mapper.WorkMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkPublishingService {
    public record SavedDraft(long id, long version, ConfirmResponse media) {}

    private final IWorkService works;
    private final WorkMapper workMapper;
    private final OssStorageService storage;
    private final VideoUploadStore sessions;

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
    public SavedDraft save(long userId, WorkDraftRequest request) {
        Work work = request.id() == null ? new Work() : lockOwned(request.id(), userId);
        if (Integer.valueOf(2).equals(work.getStatus())) throw new IllegalArgumentException("请先恢复作品");
        if (Integer.valueOf(3).equals(work.getStatus())) throw new IllegalArgumentException("请等待作品审核完成");
        boolean creating = work.getId() == null;
        ConfirmRequest media = request.media() == null ? new ConfirmRequest() : request.media();
        boolean hasImages = media.getImageKeys() != null && !media.getImageKeys().isEmpty();
        if (creating) {
            if (request.workType() == null) throw new IllegalArgumentException("请选择作品类型");
            if (!hasImages && StrUtil.isAllBlank(request.title(), request.description(), media.getContentKey(),
                    media.getCoverKey(), request.videoUploadId())) {
                throw new IllegalArgumentException("请先填写内容或上传文件");
            }
            work.setWorkType(request.workType());
            work.setUserId(userId);
            work.setVersion(0L);
        } else if (request.workType() != null && request.workType() != work.getWorkType()) {
            throw new IllegalArgumentException("草稿类型不能修改");
        } else {
            checkVersion(work, request.version());
            work.setVersion(work.getVersion() + 1);
        }
        if (request.title() != null) work.setTitle(request.title().strip());
        if (request.description() != null) work.setDescription(request.description());
        if (StrUtil.isBlank(work.getDescription()) && StrUtil.isNotBlank(request.contentText())) {
            work.setDescription(StrUtil.subPre(request.contentText().trim(), 50));
        }
        if (work.getWorkType() == WorkType.VIDEO && (hasImages || StrUtil.isNotBlank(media.getContentKey()))) {
            throw new IllegalArgumentException("视频作品只接收视频和封面");
        }
        if (work.getWorkType() == WorkType.IMAGE_TEXT && StrUtil.isNotBlank(request.videoUploadId())) {
            throw new IllegalArgumentException("图文作品不能绑定视频");
        }
        work.setStatus(0);
        if (creating && !works.save(work)) throw new IllegalStateException("创建草稿失败");
        long workId = work.getId();
        ConfirmResponse confirmed = new ConfirmResponse();
        if (StrUtil.isNotBlank(media.getCoverKey())) {
            confirmed.setCover(storage.confirmWorkObject(userId, workId, WorkMedia.COVER, media.getCoverKey()));
            work.setCoverUrl(confirmed.getCover().getUrl());
        } else if (media.getCoverKey() != null) {
            work.setCoverUrl("");
        }
        if ((!creating || confirmed.getCover() != null) && !works.updateById(work)) {
            throw new IllegalStateException("更新草稿失败");
        }
        if (work.getWorkType() == WorkType.IMAGE_TEXT) {
            saveImageText(userId, workId, media, confirmed);
        } else if (request.videoUploadId() != null) {
            saveVideo(userId, workId, request.videoUploadId());
        }
        return new SavedDraft(workId, work.getVersion(), confirmed);
    }

    private void saveImageText(long userId, long workId, ConfirmRequest media, ConfirmResponse confirmed) {
        String images = null;
        if (media.getImageKeys() != null) {
            for (String key : media.getImageKeys()) {
                if (StrUtil.isBlank(key)) throw new IllegalArgumentException("图片地址不能为空");
                confirmed.getImages().add(storage.confirmWorkObject(userId, workId, WorkMedia.IMAGE, key));
            }
            images = confirmed.getImages().stream().map(ConfirmedObject::getUrl).collect(Collectors.joining(","));
            if (images.length() > 2048) throw new IllegalArgumentException("图片过多，请减少图片数量");
        }
        String contentKey = media.getContentKey();
        if (StrUtil.isNotBlank(contentKey)) {
            confirmed.setContent(storage.confirmWorkObject(userId, workId, WorkMedia.CONTENT, contentKey));
            contentKey = confirmed.getContent().getObjectKey();
        }
        workMapper.saveImageText(workId, images, contentKey);
    }

    /**
     * 保存草稿的视频绑定
     * @param workId
     * @param uploadId
     */
    private void saveVideo(long userId, long workId, String uploadId) {
        if (uploadId.isEmpty()) {
            workMapper.deleteVideoBinding(workId);
            return;
        }
        String source = sessions.completedVideoKey(userId, uploadId);
        String target = "works/" + workId + "/videos/" + source.substring(source.lastIndexOf('/') + 1);
        storage.promoteVideo(source, target);
        workMapper.saveVideoBinding(workId, target);
    }

    /**
     * 校验编辑时的作品版本
     * @param work
     * @param version
     */
    private void checkVersion(Work work, Long version) {
        if (!work.getVersion().equals(version)) {
            throw new IllegalArgumentException("草稿版本已变化，请保留当前修改并重新打开作品");
        }
    }

    /**
     * 校验内容并提交审核
     * @param userId
     * @param id
     * @param version
     */
    @Transactional
    public void publish(long userId, long id, long version) {
        Work work = lockOwned(id, userId);
        checkVersion(work, version);
        if (Integer.valueOf(1).equals(work.getStatus()) || Integer.valueOf(3).equals(work.getStatus())) return;
        if (!Integer.valueOf(0).equals(work.getStatus()) && !Integer.valueOf(4).equals(work.getStatus())) {
            throw new IllegalArgumentException("只能提交草稿或退回的作品");
        }
        if (StrUtil.isBlank(work.getTitle())) throw new IllegalArgumentException("请填写标题");
        if (work.getTitle().length() > 60) throw new IllegalArgumentException("标题最多 60 个字符");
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
