package com.specialweek.storage.video;

import com.aliyun.oss.OSS;
import com.aliyun.oss.model.*;
import com.specialweek.work.domain.Work;
import com.specialweek.work.domain.WorkType;
import com.specialweek.work.service.WorkPublishingService;
import com.specialweek.storage.config.OssProperties;
import org.junit.jupiter.api.Test;
import com.specialweek.work.mapper.VideoUploadMapper;
import com.specialweek.work.model.VideoUploadSession;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VideoUploadServiceTest {
    private final OSS oss = mock(OSS.class);
    private final VideoUploadMapper uploadMapper = mock(VideoUploadMapper.class);
    private final WorkPublishingService publishing = mock(WorkPublishingService.class);
    private final OssProperties props = new OssProperties();
    private final VideoUploadService uploads = new VideoUploadService(publishing, uploadMapper, oss, props);
    /**
     * 准备上传会话
     * @param completed
     */

    private void existingSession(boolean completed) throws Exception {
        props.setBucketName("test-bucket");
        when(publishing.lockOwned(8, 2)).thenReturn(new Work().setWorkType(WorkType.VIDEO).setStatus(0));
        when(uploadMapper.selectSession(8L)).thenReturn(new VideoUploadSession("upload-a",
                "unconfirmed/videos/8/a.mp4", 6L * 1024 * 1024, "a".repeat(64), completed, false));
    }

    /**
     * 验证续传时复用会话和分片
     */
    @Test
    void resumeReportsUploadedPartAndKeepsSameSession() throws Exception {
        existingSession(false);
        PartSummary first = new PartSummary();
        first.setPartNumber(1);
        first.setETag("receipt");
        first.setSize(5L * 1024 * 1024);
        PartListing listing = mock(PartListing.class);
        when(listing.getParts()).thenReturn(List.of(first));
        when(oss.listParts(any())).thenReturn(listing);
        var status = uploads.start(8, 2, new VideoUploadController.Start(6L * 1024 * 1024,
                "video/mp4", "a".repeat(64)));
        assertEquals("upload-a", status.uploadId());
        assertEquals(2, status.partCount());
        assertEquals("receipt", status.parts().get(0).etag());
        verify(oss, never()).initiateMultipartUpload(any());
    }

    /**
     * 验证合并后中断时可以继续确认
     */
    @Test
    void mergedObjectCanResumeWithoutListingParts() throws Exception {
        existingSession(false);
        when(oss.doesObjectExist("test-bucket", "unconfirmed/videos/8/a.mp4")).thenReturn(true);
        var status = uploads.progress(8, 2, "upload-a");
        assertTrue(status.merged());
        assertFalse(status.completed());
        assertTrue(status.parts().isEmpty());
        verify(oss, never()).listParts(any());
    }

    /**
     * 验证合并后记录上传完成状态
     */
    @Test
    void stagesVideoAfterSuccessfulMergeAndHeaderCheck() throws Exception {
        existingSession(false);
        PartSummary first = part(1, 5 * 1024 * 1024, "first");
        PartSummary last = part(2, 1024 * 1024, "last");
        PartListing listing = mock(PartListing.class);
        when(listing.getParts()).thenReturn(List.of(first, last));
        when(oss.listParts(any())).thenReturn(listing);
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(6L * 1024 * 1024);
        when(oss.getObjectMetadata(anyString(), anyString())).thenReturn(metadata);
        OSSObject object = new OSSObject();
        object.setObjectContent(new java.io.ByteArrayInputStream(
                new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'}));
        when(oss.getObject(any(GetObjectRequest.class))).thenReturn(object);

        uploads.complete(8, 2, "upload-a", List.of(new VideoUploadController.Part(2, "last"),
                new VideoUploadController.Part(1, "first")));
        var order = inOrder(oss, uploadMapper);
        order.verify(oss).completeMultipartUpload(any());
        verify(oss, never()).copyObject(any(CopyObjectRequest.class));
        order.verify(uploadMapper).completeSession(8L);
    }
    /**
     * 创建分片回执
     * @param number
     * @param size
     * @param receipt
     * @return
     */

    private PartSummary part(int number, long size, String receipt) {
        PartSummary part = new PartSummary();
        part.setPartNumber(number);
        part.setSize(size);
        part.setETag(receipt);
        return part;
    }

    /**
     * 验证缺少分片时无法合并
     */
    @Test
    void missingPartCannotPublishPartialVideo() throws Exception {
        existingSession(false);
        assertThrows(IllegalArgumentException.class, () -> uploads.complete(8, 2, "upload-a", List.of()));
        verify(oss, never()).completeMultipartUpload(any());
    }

    /**
     * 验证重复完成上传时保留原内容
     */
    @Test
    void repeatedCompletionDoesNotOverwriteNewContent() throws Exception {
        existingSession(true);
        uploads.complete(8, 2, "upload-a", List.of());
        verifyNoInteractions(oss);
    }

    /**
     * 验证会话编号和分片编号
     */
    @Test
    void rejectsAnotherSessionAndInvalidPartNumber() throws Exception {
        existingSession(false);
        assertThrows(IllegalArgumentException.class, () -> uploads.sign(8, 2, "another", List.of(1)));
        assertThrows(IllegalArgumentException.class, () -> uploads.sign(8, 2, "upload-a", List.of(3)));
        verifyNoInteractions(oss);
    }

}
