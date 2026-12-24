package com.researchos.settings.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.settings.UserStartupPreference;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户启动偏好 Mapper。查询显式带 deleted = 0。
 */
@Mapper
public interface UserStartupPreferenceMapper extends BaseMapper<UserStartupPreference> {
}
