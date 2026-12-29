package com.lotus.bixi.acceptance.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.ComponentScan;

/**
 * 验收影子域（{@code /dictAggregate}、{@code /publicParam}）的装配开关。
 *
 * <p>
 * 这层端点只服务于 {@code scripts/acceptance*.mjs} 的黑盒验收，不属于产品功能：
 * 默认关闭时 controller、service、mapper 都不装配，请求落到 404；只有显式设置
 * {@code bixi.acceptance.enabled=true}（配置项，对应环境变量
 * {@code BIXI_ACCEPTANCE_ENABLED}）才会注册。
 * </p>
 *
 * <p>
 * 通过自动配置装配而不是写进 {@code BixiUPMSApplication} 的扫描列表，是为了让组合根
 * 不再引用验收影子域：{@code scripts/verify-architecture.sh} 的 acceptance-reference
 * 规则因此不需要任何 allowlist 例外。single 形态由 {@code com.lotus.bixi} 的宽扫描
 * 覆盖，controller/service 上同名的 {@code @ConditionalOnProperty} 保证两种形态行为一致。
 * </p>
 */
@AutoConfiguration
@ConditionalOnProperty(name = "bixi.acceptance.enabled", havingValue = "true")
@ComponentScan(basePackages = { "com.lotus.bixi.acceptance.controller", "com.lotus.bixi.acceptance.service" })
@MapperScan("com.lotus.bixi.acceptance.mapper")
public class AcceptanceAutoConfiguration {

}
