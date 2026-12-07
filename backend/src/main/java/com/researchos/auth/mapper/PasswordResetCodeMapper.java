package com.researchos.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.auth.PasswordResetCode;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PasswordResetCodeMapper extends BaseMapper<PasswordResetCode> {
}
