-- Zotero 集成收尾修正：外部资源映射按用户隔离（唯一键加入 user_id）
-- 背景：映射全局唯一时，不同用户导入同一条目会命中他人的映射并被跳过，只关联到他人的论文，
-- 文件属于他人项目、批注按 user_id 隔离不可见，导致新用户无法阅读；按用户隔离后各用户导入
-- 各自创建论文、文件与批注，符合 user_id / project_id 数据隔离约束，同用户跨项目导入仍幂等共享。

ALTER TABLE biz_external_resource_mapping
    DROP INDEX uk_external_mapping,
    ADD UNIQUE KEY uk_external_mapping (user_id, provider, external_library_type, external_library_id, external_key, internal_type, deleted);
