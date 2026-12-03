package cn.boheng.frame.module.device.controller.open;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * G-01 回归：设备三个回调入口必须能被 Spring 同时注册，且路径各归其位。
 *
 * <p>背景：{@code DeviceCallbackController} 曾被整文件注释，导致平台签发的
 * {@code /api/callback/{commandNo}} 直接 404。恢复它的难点在于同包还有
 * {@code AgvTaskCallbackController}（{@code /api} + {@code /callback}），
 * 若恢复时把原文件里的无参 {@code @PostMapping} 一并带回来，
 * 两个 handler 会落在同一个 {@code /api/callback} 上，启动即
 * {@code Ambiguous mapping} 崩溃。</p>
 *
 * <p>本用例真实走一遍 {@link RequestMappingHandlerMapping} 的注册流程：
 * 有重复映射会直接抛异常，用例自然失败。</p>
 */
class DeviceCallbackRouteTest {

    @Test
    void callback_routes_coexist_without_ambiguous_mapping() {
        StaticApplicationContext context = new StaticApplicationContext();
        context.getBeanFactory().registerSingleton("deviceCallbackController", new DeviceCallbackController());
        context.getBeanFactory().registerSingleton("agvTaskCallbackController", new AgvTaskCallbackController());
        context.getBeanFactory().registerSingleton("vendorOnResponseController", new VendorOnResponseController());

        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        mapping.setApplicationContext(context);
        // 重复映射会在这里抛 IllegalStateException: Ambiguous mapping
        mapping.afterPropertiesSet();

        Set<String> patterns = mapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream())
                .collect(Collectors.toSet());

        // 平台签发地址：命令号在路径里
        assertTrue(patterns.contains("/api/callback/{commandNo}"),
                "缺少平台签发的回调地址 /api/callback/{commandNo}，设备回调会 404");
        // AGV 厂商写死的固定地址
        assertTrue(patterns.contains("/api/callback"),
                "缺少 AGV 固定回调地址 /api/callback");
        // HPLC 厂商写死的固定地址
        assertTrue(patterns.contains("/api/OnResponse"),
                "缺少 HPLC 固定回调地址 /api/OnResponse");
    }

}
