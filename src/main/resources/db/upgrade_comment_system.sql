-- 上一版评论表升级。请先停掉使用这套表的服务，整份脚本在同一连接中执行，遇错停止。
-- 完成后保留三张 v1_backup 表。新建库直接执行 add_comment_system.sql。
CREATE TABLE IF NOT EXISTS tb_comment_subject_v2 (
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

CREATE TABLE IF NOT EXISTS tb_comment_index_v2 (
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
    FOREIGN KEY (obj_type,obj_id) REFERENCES tb_comment_subject_v2(obj_type,obj_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_comment_content_v2 (
    index_id BIGINT PRIMARY KEY,
    content VARCHAR(255) NOT NULL,
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    FOREIGN KEY (index_id) REFERENCES tb_comment_index_v2(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;


INSERT INTO tb_comment_subject_v2(id,obj_id,obj_type,user_id,`count`,root_count,deleted,create_time)
SELECT s.id,s.obj_id,s.obj_type,COALESCE(w.user_id,sh.owner_user_id,p.created_by,0),
       s.comment_count,s.root_count,(w.id IS NULL AND p.id IS NULL),
       COALESCE((SELECT MIN(i.create_time) FROM tb_comment_index i WHERE i.subject_id=s.id),CURRENT_TIMESTAMP(6))
FROM tb_comment_subject s
LEFT JOIN tb_work w ON BINARY s.obj_type=BINARY w.work_type AND s.obj_id=w.id
LEFT JOIN tb_product p ON s.obj_type='PRODUCT' AND s.obj_id=p.id
LEFT JOIN tb_shop sh ON p.shop_id=sh.id
WHERE NOT EXISTS (SELECT 1 FROM tb_comment_subject_v2 existing WHERE existing.id=s.id);

INSERT INTO tb_comment_index_v2(id,obj_id,obj_type,user_id,root,parent,like_count,deleted,auth,create_time,update_time,request_id)
SELECT i.id,s.obj_id,s.obj_type,i.user_id,i.root_id,i.parent_id,i.like_count,i.deleted,
       IF(i.id=s.pinned_id AND i.deleted=0,1,0) +
       IF(i.root_id=0 AND EXISTS(SELECT 1 FROM tb_comment_index r WHERE r.subject_id=s.id
          AND r.root_id=i.id AND r.user_id=n.user_id AND r.deleted=0),4,0),
       i.create_time,i.create_time,i.request_id
FROM tb_comment_index i JOIN tb_comment_subject s ON s.id=i.subject_id JOIN tb_comment_subject_v2 n ON n.id=s.id
WHERE NOT EXISTS (SELECT 1 FROM tb_comment_index_v2 existing WHERE existing.id=i.id);

INSERT INTO tb_comment_content_v2(index_id,content,create_time,update_time)
SELECT c.comment_id,c.content,i.create_time,i.create_time FROM tb_comment_content c JOIN tb_comment_index i ON i.id=c.comment_id
WHERE NOT EXISTS (SELECT 1 FROM tb_comment_content_v2 existing WHERE existing.index_id=c.comment_id);

SET @ddl = (SELECT CONCAT('ALTER TABLE tb_comment_subject_v2 AUTO_INCREMENT=',COALESCE(AUTO_INCREMENT,1))
            FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_comment_subject');
PREPARE preserve_id FROM @ddl;
EXECUTE preserve_id;
DEALLOCATE PREPARE preserve_id;

SET @ddl = (SELECT CONCAT('ALTER TABLE tb_comment_index_v2 AUTO_INCREMENT=',COALESCE(AUTO_INCREMENT,1))
            FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_comment_index');
PREPARE preserve_id FROM @ddl;
EXECUTE preserve_id;
DEALLOCATE PREPARE preserve_id;

-- Redis 里的作者点赞交给现有事件任务补上，保留原评论编号和 Bitmap。
INSERT INTO tb_comment_outbox(subject_id,obj_type,obj_id,root_id,comment_id,event_type)
SELECT s.id,i.obj_type,i.obj_id,i.root,i.id,'AUTHOR_SYNC' FROM tb_comment_index_v2 i
JOIN tb_comment_subject_v2 s ON s.obj_id=i.obj_id AND s.obj_type=i.obj_type WHERE i.deleted=0 AND s.deleted=0
AND NOT EXISTS (SELECT 1 FROM tb_comment_outbox e WHERE e.comment_id=i.id AND e.event_type='AUTHOR_SYNC');

RENAME TABLE tb_comment_content TO tb_comment_content_v1_backup,
             tb_comment_index TO tb_comment_index_v1_backup,
             tb_comment_subject TO tb_comment_subject_v1_backup,
             tb_comment_subject_v2 TO tb_comment_subject,
             tb_comment_index_v2 TO tb_comment_index,
             tb_comment_content_v2 TO tb_comment_content;
