package com.specialweek;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * @author specialweek
 * @since 2026-08-15
 */
@EnableScheduling
@MapperScan({
        "com.specialweek.comment.mapper",
        "com.specialweek.user.mapper",
        "com.specialweek.shop.mapper",
        "com.specialweek.work.mapper",
        "com.specialweek.follow.mapper",
        "com.specialweek.voucher.mapper",
        "com.specialweek.product.mapper",
        "com.specialweek.audit.mapper",
        "com.specialweek.counter.mapper"
})
@SpringBootApplication
public class QueYueApplication {

    public static void main(String[] args) {
        SpringApplication.run(QueYueApplication.class, args);
    }

}
