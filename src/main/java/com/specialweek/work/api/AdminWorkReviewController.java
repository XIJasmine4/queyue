package com.specialweek.work.api;

import com.specialweek.work.service.WorkDetailService;
import com.specialweek.work.service.WorkFeedService;
import com.specialweek.work.service.WorkPublishingService;
import com.specialweek.common.web.Result;
import lombok.RequiredArgsConstructor;
import com.specialweek.work.mapper.WorkMapper;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/work-reviews")
public class AdminWorkReviewController {
    private final WorkMapper workMapper;
    private final WorkDetailService details;
    private final WorkFeedService feeds;
    private final WorkPublishingService publishing;

    public record Decision(String token, Boolean approved) {}

    /**
     * 查询待审核作品
     * @param after
     * @return
     */
    @GetMapping
    public Result pending(@RequestParam(defaultValue = "0") long after) {
        return Result.ok(workMapper.selectPendingWorks(after));
    }

    /**
     * 查看本次送审的作品内容
     * @param id
     * @param token
     * @return
     */
    @GetMapping("/{id}")
    public Result preview(@PathVariable long id, @RequestParam String token) {
        Long ownerId = workMapper.selectPendingOwner(id, token);
        if (ownerId == null) return Result.fail("作品已退出本次审核");
        var detail = details.detail(id, ownerId);
        return detail != null && Integer.valueOf(3).equals(detail.status())
                ? Result.ok(detail) : Result.fail("作品已退出本次审核");
    }

    /**
     * 通过或退回作品
     * @param id
     * @param decision
     * @return
     */
    @PutMapping("/{id}")
    public Result review(@PathVariable long id, @RequestBody Decision decision) {
        if (decision.approved() == null) return Result.fail("请选择审核结果");
        publishing.review(id, decision.token(), decision.approved());
        details.invalidate(id);
        feeds.invalidateCache(id);
        feeds.contentsChanged();
        return Result.ok();
    }
}
