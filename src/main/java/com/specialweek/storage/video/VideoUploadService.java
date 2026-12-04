package com.specialweek.storage.video;

import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSS;
import com.aliyun.oss.model.*;
import com.specialweek.work.domain.Work;
import com.specialweek.work.domain.WorkType;
import com.specialweek.work.service.WorkPublishingService;
import com.specialweek.storage.config.OssProperties;
import lombok.RequiredArgsConstructor;
import com.specialweek.work.mapper.VideoUploadMapper;
import com.specialweek.work.model.VideoUploadSession;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Instant;
import java.util.*;

/** 一篇视频草稿同时保留一个上传会话。保存草稿时绑定正式视频。 */
@Service
@RequiredArgsConstructor
public class VideoUploadService {
    private static final long PART_SIZE = 5 * 1024 * 1024;
    private static final long MAX_SIZE = 50 * 1024 * 1024;
    private final WorkPublishingService publishing;
    private final VideoUploadMapper uploadMapper;
    private final OSS oss;
    private final OssProperties props;

    public record Status(String uploadId, long partSize, int partCount, boolean completed, boolean merged, List<UploadedPart> parts) {}
    public record UploadedPart(int partNumber, long size, String etag) {}
    public record SignedPart(int partNumber, String putUrl) {}

    /**
     * 创建或恢复上传会话
     * @param workId
     * @param uid
     * @param request
     * @return
     */
    @Transactional
    public Status start(long workId, long uid, VideoUploadController.Start request) {
        if (!"video/mp4".equals(request.contentType()) || request.size() <= 0 || request.size() > MAX_SIZE
                || request.fingerprint() == null || !request.fingerprint().matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("请选择 50 MiB 以内的 MP4，并提供小写 SHA-256 文件指纹");
        }
        requireEditable(workId, uid);
        VideoUploadSession old = uploadMapper.selectSession(workId);
        if (old != null && !old.expired() && old.fileSize() == request.size()
                && old.fingerprint().equals(request.fingerprint())) return status(old);
        // 随机键保证旧会话的签名不会覆盖新视频。
        String key = "unconfirmed/videos/" + workId + "/" + UUID.randomUUID() + ".mp4";
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentType("video/mp4");
        metadata.setObjectAcl(CannedAccessControlList.Private);
        String id = oss.initiateMultipartUpload(new InitiateMultipartUploadRequest(bucket(), key, metadata)).getUploadId();
        uploadMapper.saveSession(workId, id, key, request.size(), request.fingerprint());
        return new Status(id, PART_SIZE, partCount(request.size()), false, false, List.of());
    }

    /**
     * 查询上传进度
     * @param workId
     * @param uid
     * @param id
     * @return
     */
    @Transactional
    public Status progress(long workId, long uid, String id) {
        publishing.lockOwned(workId, uid);
        return status(requireSession(workId, id));
    }

    /**
     * 生成分片上传地址
     * @param workId
     * @param uid
     * @param id
     * @param numbers
     * @return
     */
    @Transactional
    public List<SignedPart> sign(long workId, long uid, String id, List<Integer> numbers) {
        requireEditable(workId, uid);
        VideoUploadSession session = requireSession(workId, id);
        if (session.completed() || numbers == null || numbers.isEmpty() || numbers.size() > partCount(session.fileSize())) {
            throw new IllegalArgumentException("上传已完成或分片请求非法");
        }
        List<SignedPart> urls = new ArrayList<>();
        for (Integer number : numbers) {
            if (number == null || number < 1 || number > partCount(session.fileSize())) throw new IllegalArgumentException("分片号非法");
            GeneratePresignedUrlRequest put = new GeneratePresignedUrlRequest(bucket(), session.objectKey(), HttpMethod.PUT);
            put.addQueryParameter("uploadId", id);
            put.addQueryParameter("partNumber", number.toString());
            put.setContentType("application/octet-stream");
            put.setExpiration(Date.from(Instant.now().plusSeconds(600)));
            urls.add(new SignedPart(number, oss.generatePresignedUrl(put).toString()));
        }
        return urls;
    }

    /**
     * 合并分片并记录完成状态
     * @param workId
     * @param uid
     * @param id
     * @param receipts
     */
    @Transactional
    public void complete(long workId, long uid, String id, List<VideoUploadController.Part> receipts) {
        Work work = publishing.lockOwned(workId, uid);
        VideoUploadSession session = requireSession(workId, id);
        if (session.completed()) return;
        checkEditable(work);
        if (!oss.doesObjectExist(bucket(), session.objectKey())) {
            List<PartETag> parts = verifiedParts(session, receipts);
            oss.completeMultipartUpload(new CompleteMultipartUploadRequest(bucket(), session.objectKey(), id, parts));
        }
        if (oss.getObjectMetadata(bucket(), session.objectKey()).getContentLength() != session.fileSize()) {
            throw new IllegalArgumentException("合并后的视频大小与声明不一致");
        }
        verifyMp4Header(session.objectKey());
        uploadMapper.completeSession(workId);
    }

    /**
     * 核对分片大小和 ETag
     * @param session
     * @param receipts
     * @return
     */
    private List<PartETag> verifiedParts(VideoUploadSession session, List<VideoUploadController.Part> receipts) {
        if (receipts == null || receipts.size() != partCount(session.fileSize())) throw new IllegalArgumentException("分片不完整");
        Map<Integer,String> expected = new HashMap<>();
        for (var receipt : receipts) {
            if (receipt == null || receipt.etag() == null) throw new IllegalArgumentException("缺少分片回执");
            expected.put(receipt.partNumber(), receipt.etag().replace("\"", ""));
        }
        List<PartETag> verified = new ArrayList<>();
        for (UploadedPart part : uploaded(session)) {
            int n = part.partNumber();
            long length = n == partCount(session.fileSize()) ? session.fileSize() - (n-1)*PART_SIZE : PART_SIZE;
            if (n < 1 || n > partCount(session.fileSize()) || length != part.size() || !part.etag().equals(expected.get(n))) {
                throw new IllegalArgumentException("分片大小或 ETag 不匹配，请重新上传对应分片");
            }
            verified.add(new PartETag(n, part.etag()));
        }
        if (verified.size() != partCount(session.fileSize())) throw new IllegalArgumentException("仍有分片未上传");
        return verified;
    }

    /**
     * 检查 MP4 文件头
     * @param key
     */
    private void verifyMp4Header(String key) {
        GetObjectRequest get = new GetObjectRequest(bucket(), key);
        get.setRange(0, 11);
        try (OSSObject object = oss.getObject(get)) {
            byte[] header = object.getObjectContent().readNBytes(12);
            if (header.length != 12 || header[4]!='f' || header[5]!='t' || header[6]!='y' || header[7]!='p') {
                throw new IllegalArgumentException("视频缺少 MP4 文件头");
            }
        } catch (IOException e) {
            throw new IllegalStateException("读取视频文件头失败", e);
        }
    }

    /**
     * 组装上传状态
     * @param session
     * @return
     */
    private Status status(VideoUploadSession session) {
        // 合并后的临时对象可以直接重试 complete，此时 OSS 已关闭分片会话。
        boolean merged = session.completed() || oss.doesObjectExist(bucket(), session.objectKey());
        List<UploadedPart> parts = merged
                ? List.of() : uploaded(session);
        return new Status(session.uploadId(), PART_SIZE, partCount(session.fileSize()), session.completed(), merged, parts);
    }

    /**
     * 查询已上传的分片
     * @param session
     * @return
     */
    private List<UploadedPart> uploaded(VideoUploadSession session) {
        ListPartsRequest list = new ListPartsRequest(bucket(), session.objectKey(), session.uploadId());
        return oss.listParts(list).getParts().stream()
                .map(p -> new UploadedPart(p.getPartNumber(), p.getSize(), p.getETag())).toList();
    }

    /**
     * 获取 OSS 桶名
     * @return
     */
    private String bucket() { return props.getBucketName(); }

    /**
     * 校验作品归属和上传权限
     * @param id
     * @param uid
     */
    private void requireEditable(long id, long uid) { checkEditable(publishing.lockOwned(id, uid)); }

    /**
     * 检查作品是否允许上传视频
     * @param work
     */
    private void checkEditable(Work work) {
        if (work.getWorkType() != WorkType.VIDEO || (!Integer.valueOf(0).equals(work.getStatus()) && !Integer.valueOf(4).equals(work.getStatus()))) {
            throw new IllegalArgumentException("只能给自己的草稿或审核退回的视频作品上传文件");
        }
    }

    /**
     * 校验上传会话
     * @param workId
     * @param id
     * @return
     */
    private VideoUploadSession requireSession(long workId, String id) {
        VideoUploadSession s = uploadMapper.selectSession(workId);
        if (s == null || !s.uploadId().equals(id) || (s.expired() && !s.completed())) {
            throw new IllegalArgumentException("上传会话不存在或已过期，请重新初始化");
        }
        return s;
    }

    /**
     * 计算分片数量
     * @param size
     * @return
     */
    private int partCount(long size) {
        return (int) ((size + PART_SIZE - 1) / PART_SIZE);
    }
}
