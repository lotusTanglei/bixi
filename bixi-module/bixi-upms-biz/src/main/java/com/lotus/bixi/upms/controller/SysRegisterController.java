package com.lotus.bixi.upms.controller;

import com.lotus.bixi.upms.api.dto.UserDTO;
import com.lotus.bixi.upms.service.SysUserService;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.log.annotation.SysLog;
import com.lotus.bixi.common.security.annotation.Inner;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * @author 唐磊
 * @date 2025-01-01
 * <p>
 * 客户端自助注册功能，默认关闭，仅在显式配置 register.user=true 时注册该 Controller。
 * <p>
 * 开启方式（二选一，cloud 与 single 一致）：
 * <ul>
 * <li>single：环境变量 REGISTER_USER_ENABLED=true</li>
 * <li>cloud：在 Nacos 公共配置 application-{profile}.yml 中设置 register.user=true</li>
 * </ul>
 * 风险：开启后任何匿名请求都可以在默认租户内创建账号（无验证码、无频率限制），
 * 仅建议在内网、测试环境或配合网关限流/WAF 时临时开启。
 */
@RestController
@RequestMapping("/register")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "register.user", havingValue = "true")
public class SysRegisterController {

    private final SysUserService userService;

    /**
     * 注册用户
     *
     * @param userDto 用户信息
     * @return success/false
     */
    @Inner(value = false)
    @SysLog("注册用户")
    @PostMapping("/user")
    public R<Boolean> registerUser(@RequestBody UserDTO userDto) {
        return R.ok(userService.registerUser(userDto));
    }

}
