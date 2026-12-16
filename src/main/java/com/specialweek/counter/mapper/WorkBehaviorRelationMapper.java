package com.specialweek.counter.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface WorkBehaviorRelationMapper {
    int restoreFavorite(@Param("userId") long userId, @Param("workId") long workId);
    int insertFavoriteIfAbsent(@Param("userId") long userId, @Param("workId") long workId);
    int cancelFavorite(@Param("userId") long userId, @Param("workId") long workId);

    List<Long> selectFavoriteWorkIds(@Param("userId") long userId,
                                     @Param("offset") int offset,
                                     @Param("size") int size);
}
