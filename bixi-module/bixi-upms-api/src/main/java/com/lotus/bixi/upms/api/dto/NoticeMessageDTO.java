package com.lotus.bixi.upms.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 通知消息传输对象（用于 MQ 传输）
 *
 * @author bixi
 */
@Data
@Schema(description = "通知消息传输对象")
public class NoticeMessageDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "通知标题")
    private String title;

    @Schema(description = "通知内容（支持HTML）")
    private String content;

    @Schema(description = "发送人ID（系统发送可为空或填-1）")
    private Long senderId;

    @Schema(description = "消息类型（0通知 1公告 2私信）")
    private String type;

    @Schema(description = "通知ID（已有通知ID）")
    private Long noticeId;

    /**
     * Stable event key for system-originated notices that are created by the
     * consumer. Required when noticeId is absent so retries and fan-out copies
     * converge on one sys_notice row.
     */
    @Schema(description = "源事件稳定幂等键（noticeId 为空时必填）")
    private String sourceEventId;

    @Schema(description = "租户ID")
    private Long tenantId;

    /**
     * External delivery channel. Missing values preserve the in-app SSE path.
     */
    @Schema(description = "投递渠道（IN_APP、EMAIL、SMS、WECHAT、WEBHOOK）")
    private String deliveryChannel;

    @Schema(description = "通告对象类型（0全体成员 1部门 2角色 3指定用户）")
    private String targetType;

    @Schema(description = "通告对象ID（逗号分隔）")
    private String targetIds;

    /** Optional A3 reconciliation target; absent means notify all recipients. */
    private Long recipientId;

    /** Optional stable A2/A3 event identity used by controlled retries. */
    private String eventId;

}
