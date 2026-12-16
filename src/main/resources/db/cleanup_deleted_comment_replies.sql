-- 用过旧删除规则的库，在停掉评论写入后执行。只处理楼主已删除、楼下还有回复的楼。
CREATE TEMPORARY TABLE deleted_comment_floors (
    subject_id BIGINT NOT NULL,
    root_id BIGINT PRIMARY KEY,
    replies INT NOT NULL
);

START TRANSACTION;
INSERT INTO deleted_comment_floors(subject_id, root_id, replies)
SELECT s.id, f.id, COUNT(*)
FROM tb_comment_subject s
JOIN tb_comment_index f ON f.obj_type=s.obj_type AND f.obj_id=s.obj_id
JOIN tb_comment_index r ON r.obj_type=f.obj_type AND r.obj_id=f.obj_id AND r.root=f.id
WHERE f.root=0 AND f.deleted=1 AND r.deleted=0
GROUP BY s.id, f.id;

UPDATE tb_comment_index r JOIN deleted_comment_floors f ON r.root=f.root_id
SET r.deleted=1, r.auth=0 WHERE r.deleted=0;

UPDATE tb_comment_subject s JOIN (
    SELECT subject_id, SUM(replies) AS replies, COUNT(*) AS floors
    FROM deleted_comment_floors GROUP BY subject_id
) d ON s.id=d.subject_id
SET s.`count`=s.`count`-d.replies, s.root_count=s.root_count-d.floors,
    s.update_time=GREATEST(CURRENT_TIMESTAMP(6), s.update_time + INTERVAL 1 MICROSECOND);

UPDATE tb_work w JOIN tb_comment_subject s ON w.id=s.obj_id AND BINARY w.work_type=BINARY s.obj_type
JOIN deleted_comment_floors f ON f.subject_id=s.id SET w.comments=s.`count`;

INSERT INTO tb_comment_outbox(subject_id,obj_type,obj_id,root_id,comment_id,event_type)
SELECT s.id,s.obj_type,s.obj_id,0,f.root_id,'DELETED'
FROM deleted_comment_floors f JOIN tb_comment_subject s ON s.id=f.subject_id;
COMMIT;
DROP TEMPORARY TABLE deleted_comment_floors;
