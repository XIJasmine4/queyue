package com.specialweek.follow.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.specialweek.follow.domain.Follow;
import com.specialweek.follow.dto.FollowActionResponse;
import com.specialweek.follow.dto.RelationCounts;
import com.specialweek.follow.dto.RelationPageResponse;
import com.specialweek.follow.dto.RelationStatusResponse;
import com.specialweek.follow.dto.RelationUserResponse;
import com.specialweek.follow.mapper.FollowMapper;
import com.specialweek.follow.service.FollowStateService;
import com.specialweek.follow.service.IFollowService;
import com.specialweek.follow.service.RelationCacheService;
import com.specialweek.follow.service.RelationCounterService;
import com.specialweek.user.api.dto.UserDTO;
import com.specialweek.user.domain.User;
import com.specialweek.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class FollowServiceImpl
        extends ServiceImpl<FollowMapper, Follow>
        implements IFollowService {

    private final UserMapper userMapper;
    private final FollowStateService followStateService;
    private final RelationCacheService relationCacheService;
    private final RelationCounterService relationCounterService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FollowActionResponse follow(long userId, long targetUserId) {
        requireExistingTarget(userId, targetUserId);
        int inserted = baseMapper.insertIgnore(userId, targetUserId);
        if (inserted == 1) {
            afterCommit(userId, targetUserId, true);
        }
        return new FollowActionResponse(targetUserId, true, inserted == 1);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FollowActionResponse unfollow(long userId, long targetUserId) {
        requireExistingTarget(userId, targetUserId);
        int deleted = baseMapper.deleteRelation(userId, targetUserId);
        if (deleted == 1) {
            afterCommit(userId, targetUserId, false);
        }
        return new FollowActionResponse(targetUserId, false, deleted == 1);
    }

    @Override
    public boolean isFollowed(long userId, long targetUserId) {
        return followStateService.isFollowed(userId, targetUserId);
    }

    @Override
    public List<UserDTO> commonFollows(long userId, long targetUserId) {
        requireTargetOnly(targetUserId);
        return baseMapper.selectCommonFollows(userId, targetUserId);
    }

    /**
     * 获取关系状态
     * @param userId
     * @param otherUserId
     * @return
     */
    @Override
    public RelationStatusResponse relationStatus(long userId, long otherUserId) {
        requireTargetOnly(otherUserId);
        boolean following = userId != otherUserId
                && followStateService.isFollowed(userId, otherUserId);
        boolean followedBy = userId != otherUserId
                && followStateService.isFollowed(otherUserId, userId);
        return new RelationStatusResponse(
                userId, otherUserId,
                following, followedBy, following && followedBy);
    }

    /**
     * 关注列表
     * @param userId
     * @param offset
     * @param limit
     * @return
     */
    @Override
    public RelationPageResponse following(long userId, int offset, int limit) {
        requireTargetOnly(userId);
        return page(relationCacheService.following(userId, offset, limit + 1),
                offset, limit);
    }

    /**
     * 粉丝列表
     * @param userId
     * @param offset
     * @param limit
     * @return
     */
    @Override
    public RelationPageResponse followers(long userId, int offset, int limit) {
        requireTargetOnly(userId);
        return page(relationCacheService.followers(userId, offset, limit + 1),
                offset, limit);
    }

    @Override
    public RelationCounts counts(long userId) {
        requireTargetOnly(userId);
        return relationCounterService.get(userId);
    }

    /**
     * 获取用户信息打包返回
     * @param rawIds
     * @param offset
     * @param limit
     * @return
     */
    private RelationPageResponse page(List<Long> rawIds, int offset, int limit) {
        boolean hasMore = rawIds.size() > limit;
        List<Long> ids = hasMore
                ? new ArrayList<>(rawIds.subList(0, limit))
                : rawIds;
        if (ids.isEmpty()) {
            return new RelationPageResponse(List.of(), offset, limit, false);
        }

        List<User> users = userMapper.selectBatchIds(ids);
        Map<Long, User> byId = new LinkedHashMap<>();
        for (User user : users) {
            byId.put(user.getId(), user);
        }
        //主要是获取用户的头像，昵称，头像和个人简介
        List<RelationUserResponse> items = new ArrayList<>(ids.size());
        for (Long id : ids) {
            User user = byId.get(id);
            if (user != null) {
                items.add(new RelationUserResponse(
                        user.getId(), user.getNickName(),
                        user.getAvatar(), user.getBio()));
            }
        }
        return new RelationPageResponse(items, offset, limit, hasMore);
    }

    /**
     * 更新关系，计数缓存
     * @param userId
     * @param targetUserId
     * @param following
     */
    private void afterCommit(long userId,
                             long targetUserId,
                             boolean following) {
        Runnable task = () -> {
            long now = System.currentTimeMillis();
            relationCacheService.onRelationChanged(
                    userId, targetUserId, following, now);
            int delta = following ? 1 : -1;
            try {
                relationCounterService.incrementFollowee(userId, delta);
                relationCounterService.incrementFans(targetUserId, delta);
            } catch (RuntimeException e) {
                // MySQL 已提交，不能向调用者伪装成关注失败。
                // 计数下次读取会由缺失检测或 300 秒抽样校验修复。
                log.warn("关系计数增量更新失败，等待读取自愈: from={}, to={}",
                        userId, targetUserId, e);
            }
        };

        //我们把这个aftercommit放在了事务当中，然后这是说，当这个事务提交后在执行这个task任务。
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            task.run();
                        }
                    });
        } else {
            task.run();
        }
    }

    private void requireExistingTarget(long userId, long targetUserId) {
        if (userId == targetUserId) {
            throw new IllegalArgumentException("不能关注自己");
        }
        requireTargetOnly(targetUserId);
    }

    private void requireTargetOnly(long targetUserId) {
        if (targetUserId <= 0 || userMapper.selectById(targetUserId) == null) {
            throw new IllegalArgumentException("用户不存在");
        }
    }
}
