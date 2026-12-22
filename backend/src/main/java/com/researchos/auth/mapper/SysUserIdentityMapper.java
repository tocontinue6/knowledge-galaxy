package com.researchos.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.auth.SysUserIdentity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 登录身份映射 Mapper。软删除统一写 deleted = 本行 id，查询显式过滤 deleted = 0。
 */
@Mapper
public interface SysUserIdentityMapper extends BaseMapper<SysUserIdentity> {
}
