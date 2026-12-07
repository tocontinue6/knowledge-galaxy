package com.researchos.system.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/**
 * 启动自检用的探针 Mapper：验证 DataSource、MyBatis-Plus starter 与迁移脚本均已生效。
 */
@Mapper
public interface ProbeMapper {

    @Select("SELECT COUNT(*) FROM biz_task WHERE deleted = 0")
    long countTasks();

    @Select("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()")
    long countTables();
}
