package com.specialweek.comment;

import com.specialweek.comment.CommentModels.*;
import com.specialweek.common.web.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/comments/{type}/{objId}")
public class CommentController {
    private final CommentQueries queries;
    private final CommentService service;

    /**
     * 读取评论列表
     * @param type
     * @param objId
     * @param root
     * @param sort
     * @param cursor
     * @param score
     * @param jwt
     * @return
     */
    @GetMapping
    public Result list(@PathVariable Target type, @PathVariable long objId,
                       @RequestParam(defaultValue = "0") long root,
                       @RequestParam(defaultValue = "HOT") Sort sort,
                       @RequestParam(required = false) Long cursor,
                       @RequestParam(required = false) Long score,
                       @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(queries.page(type, objId, root, sort, cursor, score, jwt == null ? null : Long.valueOf(jwt.getSubject())));
    }

    /**
     * 发表评论或回复
     * @param type
     * @param objId
     * @param draft
     * @param jwt
     * @return
     */
    @PostMapping
    public Result post(@PathVariable Target type, @PathVariable long objId,
                       @RequestBody Draft draft,
                       @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(service.post(type, objId, Long.parseLong(jwt.getSubject()), draft));
    }

    /**
     * 删除自己的评论
     * @param type
     * @param objId
     * @param id
     * @param jwt
     * @return
     */
    @DeleteMapping("/{id}")
    public Result remove(@PathVariable Target type, @PathVariable long objId,
                       @PathVariable long id,
                       @AuthenticationPrincipal Jwt jwt) {
        service.remove(type, objId, Long.parseLong(jwt.getSubject()), id);
        return Result.ok();
    }

    /**
     * 设置评论置顶
     * @param type
     * @param objId
     * @param id
     * @param enabled
     * @param jwt
     * @return
     */
    @PutMapping("/{id}/pin")
    public Result pin(@PathVariable Target type, @PathVariable long objId,
                       @PathVariable long id,
                       @RequestParam boolean enabled,
                       @AuthenticationPrincipal Jwt jwt) {
        service.pin(type, objId, Long.parseLong(jwt.getSubject()), id, enabled);
        return Result.ok();
    }

    /**
     * 设置评论点赞
     * @param type
     * @param objId
     * @param id
     * @param enabled
     * @param jwt
     * @return
     */
    @PutMapping("/{id}/like")
    public Result like(@PathVariable Target type, @PathVariable long objId,
                       @PathVariable long id,
                       @RequestParam boolean enabled,
                       @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(service.like(type, objId, Long.parseLong(jwt.getSubject()), id, enabled));
    }
}
