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
import com.specialweek.user.domain.User;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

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

    /**
     * 批量填充图文内容
     * @param works
     */
    @Override
    public void fillImageText(List<Work> works) {
        if (works.isEmpty()) return;
        var byId = works.stream().collect(java.util.stream.Collectors.toMap(Work::getId, work -> work));
        for (Work text : baseMapper.selectImageTexts(List.copyOf(byId.keySet()))) {
            byId.get(text.getId()).setImages(text.getImages()).setContentObjectKey(text.getContentObjectKey());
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
    public ScrollResult queryFeedOfFollow(long userId, long lastIdMillis, int offset) {
        LocalDateTime maxTime = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(lastIdMillis), ZoneId.systemDefault());
        List<Work> records = baseMapper.selectFeedOfFollow(
                userId, maxTime, Math.max(0, offset), SystemConstants.MAX_PAGE_SIZE);

        ScrollResult result = new ScrollResult();
        if (records == null || records.isEmpty()) {
            result.setList(List.of());
            return result;
        }

        Work last = records.get(records.size() - 1);
        long minTime = last.getPublishTime() == null
                ? lastIdMillis
                : last.getPublishTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        int sameCount = 1;
        for (int i = records.size() - 2; i >= 0; i--) {
            Work b = records.get(i);
            if (b.getPublishTime() != null && b.getPublishTime().equals(last.getPublishTime())) {
                sameCount++;
            } else {
                break;
            }
        }
        result.setList(records);
        result.setMinTime(minTime);
        result.setOffset(sameCount);
        return result;
    }

    @Override
    public List<Work> deletelist(long userId, Integer current, int maxPageSize) {
        Page<Work> page = query()
                .eq("user_id", userId)
                .eq("status", 2)
                .orderByDesc("update_time")
                .page(new Page<>(current, maxPageSize));
        fillImageText(page.getRecords());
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
