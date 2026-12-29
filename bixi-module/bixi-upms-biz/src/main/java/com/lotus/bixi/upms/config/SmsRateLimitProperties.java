package com.lotus.bixi.upms.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 匿名短信发送的限流阈值。
 *
 * <p>
 * 除按手机号 60 秒一次的既有约束外，anon 短信接口还受两个窗口计数保护：
 * </p>
 * <ul>
 * <li>来源 IP：默认 10 次 / 10 分钟，阻断单机批量刷号；</li>
 * <li>租户全局：默认 300 次 / 10 分钟，兜住短信成本与供应商配额。</li>
 * </ul>
 *
 * <p>
 * 默认值刻意保守：正常用户一次登录只发一条，10 分钟 10 条足够重试；全局 300 条对应
 * 单租户每 10 分钟的量级上限。生产环境请按真实流量调整，不要为了“少打扰”调大。
 * </p>
 *
 * <p>
 * {@code honorForwardedFor} 默认为 {@code false}：只有确认部署在可信反向代理/网关之后，
 * 且代理会把真实客户端地址追加到 {@code X-Forwarded-For} 末尾时才可打开；否则调用方
 * 可以自带请求头伪造来源 IP，IP 维度限流会失效。未打开时，若 TCP 对端是回环/私网
 * 地址（说明请求来自网关或反代），IP 维度自动跳过，只保留租户全局维度，避免整片
 * 用户共用同一个 IP 桶。
 * </p>
 */
@Data
@ConfigurationProperties(prefix = "bixi.sms.rate-limit")
public class SmsRateLimitProperties {

    /** 单个来源 IP 在窗口内允许的发送次数。 */
    private int ipMaxPerWindow = 10;

    /** 来源 IP 计数窗口长度（秒）。 */
    private long ipWindowSeconds = 600;

    /** 单个租户在窗口内允许的发送次数。 */
    private int globalMaxPerWindow = 300;

    /** 租户全局计数窗口长度（秒）。 */
    private long globalWindowSeconds = 600;

    /** 是否信任 {@code X-Forwarded-For} 的最后一跳作为客户端 IP。 */
    private boolean honorForwardedFor = false;

}
