package com.specialweek.work.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.specialweek.user.api.dto.UserDTO;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 * 
 * </p>
 *
 * @author specialweek
 * @since 2026-08-15
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_work")
public class Work implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;

    @TableField(exist = false) private String icon;
    @TableField(exist = false) private String name;
    @TableField(exist = false) private Boolean isLike;
    @TableField(exist = false) private String contentText;
    @TableField(exist = false) private String contentUrl;
    @TableField(exist = false) private List<UserDTO> likes;
    @TableField(exist = false) private Boolean followed;
    @TableField(exist = false) private Boolean faved;

    private Integer favorites;
    private String title;
    private String description;
    private WorkType workType;
    @TableField(exist = false) private String images;
    private String coverUrl;
    @TableField(exist = false) private String videoUrl;
    @JsonIgnore
    @TableField(exist = false) private String videoObjectKey;
    @TableField(exist = false) private String contentObjectKey;
    private Integer liked;
    private Integer comments;
    private Integer status;
    private Long version;
    private LocalDateTime publishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
