package com.researchos.model.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.model.ModelCatalog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 平台模型目录 Mapper：查询显式带 deleted = 0。
 */
@Mapper
public interface ModelCatalogMapper extends BaseMapper<ModelCatalog> {
}
