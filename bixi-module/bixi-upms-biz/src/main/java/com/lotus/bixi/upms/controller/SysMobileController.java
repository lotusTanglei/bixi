package com.lotus.bixi.upms.controller;

import com.lotus.bixi.upms.config.SmsRateLimitProperties;
import com.lotus.bixi.upms.service.SysMobileService;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.security.annotation.Inner;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * @author 唐磊
 * @date 2025-01-01
 * <p>
 * 手机验证码
 */
@RestController
@AllArgsConstructor
@RequestMapping("/mobile")
@Tag(description = "mobile", name = "手机管理模块")
@SecurityRequirement(name = HttpHeaders.AUTHORIZATION)
public class SysMobileController {

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private final SysMobileService mobileService;

    private final SmsRateLimitProperties rateLimitProperties;

    @Inner(value = false)
    @GetMapping("/{mobile}")
    public R sendSmsCode(@PathVariable String mobile, HttpServletRequest request) {
        return mobileService.sendSmsCode(mobile, clientIp(request));
    }

    /**
     * 解析用于限流的客户端 IP。
     *
     * <p>
     * 默认只看 TCP 对端地址，不信任任何请求头：调用方自带 {@code X-Forwarded-For}
     * 就能绕过 IP 维度限流。只有在确认部署于可信代理/网关之后，并把
     * {@code bixi.sms.rate-limit.honor-forwarded-for} 打开时，才采用该头最后一跳
     * （由最近一跳代理追加的地址）。
     * </p>
     *
     * <p>
     * 对端是回环/私网地址时返回 {@code null}：这说明请求来自网关或反向代理，同一个
     * 地址代表整片用户，按 IP 计数会把正常登录互相挤占，此时只保留租户全局维度。
     * </p>
     */
    private String clientIp(HttpServletRequest request) {
        if (rateLimitProperties.isHonorForwardedFor()) {
            String forwarded = request.getHeader(FORWARDED_FOR);
            if (StringUtils.hasText(forwarded)) {
                String lastHop = forwarded.substring(forwarded.lastIndexOf(',') + 1).trim();
                if (StringUtils.hasText(lastHop)) {
                    return lastHop;
                }
            }
        }
        String remoteAddr = request.getRemoteAddr();
        return isDirectClientAddress(remoteAddr) ? remoteAddr : null;
    }

    private boolean isDirectClientAddress(String remoteAddr) {
        if (!StringUtils.hasText(remoteAddr)) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(remoteAddr);
            return !(address.isAnyLocalAddress() || address.isLoopbackAddress()
                    || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                    || isUniqueLocalAddress(address));
        } catch (UnknownHostException invalid) {
            return false;
        }
    }

    /** IPv6 唯一本地地址（fc00::/7），JDK 的 InetAddress 没有直接判定方法。 */
    private boolean isUniqueLocalAddress(InetAddress address) {
        byte[] raw = address.getAddress();
        return raw.length == 16 && (raw[0] & 0xfe) == 0xfc;
    }

}
