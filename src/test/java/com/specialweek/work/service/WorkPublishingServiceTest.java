package com.specialweek.work.service;

import com.specialweek.work.api.dto.WorkDraftRequest;
import com.specialweek.work.domain.Work;
import com.specialweek.work.domain.WorkType;
import com.specialweek.storage.OssStorageService;
import com.specialweek.storage.video.VideoUploadStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import com.specialweek.storage.WorkMedia;
import com.specialweek.storage.dto.ConfirmRequest;
import com.specialweek.storage.dto.ConfirmedObject;
import java.util.List;
import com.specialweek.work.mapper.WorkMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkPublishingServiceTest {
    private final WorkMapper workMapper = mock(WorkMapper.class);
    private final IWorkService works = mock(IWorkService.class);
    private final OssStorageService storage = mock(OssStorageService.class);
    private final VideoUploadStore sessions = mock(VideoUploadStore.class);
    private final WorkPublishingService service = spy(new WorkPublishingService(works, workMapper, storage, sessions));
    @BeforeEach
    void setup() {
        when(works.updateById(any(Work.class))).thenReturn(true);
    }

    /**
     * 准备指定状态的作品
     * @param status
     */

    private void work(int status) {
        doAnswer(call -> new Work().setId(8L).setTitle("标题").setVersion(0L)
                .setWorkType(WorkType.VIDEO).setStatus(status)).when(service).lockOwned(8, 2);
    }
    /**
     * 创建视频草稿请求
     * @param uploadId
     * @return
     */

    private WorkDraftRequest change(String uploadId) {
        return new WorkDraftRequest(8L, WorkType.VIDEO, "标题", null, null, null, uploadId, 0L);
    }

    /**
     * 验证保存时更新视频绑定
     */
    @Test
    void savesOnlyTheSelectedVideoChange() {
        work(0);
        service.save(2, change(null));
        verifyNoInteractions(workMapper, storage);
        service.save(2, change(""));
        verify(workMapper).deleteVideoBinding(8L);
        verifyNoInteractions(sessions);
        when(sessions.completedVideoKey(2L, "upload")).thenReturn("unconfirmed/videos/users/2/new.mp4");
        service.save(2, change("upload"));
        verify(storage).promoteVideo("unconfirmed/videos/users/2/new.mp4", "works/8/videos/new.mp4");
        verify(workMapper).saveVideoBinding(8L, "works/8/videos/new.mp4");
        when(sessions.completedVideoKey(2L, "outdated")).thenThrow(new IllegalArgumentException("上传会话已过期"));
        assertThrows(IllegalArgumentException.class, () -> service.save(2, change("outdated")));
    }

    /**
     * 验证送审后锁定作品
     */
    @Test
    void submitEntersReviewAndPendingContentIsLocked() {
        work(0);
        assertThrows(IllegalArgumentException.class, () -> service.publish(2, 8, 1));
        when(workMapper.hasVideo(8L)).thenReturn(true);
        service.publish(2, 8, 0);
        verify(workMapper).submitForReview(8L);
        work(3);
        service.publish(2, 8, 0);
        assertThrows(IllegalArgumentException.class, () -> service.save(2, change("")));
        verifyNoInteractions(works, storage);
    }

    /**
     * 验证旧页面不能覆盖或提交新草稿
     */
    @Test
    void stalePageCannotSaveOrSubmit() {
        Work work = new Work().setId(8L).setWorkType(WorkType.VIDEO).setStatus(0).setVersion(0L);
        doReturn(work).when(service).lockOwned(8, 2);
        assertEquals(1L, service.save(2, change(null)).version());
        assertThrows(IllegalArgumentException.class, () -> service.save(2, change("")));
        assertThrows(IllegalArgumentException.class, () -> service.publish(2, 8, 0));
        verify(works, times(1)).updateById(work);
        verifyNoInteractions(workMapper, storage);
    }

    /**
     * 验证空标题和默认封面的保存与送审
     */
    @Test
    void draftCanOmitTitleAndCoverButSubmissionNeedsTitle() {
        Work work = new Work().setId(8L).setWorkType(WorkType.IMAGE_TEXT).setStatus(0).setVersion(0L);
        doReturn(work).when(service).lockOwned(8, 2);
        ConfirmRequest media = new ConfirmRequest();
        media.setCoverKey("");
        media.setImageKeys(List.of("works/8/images/first.jpg"));
        when(storage.confirmWorkObject(2, 8, WorkMedia.IMAGE, "works/8/images/first.jpg"))
                .thenReturn(new ConfirmedObject("works/8/images/first.jpg", "https://oss/works/8/images/first.jpg"));
        var request = new WorkDraftRequest(8L, WorkType.IMAGE_TEXT, "   ", null, media, null, null, 0L);
        long version = service.save(2, request).version();
        assertEquals("", work.getCoverUrl());
        assertEquals("", work.getTitle());
        assertThrows(IllegalArgumentException.class, () -> service.publish(2, 8, version));
        work.setTitle("字".repeat(61));
        assertThrows(IllegalArgumentException.class, () -> service.publish(2, 8, version));
        work.setTitle("字".repeat(60));
        when(workMapper.hasImageText(8L)).thenReturn(true);
        service.publish(2, 8, version);
        verify(workMapper).submitForReview(8L);
    }

    /**
     * 验证只处理本次送审的作品
     */
    @Test
    void onlyCurrentPendingSubmissionCanBeDecided() {
        when(workMapper.updateReview(8L, "current", true)).thenReturn(1);
        service.review(8, "current", true);
        verify(workMapper).updateReview(8L, "current", true);
        assertThrows(IllegalArgumentException.class, () -> service.review(8, "old", true));
        when(workMapper.updateReview(8L, "other", false)).thenReturn(1);
        service.review(8, "other", false);
    }
    @Test
    void cannotCreateAnEmptyWork() {
        for (WorkType type : WorkType.values()) {
            var empty = new WorkDraftRequest(null, type, " ", null, null, null, null, null);
            assertThrows(IllegalArgumentException.class, () -> service.save(2, empty));
        }
        verifyNoInteractions(works, storage, workMapper);
    }

    @Test
    void firstSaveBindsOnlySelectedMediaAndReturnsFormalKeys() {
        when(works.save(any())).thenAnswer(call -> {
            call.getArgument(0, Work.class).setId(42L);
            return true;
        });
        var media = new ConfirmRequest();
        String image = WorkMedia.IMAGE.temporaryKey(2, ".jpg");
        media.setImageKeys(List.of(image));
        media.setCoverKey(WorkMedia.COVER.temporaryKey(2, ".jpg"));
        media.setContentKey(WorkMedia.CONTENT.temporaryKey(2, ".md"));
        when(storage.confirmWorkObject(eq(2L), eq(42L), any(), anyString())).thenAnswer(call -> {
            String key = call.getArgument(2, WorkMedia.class).formalKey(2, 42, call.getArgument(3));
            return new ConfirmedObject(key, "https://oss/" + key);
        });
        var saved = service.save(2, new WorkDraftRequest(null, WorkType.IMAGE_TEXT, null, null, media, "正文", null, null));
        assertEquals(0L, saved.version());
        assertEquals(42L, saved.id());
        assertTrue(saved.media().getCover().getObjectKey().startsWith("works/42/cover."));
        verify(works).save(any(Work.class));
        verify(workMapper).saveImageText(42L, saved.media().getImages().get(0).getUrl(), saved.media().getContent().getObjectKey());
        assertThrows(IllegalArgumentException.class, () -> WorkMedia.IMAGE.formalKey(3, 42, image));
        assertThrows(IllegalArgumentException.class, () -> WorkMedia.COVER.formalKey(2, 42, image));
        assertThrows(IllegalArgumentException.class, () -> WorkMedia.IMAGE.formalKey(2, 42, "works/43/images/x.jpg"));
    }
}
