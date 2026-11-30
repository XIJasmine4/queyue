-- 已有作品库执行一次。已有公开作品沿用原有状态。
ALTER TABLE tb_work
    ADD COLUMN review_token CHAR(36) DEFAULT NULL COMMENT '本次送审编号',
    MODIFY COLUMN status TINYINT NOT NULL DEFAULT 0 COMMENT '0=草稿 1=已公开 2=回收站 3=待审核 4=未通过';
