-- V29 攻略自由排版地基（落地版方案 P0）
-- 目标：GUIDE 正文从「一张长图」升级为结构化自由排版；BASIC/NOTICE 不动，存量长图按 carrier_type 保留只读。

-- 1) article_version 新增结构化正文与两个指纹列
--    guide_layout 存 guide-layout/1 文档；两个 digest 供后续 P3 校验/发布比对使用
ALTER TABLE article_version
  ADD COLUMN guide_layout json NULL COMMENT '攻略自由排版文档，schema=guide-layout/1；非 FREE_LAYOUT 为 NULL',
  ADD COLUMN content_digest varchar(64) NULL COMMENT '内容指纹 SHA256(canon(guide_layout))，排除视图态/运行时字段',
  ADD COLUMN governance_digest varchar(64) NULL COMMENT '治理指纹 SHA256(canon(治理相关字段))';

-- 2) renderer 允许值放开 FREE_LAYOUT
--    原 CHECK 仅允许 TEXT/NOTICE/LONG_IMAGE，需先删后建
ALTER TABLE content_type_definition DROP CHECK content_type_definition_chk_1;
ALTER TABLE content_type_definition
  ADD CONSTRAINT content_type_definition_chk_1
  CHECK (renderer IN ('TEXT','NOTICE','LONG_IMAGE','FREE_LAYOUT'));

-- 3) carrier_type 允许值放开 FREE_LAYOUT（article 与 article_version 各一条 CHECK）
ALTER TABLE article DROP CHECK chk_article_carrier;
ALTER TABLE article
  ADD CONSTRAINT chk_article_carrier
  CHECK (carrier_type IN ('TEXT_IMAGE','LONG_IMAGE','FILE','FREE_LAYOUT'));
ALTER TABLE article_version DROP CHECK chk_version_carrier;
ALTER TABLE article_version
  ADD CONSTRAINT chk_version_carrier
  CHECK (carrier_type IN ('TEXT_IMAGE','LONG_IMAGE','FILE','FREE_LAYOUT'));

-- 4) 攻略改用 FREE_LAYOUT：要求正文，不要求长图与原文
--    这是「以后新建的攻略走自由排版」的开关；存量文章按 article_version.carrier_type=LONG_IMAGE 继续以长图渲染
UPDATE content_type_definition
   SET renderer='FREE_LAYOUT', require_body=1, require_image=0, require_original=0
 WHERE code='GUIDE';
