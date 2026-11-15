package com.lotus.bixi.upms.api.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** Immutable audit evidence for one durable notification state transition. */
@Data
@TableName("sys_notice_delivery_ledger_transition")
public class NoticeDeliveryLedgerTransition {

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;
    private Long tenantId;
    private String eventId;
    private String fromState;
    private String toState;
    private Integer attemptCount;
    private Long actorId;
    private String reason;
    private LocalDateTime createdAt;
}
