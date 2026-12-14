package com.specialweek.storage.video;

import com.specialweek.common.web.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** 视频分片由客户端直传 OSS，接口只管理上传会话和分片签名。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/works")
public class VideoUploadController {
    private final VideoUploadService uploads;

    public record Start(long size, String contentType, String fingerprint) {}
    public record Numbers(List<Integer> partNumbers) {}
    public record Part(int partNumber, String etag) {}
    public record Complete(List<Part> parts) {}

    /**
     * 创建或恢复视频上传
     * @param request
     * @param jwt
     * @return
     */
    @PostMapping("/video-uploads")
    public Result start(@RequestBody Start request, @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(uploads.start(Long.parseLong(jwt.getSubject()), request));
    }

    /**
     * 查询视频上传进度
     * @param uploadId
     * @param jwt
     * @return
     */
    @GetMapping("/video-uploads/{uploadId}")
    public Result progress(@PathVariable String uploadId, @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(uploads.progress(Long.parseLong(jwt.getSubject()), uploadId));
    }

    /**
     * 生成分片上传地址
     * @param uploadId
     * @param request
     * @param jwt
     * @return
     */
    @PostMapping("/video-uploads/{uploadId}/parts")
    public Result sign(@PathVariable String uploadId,
                       @RequestBody Numbers request, @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(uploads.sign(Long.parseLong(jwt.getSubject()), uploadId, request.partNumbers()));
    }

    /**
     * 完成视频上传
     * @param uploadId
     * @param request
     * @param jwt
     * @return
     */
    @PostMapping("/video-uploads/{uploadId}/complete")
    public Result complete(@PathVariable String uploadId,
                           @RequestBody Complete request, @AuthenticationPrincipal Jwt jwt) {
        uploads.complete(Long.parseLong(jwt.getSubject()), uploadId, request.parts());
        return Result.ok();
    }

}
