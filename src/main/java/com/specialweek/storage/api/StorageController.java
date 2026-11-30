package com.specialweek.storage.api;

import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.StrUtil;
import com.specialweek.work.domain.Work;
import com.specialweek.work.domain.WorkType;
import com.specialweek.work.service.IWorkService;
import com.specialweek.common.web.Result;
import com.specialweek.storage.OssStorageService;
import com.specialweek.storage.dto.ConfirmRequest;
import com.specialweek.storage.dto.ConfirmResponse;
import com.specialweek.storage.dto.ConfirmedObject;
import com.specialweek.storage.dto.PresignRequest;
import com.specialweek.storage.dto.PresignResponse;
import jakarta.annotation.Resource;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
public class StorageController {

    @Resource
    private OssStorageService ossStorageService;

    @Resource
    private IWorkService workService;

    /**
     * 生成作品图片、封面和正文的上传地址
     * @param workId
     * @param request
     * @param jwt
     * @return
     */
    @PostMapping("/works/{workId}/media/presign")
    public Result presign(
            @PathVariable long workId,
            @RequestBody PresignRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        long userId = Long.parseLong(jwt.getSubject());

        Work post = workService.getById(workId);
        if (post == null
                || !Long.valueOf(userId).equals(post.getUserId())) {
            return Result.fail("草稿不存在或无权限");
        }

        String scene = request.getScene();
        if (!Integer.valueOf(0).equals(post.getStatus()) && !Integer.valueOf(4).equals(post.getStatus())) return Result.fail("请先保存草稿");
        if (!"work_image".equals(scene) && !"work_content".equals(scene) && !"work_cover".equals(scene)) {
            return Result.fail("作品上传类型不支持");
        }
        if (StrUtil.isNotBlank(request.getExt()) && !request.getExt().matches("\\.?[A-Za-z0-9]{1,10}")) {
            return Result.fail("文件拓展名非法");
        }
        if (post.getWorkType() == WorkType.VIDEO && !"work_cover".equals(scene)) {
            return Result.fail("视频草稿只支持在这里上传封面");
        }
        String ext = normalizeExt(
                request.getExt(),
                request.getContentType(),
                scene
        );

        String objectKey;

        if ("work_content".equals(scene)) {
            objectKey = "unconfirmed/works/"
                    + workId
                    + "/content." + UUID.randomUUID()
                    + ext;

        } else if ("work_cover".equals(scene)) {
            objectKey = "unconfirmed/works/"
                    + workId
                    + "/cover." + UUID.randomUUID()
                    + ext;

        } else {
            String date = DateTimeFormatter
                    .ofPattern("yyyyMMdd")
                    .format(LocalDate.now());

            objectKey = "unconfirmed/works/"
                    + workId
                    + "/images/"
                    + date
                    + "/"
                    + UUID.randomUUID()
                    + ext;
        }

        int expiresIn = 600;

        String putUrl =
                ossStorageService.generatePresignedPutUrl(
                        objectKey,
                        request.getContentType(),
                        expiresIn
                );

        Map<String, String> headers = new HashMap<>();
        if (StrUtil.isNotBlank(request.getContentType())) {
            headers.put("Content-Type", request.getContentType());
        }

        return Result.ok(
                new PresignResponse(
                        objectKey,
                        putUrl,
                        headers,
                        expiresIn
                )
        );
    }

    /**
     * 确认作品图片、封面和正文
     * @param workId
     * @param request
     * @param jwt
     * @return
     */
    @PostMapping("/works/{workId}/media/confirm")
    public Result confirm(
            @PathVariable long workId,
            @RequestBody ConfirmRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        long userId = Long.parseLong(jwt.getSubject());

        Work post = workService.getById(workId);
        if (post == null
                || !Long.valueOf(userId).equals(post.getUserId())) {
            return Result.fail("草稿不存在或无权限");
        }

        if (!Integer.valueOf(0).equals(post.getStatus()) && !Integer.valueOf(4).equals(post.getStatus())) return Result.fail("请先保存草稿");
        if (post.getWorkType() == WorkType.VIDEO
                && (StrUtil.isNotBlank(request.getContentKey())
                || (request.getImageKeys() != null && !request.getImageKeys().isEmpty()))) {
            return Result.fail("视频草稿只支持在这里确认封面");
        }
        ConfirmResponse response = new ConfirmResponse();

        List<ConfirmedObject> images = new ArrayList<>();

        if (request.getImageKeys() != null) {
            for (String key : request.getImageKeys()) {
                if (StrUtil.isBlank(key)) {
                    continue;
                }

                ConfirmedObject confirmed =
                        confirmWorkObject(workId, key, "images/");

                if (confirmed == null) {
                    return Result.fail("imageKey 非法");
                }

                images.add(confirmed);
            }
        }

        response.setImages(images);

        if (StrUtil.isNotBlank(request.getCoverKey())) {
            ConfirmedObject confirmed =
                    confirmWorkObject(
                            workId,
                            request.getCoverKey(),
                            "cover"
                    );

            if (confirmed == null) {
                return Result.fail("coverKey 非法");
            }

            response.setCover(confirmed);
        }

        if (StrUtil.isNotBlank(request.getContentKey())) {
            ConfirmedObject confirmed =
                    confirmWorkObject(
                            workId,
                            request.getContentKey(),
                            "content."
                    );

            if (confirmed == null) {
                return Result.fail("contentKey 非法");
            }

            response.setContent(confirmed);
        }

        return Result.ok(response);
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

        int expiresIn = 600;

        String putUrl =
                ossStorageService.generatePresignedPutUrl(
                        objectKey,
                        request.getContentType(),
                        expiresIn
                );

        Map<String, String> headers = new HashMap<>();
        if (StrUtil.isNotBlank(request.getContentType())) {
            headers.put("Content-Type", request.getContentType());
        }

        return new PresignResponse(
                objectKey,
                putUrl,
                headers,
                expiresIn
        );
    }

    /**
     * 将作品临时文件复制到正式路径
     * @param workId
     * @param key
     * @param segment
     * @return
     */
    private ConfirmedObject confirmWorkObject(
            long workId,
            String key,
            String segment
    ) {
        String formalPrefix =
                "works/" + workId + "/" + segment;

        String temporaryPrefix =
                "unconfirmed/works/" + workId + "/" + segment;

        if (key.startsWith(formalPrefix)) {
            return new ConfirmedObject(
                    key,
                    ossStorageService.publicUrl(key)
            );
        }

        if (key.startsWith(temporaryPrefix)) {
            String target =
                    formalPrefix + (segment.endsWith("/") || segment.endsWith(".") ? "" : ".")
                    + UUID.randomUUID() + key.substring(key.lastIndexOf('.'));

            ossStorageService.copyObject(key, target);

            return new ConfirmedObject(
                    target,
                    ossStorageService.publicUrl(target)
            );
        }

        return null;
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
