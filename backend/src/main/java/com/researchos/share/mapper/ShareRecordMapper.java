package com.researchos.share.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.share.ShareRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * 定向分享 Mapper。查询条件由业务层显式拼接 deleted = 0。
 */
@Mapper
public interface ShareRecordMapper extends BaseMapper<ShareRecord> {
}
