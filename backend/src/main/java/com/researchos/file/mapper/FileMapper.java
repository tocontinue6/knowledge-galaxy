package com.researchos.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.file.StoredFile;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文件表 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface FileMapper extends BaseMapper<StoredFile> {
}
