package com.specialweek.work.api;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.specialweek.work.api.dto.WorkDetailResponse;
import com.specialweek.work.api.dto.FeedPageResponse;
import com.specialweek.work.domain.Work;
import com.specialweek.work.domain.WorkType;
import com.specialweek.work.api.dto.WorkDraftRequest;
import com.specialweek.work.service.WorkPublishingService;
import com.specialweek.work.service.WorkDetailService;
import com.specialweek.work.service.WorkFeedService;
import com.specialweek.work.service.IWorkService;
import com.specialweek.common.util.SystemConstants;
import com.specialweek.common.web.Result;
import com.specialweek.common.web.ScrollResult;
import com.specialweek.counter.dto.WorkFlags;
import com.specialweek.counter.dto.CounterActionResult;
import com.specialweek.counter.service.BitmapStateReader;
import com.specialweek.counter.service.CounterService;
import com.specialweek.follow.service.FollowStateService;
import com.specialweek.limiter.annotation.RateLimiter;
import com.specialweek.storage.OssStorageService;
import com.specialweek.user.domain.User;
import com.specialweek.user.service.IUserService;
import jakarta.annotation.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.apache.ibatis.annotations.Param;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/works")
public class WorkController {

    @Resource
    private IWorkService workService;
    @Resource
    private IUserService userService;
    @Resource
    private WorkPublishingService publishing;
    @Resource
    private CounterService counterService;
    @Resource
    private BitmapStateReader bitmapStateReader;
    @Resource
    private FollowStateService followStateService;
    @Resource
    private WorkFeedService workFeedService;
    @Resource
    private WorkDetailService workDetailService;

    @PutMapping("/{workId}/like")
    public Result like(@PathVariable long workId, @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        requirePublished(workId);
        boolean changed = counterService.like("work", String.valueOf(workId), userId);
        long count = counterService.getCounts("work", String.valueOf(workId), List.of("like"))
                .getOrDefault("like", 0L);
        return Result.ok(new CounterActionResult(workId, true, changed, count));
    }

    @DeleteMapping("/{workId}/like")
    public Result unlike(@PathVariable long workId, @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        requirePublished(workId);
        boolean changed = counterService.unlike("work", String.valueOf(workId), userId);
        long count = counterService.getCounts("work", String.valueOf(workId), List.of("like"))
                .getOrDefault("like", 0L);
        return Result.ok(new CounterActionResult(workId, false, changed, count));
    }

    @PutMapping("/{workId}/favorite")
    public Result favorite(@PathVariable long workId, @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        requirePublished(workId);
        boolean changed = counterService.fav("work", String.valueOf(workId), userId);
        long count = counterService.getCounts("work", String.valueOf(workId), List.of("fav"))
                .getOrDefault("fav", 0L);
        return Result.ok(new CounterActionResult(workId, true, changed, count));
    }

    @DeleteMapping("/{workId}/favorite")
    public Result unfavorite(@PathVariable long workId, @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        requirePublished(workId);
        boolean changed = counterService.unfav("work", String.valueOf(workId), userId);
        long count = counterService.getCounts("work", String.valueOf(workId), List.of("fav"))
                .getOrDefault("fav", 0L);
        return Result.ok(new CounterActionResult(workId, false, changed, count));
    }

    /**
     * 检查work是否发布
     * @param workId
     */
    private void requirePublished(long workId) {
        Work work = workService.getById(workId);
        if (work == null || work.getStatus() == null || work.getStatus() != 1) {
            throw new IllegalArgumentException("作品不存在或未发布");
        }
    }

    @GetMapping("/of/me")
    public Result queryMyWork(@RequestParam(value = "current", defaultValue = "1") Integer current,
                              @RequestParam(required = false) WorkType workType,
                              @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        Page<Work> page = workService.query()
                .eq(workType != null, "work_type", workType)
                .eq("user_id", userId)
                .ne("status", 2)
                .orderByDesc("update_time")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        List<Work> records = page.getRecords();
        workService.fillListMedia(records);
        overlayCounts(records);
        overlayUserState(records, userId);
        return Result.ok(records);
    }

    @GetMapping("/hot")
    public Result queryHotWork(@RequestParam(value = "current", defaultValue = "1") Integer current,
                               @AuthenticationPrincipal Jwt jwt) {
        Long currentUserId = jwt == null ? null : Long.parseLong(jwt.getSubject());
        FeedPageResponse feed = workFeedService.getPublicFeed(current, SystemConstants.MAX_PAGE_SIZE, currentUserId);
        return Result.ok(feed);
    }

    @GetMapping("/of/user")
    public Result queryWorkOfUser(@RequestParam("id") Long id,
                                  @RequestParam(value = "current", defaultValue = "1") Integer current,
                              @RequestParam(required = false) WorkType workType,
                                  @AuthenticationPrincipal Jwt jwt) {
        Page<Work> page = workService.query()
                .eq(workType != null, "work_type", workType)
                .eq("user_id", id)
                .eq("status", 1)
                .orderByDesc("liked")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        List<Work> records = page.getRecords();
        workService.fillListMedia(records);
        overlayCounts(records);
        if (jwt != null) {
            overlayUserState(records, Long.parseLong(jwt.getSubject()));
        } else {
            records.forEach(this::resetUserState);
        }
        return Result.ok(records);
    }

    /**
     * 查看我关注的人的work
     * @param cursorTime
     * @param cursorId
     * @param jwt
     * @return
     */
    @GetMapping("/of/follow")
    public Result queryWorkOfFollow(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime cursorTime,
                                    @RequestParam(required = false) Long cursorId,
                                    @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        ScrollResult scroll = workService.queryFeedOfFollow(userId, cursorTime, cursorId);
        List<Work> records = toWorkList(scroll.getList());
        overlayAuthorInfo(records);
        overlayCounts(records);
        overlayUserState(records, userId);
        return Result.ok(scroll);
    }

    /**
     * 获取work详情页
     * @param id
     * @param jwt
     * @return
     */
    @GetMapping("/{id:[0-9]+}")
    public Result queryWorkById(@PathVariable("id") long id,
                                @AuthenticationPrincipal Jwt jwt) {
        Long uid = jwt == null ? null : Long.parseLong(jwt.getSubject());
        WorkDetailResponse detail = workDetailService.detail(id, uid);
        return detail == null
                ? Result.fail("作品不存在")
                : Result.ok(detail);
    }


    /**
     * 保存作品草稿
     * @param request
     * @param jwt
     * @return
     */
    @PostMapping("/drafts")
    @RateLimiter(
            key = "save:draft:",
            window = 60,
            limit = 3,
            message = "操作过于频繁，请稍后再试",
            type = RateLimiter.LimitType.USER
    )
    public Result saveDraft(@RequestBody WorkDraftRequest request, @AuthenticationPrincipal Jwt jwt) {
        var saved = publishing.save(Long.parseLong(jwt.getSubject()), request);
        long id = saved.id();
        workDetailService.invalidate(id);
        workFeedService.invalidateCache(id);
        workFeedService.contentsChanged();
        return Result.ok(saved);
    }


    /**
     * 提交作品审核
     * @param version
     * @param id
     * @param jwt
     * @return
     */
    @PutMapping("/{id}/publish")
    public Result publish(@PathVariable("id") Long id, @RequestParam long version, @AuthenticationPrincipal Jwt jwt) {
        publishing.publish(Long.parseLong(jwt.getSubject()), id, version);
        workDetailService.invalidate(id);
        workFeedService.invalidateCache(id);
        workFeedService.contentsChanged();
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result delete(@PathVariable("id") long id, @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        Result result = workService.delete(userId, id);
        return result;
    }

    @GetMapping("/of/myfavs")
    public Result getMyFavs(@RequestParam(value = "current", defaultValue = "1") Integer current,
                            @AuthenticationPrincipal Jwt jwt){
        long userId = Long.parseLong(jwt.getSubject());
        return workFeedService.Myfavs(userId, current, SystemConstants.MAX_PAGE_SIZE);
    }

    /**
     * 回收站
     * @param current
     * @return
     */
    @GetMapping("/cleansite")
    public Result deletelist(@RequestParam(value = "current", defaultValue = "1") Integer current,
                             @AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        return Result.ok(workService.deletelist(userId, current,SystemConstants.MAX_PAGE_SIZE));
    }

    @DeleteMapping("/cleansite/forever/{workId}")
    public Result forever(@PathVariable("workId") Long workId,
                          @AuthenticationPrincipal Jwt jwt){
        long userId = Long.parseLong(jwt.getSubject());
        return workService.workDeleteForever(workId, userId);
    }

    @PutMapping("/cleansite/revive/{workId}")
    public Result revive(@PathVariable("workId") Long workId,
                         @AuthenticationPrincipal Jwt jwt){
        long userId = Long.parseLong(jwt.getSubject());
        return workService.revive(workId, userId);
    }
    /**
     * 获得作品计数
     * @param works
     */
    private void overlayCounts(List<Work> works) {
        if (works == null || works.isEmpty()) {
            return;
        }
        List<Long> ids = works.stream()
                .filter(b -> b.getStatus() != null && b.getStatus() == 1)
                .map(Work::getId)
                .toList();
        if (ids.isEmpty()) {
            return;
        }
        Map<String, Map<String, Long>> raw = counterService.getCountsBatch("work",
                ids.stream().map(String::valueOf).toList(), List.of("like", "fav"));
        works.forEach(b -> {
            Map<String, Long> m = raw.get(String.valueOf(b.getId()));
            if (m != null) {
                b.setLiked(clampInt(m.getOrDefault("like", 0L)));
                b.setFavorites(clampInt(m.getOrDefault("fav", 0L)));
            }
        });
    }

    /**
     * 填充用户状
     * @param works
     * @param userId
     */
    private void overlayUserState(List<Work> works, long userId) {
        if (works == null || works.isEmpty()) {
            return;
        }
        List<Long> ids = works.stream().map(Work::getId).toList();
        Map<Long, WorkFlags> flags = bitmapStateReader.getFlagsBatch(ids, userId);
        List<Long> authorIds = works.stream().map(Work::getUserId).distinct().toList();
        Map<Long, Boolean> followStates = followStateService.getBatch(userId, authorIds);
        works.forEach(b -> {
            WorkFlags f = flags.get(b.getId());
            b.setIsLike(f != null && f.liked());
            b.setFaved(f != null && f.favorited());
            Boolean followed = followStates.get(b.getUserId());
            b.setFollowed(followed != null && followed);
        });
    }

    /**
     * 填充作者信息
     * @param works
     */
    private void overlayAuthorInfo(List<Work> works) {
        if (works == null || works.isEmpty()) {
            return;
        }
        List<Long> authorIds = works.stream().map(Work::getUserId).distinct().toList();
        Map<Long, User> users = userService.listByIds(authorIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        works.forEach(b -> {
            User u = users.get(b.getUserId());
            if (u != null) {
                b.setName(u.getNickName());
                b.setIcon(u.getAvatar());
            }
        });
    }

    private void resetUserState(Work work) {
        work.setIsLike(false);
        work.setFaved(false);
        work.setFollowed(false);
    }


    private static List<Work> toWorkList(List<?> list) {
        if (list == null) {
            return new ArrayList<>();
        }
        List<Work> out = new ArrayList<>(list.size());
        for (Object o : list) {
            if (o instanceof Work b) {
                out.add(b);
            }
        }
        return out;
    }

    private static int clampInt(long value) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, value));
    }

}
