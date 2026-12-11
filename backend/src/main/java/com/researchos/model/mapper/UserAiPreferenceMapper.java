package com.researchos.model.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.model.UserAiPreference;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户 AI 偏好 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface UserAiPreferenceMapper extends BaseMapper<UserAiPreference> {
}
