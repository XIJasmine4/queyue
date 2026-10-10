package com.specialweek.follow.api;

import com.specialweek.common.web.Result;
import com.specialweek.follow.dto.FollowActionResponse;
import com.specialweek.follow.service.IFollowService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/follow")
@RequiredArgsConstructor
public class FollowController {

    private final IFollowService followService;

    @GetMapping("/or/not/{id}")
    public Result orNot(@PathVariable("id") Long id,
                        @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        return Result.ok(followService.isFollowed(userId, id));
    }

    @PutMapping("/{id}/{isFollow}")
    public Result follow(@PathVariable("id") Long id,
                         @PathVariable("isFollow") Boolean isFollow,
                         @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        FollowActionResponse response = Boolean.TRUE.equals(isFollow)
                ? followService.follow(userId, id)
                : followService.unfollow(userId, id);
        return Result.ok(response);
    }

    @GetMapping("/common/{id}")
    public Result common(@PathVariable("id") Long id,
                         @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        return Result.ok(followService.commonFollows(userId, id));
    }

    /**
     * 关系，我是否关注了它，他是否关注了我啥的。
     * @param id
     * @param jwt
     * @return
     */
    @GetMapping("/status/{id}")
    public Result status(@PathVariable("id") Long id,
                         @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        return Result.ok(followService.relationStatus(userId, id));
    }

    /**
     * 关注列表
     * @param id
     * @param offset
     * @param limit
     * @return
     */
    @GetMapping("/following/{id}")
    public Result following(@PathVariable("id") Long id,
                            @RequestParam(value = "offset", defaultValue = "0") int offset,
                            @RequestParam(value = "limit", defaultValue = "20") int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), 100);
        return Result.ok(followService.following(id, safeOffset, safeLimit));
    }

    /**
     * 粉丝
     * @param id
     * @param offset
     * @param limit
     * @return
     */
    @GetMapping("/followers/{id}")
    public Result followers(@PathVariable("id") Long id,
                            @RequestParam(value = "offset", defaultValue = "0") int offset,
                            @RequestParam(value = "limit", defaultValue = "20") int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(Math.max(1, limit), 100);
        return Result.ok(followService.followers(id, safeOffset, safeLimit));
    }


    @GetMapping("/counter/{id}")
    public Result counter(@PathVariable("id") Long id) {
        return Result.ok(followService.counts(id));
    }
}
