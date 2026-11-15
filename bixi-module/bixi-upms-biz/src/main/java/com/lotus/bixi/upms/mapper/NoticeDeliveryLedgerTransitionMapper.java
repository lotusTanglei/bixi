package com.lotus.bixi.upms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotus.bixi.upms.api.entity.NoticeDeliveryLedgerTransition;
import org.apache.ibatis.annotations.Mapper;

/** Append-only transition history for the notice delivery ledger. */
@Mapper
public interface NoticeDeliveryLedgerTransitionMapper extends BaseMapper<NoticeDeliveryLedgerTransition> {
}
