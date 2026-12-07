package com.researchos.project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.project.Project;
import org.apache.ibatis.annotations.Mapper;

/**
 * 项目表 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface ProjectMapper extends BaseMapper<Project> {
}
