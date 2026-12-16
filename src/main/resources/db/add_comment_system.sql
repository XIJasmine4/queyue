CREATE TABLE IF NOT EXISTS tb_comment_subject (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    obj_id BIGINT NOT NULL,
    obj_type VARCHAR(16) NOT NULL,
    user_id BIGINT NOT NULL COMMENT '作品作者或商品店主',
    `count` INT NOT NULL DEFAULT 0 COMMENT '可见评论数',
    root_count INT NOT NULL DEFAULT 0 COMMENT '保留的楼层数',
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uk_comment_target (obj_type,obj_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_comment_index (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    obj_id BIGINT NOT NULL,
    obj_type VARCHAR(16) NOT NULL,
    user_id BIGINT NOT NULL,
    root BIGINT NOT NULL DEFAULT 0,
    parent BIGINT NOT NULL DEFAULT 0,
    like_count BIGINT NOT NULL DEFAULT 0,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    auth TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '1置顶 2作者赞过 4作者回复过',
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    request_id CHAR(36) NOT NULL COMMENT '重复发送时复用',
    UNIQUE KEY uk_comment_request (obj_type,obj_id,user_id,request_id),
    KEY idx_comment_new (obj_type,obj_id,root,create_time,id),
    KEY idx_comment_hot (obj_type,obj_id,root,like_count,id),
    KEY idx_comment_author (obj_type,obj_id,root,user_id,deleted),
    FOREIGN KEY (obj_type,obj_id) REFERENCES tb_comment_subject(obj_type,obj_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_comment_content (
    index_id BIGINT PRIMARY KEY,
    content VARCHAR(255) NOT NULL,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    FOREIGN KEY (index_id) REFERENCES tb_comment_index(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_comment_outbox (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    subject_id BIGINT NOT NULL,
    obj_type VARCHAR(16) NOT NULL,
    obj_id BIGINT NOT NULL,
    root_id BIGINT NOT NULL,
    comment_id BIGINT NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
