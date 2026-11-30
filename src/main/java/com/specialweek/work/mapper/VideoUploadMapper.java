package com.specialweek.work.mapper;

import com.specialweek.work.model.VideoUploadSession;
import org.apache.ibatis.annotations.Param;

public interface VideoUploadMapper {
    /**
     * 查询作品的上传
     * @param workId
     * @return
     */
    VideoUploadSession selectSession(@Param("workId") long workId);

    /**
     * 保存新建的上传会话
     * @param workId
     * @param uploadId
     * @param objectKey
     * @param fileSize
     * @param fingerprint  视频文件的指纹--sha256
     */
    void saveSession(@Param("workId") long workId, @Param("uploadId") String uploadId,
                     @Param("objectKey") String objectKey, @Param("fileSize") long fileSize,
                     @Param("fingerprint") String fingerprint);

    /**
     * 标记视频上传完成
     * @param workId
     */
    void completeSession(@Param("workId") long workId);
}
