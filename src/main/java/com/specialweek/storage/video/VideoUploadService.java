package com.specialweek.storage.video;

import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.*;
import com.specialweek.storage.config.OssProperties;
import com.specialweek.work.model.VideoUploadSession;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class VideoUploadService {
    private static final long PART_SIZE = 5 * 1024 * 1024;
    private static final long MAX_SIZE = 50 * 1024 * 1024;
    private final VideoUploadStore sessions;
    private final OSS oss;
    private final OssProperties props;

    public record Status(String uploadId, long partSize, int partCount, boolean completed, boolean merged, List<UploadedPart> parts) {}
    public record UploadedPart(int partNumber, long size, String etag) {}
    public record SignedPart(int partNumber, String putUrl) {}

    /**
     * 创建或恢复上传会话
     * @param uid
     * @param request
     * @return
     */
    public Status start(long uid, VideoUploadController.Start request) {
        if (!"video/mp4".equals(request.contentType()) || request.size() <= 0 || request.size() > MAX_SIZE
                || request.fingerprint() == null || !request.fingerprint().matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("请选择 50 MiB 以内的 MP4，并提供小写 SHA-256 文件指纹");
        }
        String previousId = sessions.resumeId(uid, request.fingerprint(), request.size());
        VideoUploadSession old = previousId == null ? null : sessions.find(uid, previousId);
        if (old != null) {
            try {
                if (!old.completed() || oss.doesObjectExist(bucket(), old.objectKey())) return status(old);
            } catch (OSSException ex) {
                if (!"NoSuchUpload".equals(ex.getErrorCode())) throw ex;
            }
        }
        String key = "unconfirmed/videos/users/" + uid + "/" + UUID.randomUUID() + ".mp4";
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentType("video/mp4");
        metadata.setObjectAcl(CannedAccessControlList.Private);
        String id = oss.initiateMultipartUpload(new InitiateMultipartUploadRequest(bucket(), key, metadata)).getUploadId();
        var session = new VideoUploadSession(id, key, request.size(), request.fingerprint(), false);
        String activeId = sessions.saveSession(uid, session, previousId);
        if (!id.equals(activeId)) {
            oss.abortMultipartUpload(new AbortMultipartUploadRequest(bucket(), key, id));
            return progress(uid, activeId);
        }
        return new Status(id, PART_SIZE, partCount(request.size()), false, false, List.of());
    }

    /**
     * 查询上传进度
     * @param uid
     * @param id
     * @return
     */
    public Status progress(long uid, String id) {
        return status(requireSession(uid, id));
    }

    /**
     * 生成分片上传地址
     * @param uid
     * @param id
     * @param numbers
     * @return
     */
    public List<SignedPart> sign(long uid, String id, List<Integer> numbers) {
        VideoUploadSession session = requireSession(uid, id);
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
     * @param uid
     * @param id
     * @param receipts
     */
    public void complete(long uid, String id, List<VideoUploadController.Part> receipts) {
        String token = sessions.lockCompletion(uid, id);
        try {
            VideoUploadSession session = requireSession(uid, id);
            if (session.completed()) return;
            if (!oss.doesObjectExist(bucket(), session.objectKey())) {
                List<PartETag> parts = verifiedParts(session, receipts);
                oss.completeMultipartUpload(new CompleteMultipartUploadRequest(bucket(), session.objectKey(), id, parts));
            }
            if (oss.getObjectMetadata(bucket(), session.objectKey()).getContentLength() != session.fileSize()) {
                throw new IllegalArgumentException("合并后的视频大小与声明不一致");
            }
            verifyMp4Header(session.objectKey());
            sessions.completeSession(uid, id);
        } finally {
            sessions.unlockCompletion(uid, id, token);
        }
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

    private VideoUploadSession requireSession(long uid, String id) {
        VideoUploadSession s = sessions.find(uid, id);
        if (s == null) {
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
