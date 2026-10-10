package com.specialweek.follow.schema;

public final class RelationKeys {

    private RelationKeys() {
    }

    public static String following(long userId) {
        return "qy:rel:following:" + userId;
    }

    public static String followers(long userId) {
        return "qy:rel:followers:" + userId;
    }

    public static String followingComplete(long userId) {
        return "qy:rel:following:complete:" + userId;
    }

    public static String followersComplete(long userId) {
        return "qy:rel:followers:complete:" + userId;
    }

    public static String state(long fromUserId, long toUserId) {
        return "qy:state:follow:" + fromUserId + ":" + toUserId;
    }

    public static String counter(long userId) {
        return "qy:ucnt:rel:" + userId;
    }

    public static String counterCheck(long userId) {
        return "qy:ucnt:rel:check:" + userId;
    }

    public static String counterLock(long userId) {
        return "qy:lock:ucnt:rel:" + userId;
    }
}
