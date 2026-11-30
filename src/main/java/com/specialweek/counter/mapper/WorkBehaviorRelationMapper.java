package com.specialweek.counter.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface WorkBehaviorRelationMapper {
    int restoreLike(@Param("userId") long userId, @Param("workId") long workId);
    int insertLikeIfAbsent(@Param("userId") long userId, @Param("workId") long workId);
    int cancelLike(@Param("userId") long userId, @Param("workId") long workId);
    int restoreFavorite(@Param("userId") long userId, @Param("workId") long workId);
    int insertFavoriteIfAbsent(@Param("userId") long userId, @Param("workId") long workId);
    int cancelFavorite(@Param("userId") long userId, @Param("workId") long workId);

    List<Long> selectLikedWorkIds(@Param("userId") long userId,
                                  @Param("offset") int offset,
                                  @Param("size") int size);
    List<Long> selectFavoriteWorkIds(@Param("userId") long userId,
                                     @Param("offset") int offset,
                                     @Param("size") int size);
}
