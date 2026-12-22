package com.researchos.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.auth.EmailLoginCode;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EmailLoginCodeMapper extends BaseMapper<EmailLoginCode> {
}
