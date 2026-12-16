package com.specialweek.storage.api;

import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.StrUtil;
import com.specialweek.common.web.Result;
import com.specialweek.storage.OssStorageService;
import com.specialweek.storage.WorkMedia;
import com.specialweek.storage.dto.PresignRequest;
import com.specialweek.storage.dto.PresignResponse;
import jakarta.annotation.Resource;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

@RestController
public class StorageController {

    @Resource
    private OssStorageService ossStorageService;

    @PostMapping("/works/media/presign")
    public Result presign(@RequestBody PresignRequest request, @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        String scene = request.getScene();
        WorkMedia media = switch (StrUtil.nullToEmpty(scene)) {
            case "work_image" -> WorkMedia.IMAGE;
            case "work_cover" -> WorkMedia.COVER;
            case "work_video_frame" -> WorkMedia.VIDEO_FRAME;
            case "work_content" -> WorkMedia.CONTENT;
            default -> throw new IllegalArgumentException("作品上传类型不支持");
        };
        String ext = normalizeExt(request.getExt(), request.getContentType(), scene);
        if (!ext.matches("\\.[A-Za-z0-9]{1,10}")) return Result.fail("文件拓展名非法");
        return Result.ok(sign(request, media.temporaryKey(userId, ext)));
    }

    /**
     * 商铺图片预签名。
     */
    @PostMapping("/storage/presign/shop-image")
    public Result presignShopImage(
            @RequestBody PresignRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        long userId = Long.parseLong(jwt.getSubject());
        return Result.ok(
                createMerchantImagePresign(
                        request,
                        userId,
                        "shop"
                )
        );
    }

    /**
     * 商品图片预签名。
     */
    @PostMapping("/storage/presign/product-image")
    public Result presignProductImage(
            @RequestBody PresignRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        long userId = Long.parseLong(jwt.getSubject());
        return Result.ok(
                createMerchantImagePresign(
                        request,
                        userId,
                        "product"
                )
        );
    }

    /**
     * 商铺和商品共用图片预签名逻辑。
     */
    private PresignResponse createMerchantImagePresign(
            PresignRequest request,
            long userId,
            String scene
    ) {
        String ext = normalizeExt(
                request.getExt(),
                request.getContentType(),
                "image"
        );

        String date = DateTimeFormatter
                .ofPattern("yyyyMMdd")
                .format(LocalDate.now());

        String objectKey =
                "unconfirmed/"
                        + scene
                        + "/"
                        + userId
                        + "/images/"
                        + date
                        + "/"
                        + UUID.randomUUID()
                        + ext;

        return sign(request, objectKey);
    }

    private PresignResponse sign(PresignRequest request, String objectKey) {
        int expiresIn = 600;
        String putUrl = ossStorageService.generatePresignedPutUrl(objectKey, request.getContentType(), expiresIn);
        Map<String, String> headers = new HashMap<>();
        if (StrUtil.isNotBlank(request.getContentType())) headers.put("Content-Type", request.getContentType());
        return new PresignResponse(objectKey, putUrl, headers, expiresIn);
    }

    private String normalizeExt(
            String ext,
            String contentType,
            String scene
    ) {
        if (StrUtil.isNotBlank(ext)) {
            return ext.startsWith(".") ? ext : "." + ext;
        }

        String type = StrUtil.isBlank(contentType)
                ? ""
                : contentType;

        if ("work_content".equals(scene)) {
            return switch (type) {
                case "text/markdown" -> ".md";
                case "text/html" -> ".html";
                case "text/plain" -> ".txt";
                default -> ".bin";
            };
        }

        return switch (type) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> ".img";
        };
    }
}
