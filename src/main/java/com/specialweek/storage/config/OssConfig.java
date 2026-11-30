package com.specialweek.storage.config;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OssConfig {
    @org.springframework.context.annotation.Primary
    @Bean(destroyMethod = "shutdown")
    public OSS ossClient(OssProperties props) {
        return new OSSClientBuilder().build(
                props.getEndpoint(), props.getAccessKeyId(), props.getAccessKeySecret());
    }
    /**
     * 创建视频播放签名客户端
     * @param props
     * @return
     */
    @Bean(name = "playbackOss", destroyMethod = "shutdown")
    public OSS playbackClient(OssProperties props) {
        String endpoint = props.getPlaybackEndpoint();
        if (endpoint == null || endpoint.isBlank()) {
            return new OSSClientBuilder().build(props.getEndpoint(), props.getAccessKeyId(), props.getAccessKeySecret());
        }
        var config = new com.aliyun.oss.ClientBuilderConfiguration();
        config.setSupportCname(true);
        return new OSSClientBuilder().build(endpoint, props.getAccessKeyId(), props.getAccessKeySecret(), config);
    }
}
