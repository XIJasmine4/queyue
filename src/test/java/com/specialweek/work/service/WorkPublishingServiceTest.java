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
        doReturn(new Work().setId(8L).setWorkType(WorkType.VIDEO).setStatus(status))
                .when(service).lockOwned(8, 2);
    }
    /**
     * 创建视频草稿请求
     * @param uploadId
     * @return
     */

    private WorkDraftRequest change(String uploadId) {
        return new WorkDraftRequest(8L, WorkType.VIDEO, "标题", null, null, null, null, null, uploadId);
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
        when(workMapper.hasVideo(8L)).thenReturn(true);
        service.publish(2, 8);
        verify(workMapper).submitForReview(8L);
        work(3);
        service.publish(2, 8);
        assertThrows(IllegalArgumentException.class, () -> service.save(2, change("")));
        verifyNoInteractions(works, storage);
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
