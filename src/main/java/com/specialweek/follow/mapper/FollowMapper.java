package com.specialweek.follow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.specialweek.follow.domain.Follow;
import com.specialweek.follow.model.FollowRelationRow;
import com.specialweek.user.api.dto.UserDTO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface FollowMapper extends BaseMapper<Follow> {

    int insertIgnore(@Param("userId") long userId,
                     @Param("followUserId") long followUserId);

    int deleteRelation(@Param("userId") long userId,
                       @Param("followUserId") long followUserId);

    Boolean isFollowing(@Param("userId") long userId,
                        @Param("targetUserId") long targetUserId);

    List<Long> selectFollowedUserIds(@Param("userId") long userId,
                                     @Param("ids") List<Long> ids);

    List<UserDTO> selectCommonFollows(@Param("userId") long userId,
                                      @Param("targetUserId") long targetUserId);

    List<FollowRelationRow> selectFollowingRows(@Param("userId") long userId,
                                                @Param("limit") int limit,
                                                @Param("offset") int offset);

    List<FollowRelationRow> selectFollowerRows(@Param("userId") long userId,
                                               @Param("limit") int limit,
                                               @Param("offset") int offset);

    long countFollowing(@Param("userId") long userId);

    long countFollowers(@Param("userId") long userId);
}
