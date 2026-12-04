package com.specialweek.work.service;

import com.specialweek.work.api.dto.WorkDraftRequest;
import com.specialweek.work.domain.Work;
import com.specialweek.work.domain.WorkType;
import com.specialweek.storage.OssStorageService;
import org.junit.jupiter.api.Test;
import com.specialweek.work.mapper.WorkMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkPublishingServiceTest {
    private final WorkMapper workMapper = mock(WorkMapper.class);
    private final IWorkService works = mock(IWorkService.class);
    private final OssStorageService storage = mock(OssStorageService.class);
    private final WorkPublishingService service = spy(new WorkPublishingService(works, workMapper, storage));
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
        return new WorkDraftRequest(8L, WorkType.VIDEO, "标题", null, null, null, null, null, uploadId, 0L);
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
        when(workMapper.selectCompletedVideoKey(8L, "upload")).thenReturn("unconfirmed/videos/8/new.mp4");
        service.save(2, change("upload"));
        verify(storage).promoteVideo("unconfirmed/videos/8/new.mp4", "works/8/videos/new.mp4");
        verify(workMapper).saveVideoBinding(8L, "works/8/videos/new.mp4");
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
        verify(works, times(1)).saveOrUpdate(work);
        verifyNoInteractions(workMapper, storage);
    }

    /**
     * 验证空标题和默认封面的保存与送审
     */
    @Test
    void draftCanOmitTitleAndCoverButSubmissionNeedsTitle() {
        Work work = new Work().setId(8L).setWorkType(WorkType.IMAGE_TEXT).setStatus(0).setVersion(0L);
        doReturn(work).when(service).lockOwned(8, 2);
        var request = new WorkDraftRequest(8L, WorkType.IMAGE_TEXT, "   ", null, "", "first.jpg", null, null, null, 0L);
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
}
