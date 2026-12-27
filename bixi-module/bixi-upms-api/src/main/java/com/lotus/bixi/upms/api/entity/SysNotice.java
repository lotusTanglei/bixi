package com.lotus.bixi.upms.api.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lotus.bixi.common.mybatis.base.BaseEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 消息通知表
 *
 * @author bixi
 * @date 2025-01-01
 */
@Data
@TableName("sys_notice")
@EqualsAndHashCode(callSuper = true)
@Schema(description = "消息通知表")
public class SysNotice extends BaseEntity<SysNotice> {

    private static final long serialVersionUID = 1L;

    /**
     * 标题
     */
    @Schema(description = "标题")
    private String title;

    /**
     * 内容
     */
    @Schema(description = "内容")
    private String content;

    /**
     * 消息类型（0通知 1公告 2私信）
     */
    @Schema(description = "消息类型（0通知 1公告 2私信）")
    private String type;

    /**
     * 发送人ID
     */
    @Schema(description = "发送人ID")
    private Long senderId;

    /**
     * 优先级（0普通 1重要 2紧急）
     */
    @Schema(description = "优先级（0普通 1重要 2紧急）")
    private String priority;

    /**
     * Recipient delivery channel. Existing rows default to IN_APP/SSE.
     */
    @Schema(description = "投递渠道（IN_APP、EMAIL、SMS、WECHAT、WEBHOOK）")
    private String deliveryChannel;

    /**
     * Stable source event id for notices created from a trusted MQ message.
     * Null for manually created notices. Unique together with tenant_id.
     */
    @Schema(description = "源事件稳定幂等键")
    private String sourceEventId;
}
