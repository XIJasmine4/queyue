package com.specialweek.storage.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "oss")
public class OssProperties {
    private String endpoint;
    private String accessKeyId;
    private String accessKeySecret;
    private String bucketName;
    private String publicUrl;
    // 可选，已经绑定到同一 Bucket 的 HTTPS 播放域名。
    private String playbackEndpoint;
    private String folder = "avatars"; // 默认上传目录
}
