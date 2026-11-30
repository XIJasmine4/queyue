package com.specialweek.work.model;

public record VideoUploadSession(String uploadId, String objectKey, long fileSize, String fingerprint,
                                 boolean completed, boolean expired) {}
