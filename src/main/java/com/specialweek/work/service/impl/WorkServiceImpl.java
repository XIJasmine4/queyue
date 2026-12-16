package com.specialweek.work.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.specialweek.work.domain.Work;
import com.specialweek.work.mapper.WorkMapper;
import com.specialweek.work.service.WorkDetailService;
import com.specialweek.work.service.WorkFeedService;
import com.specialweek.work.service.IWorkService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.specialweek.common.util.SystemConstants;
import com.specialweek.common.web.Result;
import com.specialweek.common.web.ScrollResult;
import com.specialweek.storage.OssStorageService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author specialweek
 * @since 2026-08-15
 */
@Service
public class WorkServiceImpl extends ServiceImpl<WorkMapper, Work> implements IWorkService {

    @Resource
    private WorkFeedService workFeedService;
    @Resource
    private WorkDetailService workDetailService;

    @Resource
    private OssStorageService storage;

    @Override
    public void fillListMedia(List<Work> works) {
        if (works.isEmpty()) return;
        var byId = works.stream().collect(Collectors.toMap(Work::getId, work -> work));
        for (Work media : baseMapper.selectListMedia(List.copyOf(byId.keySet()))) {
            Work work = byId.get(media.getId());
            work.setImages(media.getImages()).setContentObjectKey(media.getContentObjectKey());
            work.setVideoUrl(storage.videoPlaybackUrl(media.getVideoObjectKey()));
        }
    }

    @Override
    public Result delete(long userid, long id) {
        Work work = getById(id);
        if(work == null || work.getUserId() != userid) return Result.fail("删除错误");
        workFeedService.invalidateCache(id);
        workDetailService.invalidate(id);
        lambdaUpdate().eq(Work::getId, id).eq(Work::getUserId, userid).set(Work::getStatus, 2).update();
        workFeedService.invalidateCache(id);
        workDetailService.invalidate(id);
        workFeedService.contentsChanged();
        return Result.ok("删除成功，该笔记放进回收站");
    }

    @Override
    public ScrollResult queryFeedOfFollow(long userId, LocalDateTime cursorTime, Long cursorId) {
        if ((cursorTime == null) != (cursorId == null)) throw new IllegalArgumentException("翻页位置不完整");
        int size = SystemConstants.MAX_PAGE_SIZE;
        List<Work> rows = baseMapper.selectFeedOfFollow(userId, cursorTime, cursorId, size + 1);
        ScrollResult result = new ScrollResult();
        result.setHasMore(rows.size() > size);
        List<Work> page = result.isHasMore() ? rows.subList(0, size) : rows;
        for (Work row : page) {
            row.setVideoUrl(storage.videoPlaybackUrl(row.getVideoObjectKey()));
        }
        result.setList(page);
        if (!page.isEmpty()) {
            Work last = page.get(page.size() - 1);
            result.setCursorTime(last.getPublishTime());
            result.setCursorId(last.getId());
        }
        return result;
    }

    @Override
    public List<Work> deletelist(long userId, Integer current, int maxPageSize) {
        Page<Work> page = query()
                .eq("user_id", userId)
                .eq("status", 2)
                .orderByDesc("update_time")
                .page(new Page<>(current, maxPageSize));
        fillListMedia(page.getRecords());
        return page.getRecords();
    }

    @Override
    public Result workDeleteForever(Long workId, long userId) {
        if(workId == null || workId <= 0){
            return Result.fail("作品编号不合法");
        }
        Work work = getById(workId);
        if(work == null){
            return Result.fail("作品不存在");
        }

        if(!Objects.equals(work.getUserId(), userId) || !Integer.valueOf(2).equals(work.getStatus())){
            return Result.fail("错误，请稍后重试");
        }

        //ToDO删除相关的缓存和Reids计数

        Boolean dbChanged = remove(
                Wrappers.<Work>lambdaQuery()
                        .eq(Work::getId, workId)
                        .eq(Work::getUserId, userId)
                        .eq(Work::getStatus, 2)
        );

        if(!dbChanged){
            throw new IllegalStateException("删除失败请稍后再试");
        }

        return Result.ok("作品已永久删除");
    }

    @Override
    public Result revive(Long workId, long userId) {
        if(workId == null || workId <= 0){
            return Result.fail("作品编号不合法");
        }

        Work work = getById(workId);
        if(work == null){
            return Result.fail("作品不存在");
        }

        if(!Objects.equals(work.getUserId(), userId) || !Integer.valueOf(2).equals(work.getStatus())){
            return Result.fail("错误，请稍后重试");
        }
        if (!lambdaUpdate().eq(Work::getId, workId).eq(Work::getUserId, userId)
                .eq(Work::getStatus, 2).set(Work::getStatus, 0).update()) {
            throw new IllegalStateException("错误,请稍后重试，或联系工作人员");
        };
        return Result.ok();
    }
}
