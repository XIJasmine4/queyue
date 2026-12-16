package com.specialweek.common.util;

/**
 * @author specialweek
 * @since 2026-08-15
 */
public class RedisConstants {
    public static final String LOGIN_CODE_KEY = "login:code:";
    public static final String LOGIN_REGISTER_KEY = "login:code:register:";
    public static final String LOGIN_RESET_KEY = "login:code:reset:";
    public static final String CACHE_SHOP_TYPE_KEY = "cache:shopType:";

    public static final Long CACHE_NULL_TTL = 2L;

    public static final Long CACHE_SHOP_TTL = 30L;
    public static final String CACHE_SHOP_KEY = "cache:shop:";

    public static final String LOCK_SHOP_KEY = "lock:shop:";

    public static final String USER_SIGN_KEY = "sign:";
    public static final String CACHE_VOUCHER_LIST_KEY = "cache:voucher:list:";
    public static final String CACHE_PRODUCT_LIST_KEY = "cache:product:list:";
}
