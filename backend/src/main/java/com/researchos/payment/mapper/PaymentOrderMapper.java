package com.researchos.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.researchos.payment.PaymentOrder;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PaymentOrderMapper extends BaseMapper<PaymentOrder> {
}
