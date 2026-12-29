

package com.lotus.bixi.upms.service;

import com.lotus.bixi.common.core.util.R;

/**
 * @author 唐磊
 * @date 2025-01-01
 */
public interface SysMobileService {

    /**
     * 发送手机验证码
     *
     * <p>
     * 匿名入口，除号码级冷却外还受来源 IP 与租户全局窗口限流约束。
     * </p>
     *
     * @param mobile   手机号
     * @param clientIp 调用方 IP，由 Web 入口解析后传入，用于 IP 维度限流
     * @return code
     */
    R<Boolean> sendSmsCode(String mobile, String clientIp);

}
