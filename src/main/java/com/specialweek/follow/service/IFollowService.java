package com.specialweek.follow.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.specialweek.follow.domain.Follow;
import com.specialweek.follow.dto.FollowActionResponse;
import com.specialweek.follow.dto.RelationCounts;
import com.specialweek.follow.dto.RelationPageResponse;
import com.specialweek.follow.dto.RelationStatusResponse;
import com.specialweek.user.api.dto.UserDTO;

import java.util.List;

public interface IFollowService extends IService<Follow> {

    FollowActionResponse follow(long userId, long targetUserId);

    FollowActionResponse unfollow(long userId, long targetUserId);

    boolean isFollowed(long userId, long targetUserId);

    List<UserDTO> commonFollows(long userId, long targetUserId);

    RelationStatusResponse relationStatus(long userId, long otherUserId);

    RelationPageResponse following(long userId, int offset, int limit);

    RelationPageResponse followers(long userId, int offset, int limit);

    RelationCounts counts(long userId);
}
