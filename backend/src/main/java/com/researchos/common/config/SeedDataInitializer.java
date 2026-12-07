package com.researchos.common.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * dev/test 演示数据初始化：仅在 sys_user 为空时执行，重复启动不会重复插入。
 * 密码使用 BCrypt 现场生成，不把散列写死在 SQL 里；生产 profile 不加载本类。
 */
@Component
@Profile({"dev", "test"})
public class SeedDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SeedDataInitializer.class);

    private final JdbcTemplate jdbcTemplate;

    public SeedDataInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        Long userCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_user WHERE deleted = 0", Long.class);
        if (userCount != null && userCount > 0) {
            // 已有库升级：补齐演示账号的导师认证，便于直接体验科研小组
            jdbcTemplate.update("UPDATE sys_user SET mentor_verified = 1 "
                    + "WHERE email = ? AND mentor_verified = 0 AND deleted = 0", "demo@research.local");
            return;
        }
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        insertUser("admin@research.local", encoder.encode("Admin@123456"), "系统管理员", "ADMIN");
        Long demoUserId = insertUser("demo@research.local", encoder.encode("Demo@123456"), "演示用户", "USER");
        // 演示账号预置导师认证与科研档案，便于直接体验科研小组与个人主页
        jdbcTemplate.update("UPDATE sys_user SET mentor_verified = 1, research_field = ?, "
                        + "research_interests = ?, bio = ?, profile_public = 1 WHERE id = ?",
                "人工智能", "大模型应用,知识图谱,科研知识管理",
                "演示账号：关注 AI 科研工作流与知识图谱构建。", demoUserId);
        jdbcTemplate.update(
                "INSERT INTO biz_project (user_id, name, description, research_field, status) VALUES (?, ?, ?, ?, ?)",
                demoUserId, "演示项目：AI 科研助手", "用于本地联调与演示的示例项目", "人工智能", "ACTIVE");
        log.info("演示数据已初始化：admin@research.local / Admin@123456，demo@research.local / Demo@123456");
    }

    private Long insertUser(String email, String passwordHash, String displayName, String roleCode) {
        jdbcTemplate.update(
                "INSERT INTO sys_user (email, password_hash, display_name, role_code, status) VALUES (?, ?, ?, ?, ?)",
                email, passwordHash, displayName, roleCode, "ACTIVE");
        return jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE email = ?", Long.class, email);
    }
}
