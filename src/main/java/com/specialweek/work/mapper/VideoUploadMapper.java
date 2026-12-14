package com.specialweek.work.mapper;

import com.specialweek.work.model.VideoUploadSession;
import org.apache.ibatis.annotations.Param;

public interface VideoUploadMapper {
    VideoUploadSession resumable(@Param("userId") long userId, @Param("fingerprint") String fingerprint,
                                 @Param("fileSize") long fileSize);

    VideoUploadSession selectSession(@Param("userId") long userId, @Param("uploadId") String uploadId,
                                     @Param("lock") boolean lock);

    void saveSession(@Param("userId") long userId, @Param("uploadId") String uploadId,
                     @Param("objectKey") String objectKey, @Param("fileSize") long fileSize,
                     @Param("fingerprint") String fingerprint);

    void completeSession(@Param("userId") long userId, @Param("uploadId") String uploadId);

    void removeExpired(@Param("userId") long userId);
}
