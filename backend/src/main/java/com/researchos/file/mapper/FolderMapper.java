package com.researchos.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.file.FileFolder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文件夹表 Mapper。
 */
@Mapper
public interface FolderMapper extends BaseMapper<FileFolder> {
}
