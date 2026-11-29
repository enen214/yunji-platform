-- 攻略自由排版：草稿区与发布通道分离（方案 §1.4 saveDraft / publish）
--
-- 背景：V29 之后编辑器只有一条通道，「保存」即覆盖线上 guide_layout，
-- 编辑过程中的半成品会被读者看到。方案要求 saveDraft 与 publish 分开：
-- 草稿写 guide_layout_draft，publish 才提升为正式栏位并重建正文/指纹/载体。
--
-- 兼容：不改任何既有列。没有草稿时一切行为与 V29 相同。

ALTER TABLE article_version
  ADD COLUMN guide_layout_draft JSON NULL COMMENT '攻略排版草稿（未发布）',
  ADD COLUMN guide_layout_draft_at DATETIME NULL COMMENT '草稿最后保存时间';

-- 草稿与正文同表同版本行，靠 lock_version 乐观锁串行化，不建新表。
