package com.researchos.user.mapper;

import com.researchos.user.SysUser;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户表 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {
}
