package cn.boheng.frame.module.device.controller.open;

import cn.boheng.frame.framework.apilog.core.annotation.ApiAccessLog;
import cn.boheng.frame.framework.tenant.core.aop.TenantIgnore;
import cn.boheng.frame.module.device.service.callback.DeviceCallbackReceipt;
import cn.boheng.frame.module.device.service.callback.DeviceCallbackService;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 平台签发地址的回调入口（{@code POST /api/callback/{commandNo}?token=...}）。
 *
 * <p>设备不登录、不带租户头。正文原样收下，交给动作上的解析规则处理。</p>
 *
 * <p>放 {@code controller.open} 包下是刻意的：设备是外部系统，回调不该走
 * {@code /admin-api} 这个管理端前缀。平台的前缀按包名 {@code **.controller.admin.**}
 * 匹配，放这里路径就保持 {@code /api/callback/...} 原样。</p>
 *
 * <p><b>路径归属（改代码前必读）：</b>本类只占 {@code /api/callback/{commandNo}} 这一层。
 * {@code /api/callback} 根路径由 {@link AgvTaskCallbackController} 专用——AGV 厂商把地址写死成
 * 根路径，用强类型 DTO 接收 {@code reqCode}。两者段数不同，Spring 不会判成重复映射；
 * 但<b>若在这里再加一个无参 {@code @PostMapping}，就会与 AGV 入口同路径，
 * 启动直接 {@code Ambiguous mapping} 失败</b>。</p>
 *
 * <p>其余两类固定地址的回调不在这里：厂商写死 {@code /api/callback} 的走
 * {@link AgvTaskCallbackController}，写死 {@code /api/OnResponse} 的走
 * {@link VendorOnResponseController}。三处底层是同一条结算链路
 * {@link DeviceCallbackService}。</p>
 *
 * @author yinan
 */
@Tag(name = "设备指令回调")
@RestController
@RequestMapping("/api/callback")
public class DeviceCallbackController {

    /**
     * 回调处理
     */
    @Resource
    private DeviceCallbackService deviceCallbackService;

    /**
     * 回调正文上限 1 MB，超出直接拒绝，避免撑爆原始数据表
     */
    private static final int MAX_BODY_LENGTH = 1024 * 1024;

    @PostMapping("/{commandNo}")
    @PermitAll
    @TenantIgnore
    @ApiAccessLog(sanitizeKeys = {"token", "callbackToken"})
    @Operation(summary = "设备按命令号回调结果", description = "命令号在路径里，令牌放在 token 参数或 X-Callback-Token 请求头；"
            + "仅用于我们把带命令号的回调地址发给设备的场景")
    public ResponseEntity<String> receive(
            @Parameter(description = "命令号") @PathVariable("commandNo") String commandNo,
            @Parameter(description = "回调令牌") @RequestParam(value = "token", required = false) String token,
            @RequestHeader(value = DeviceCallbackService.TOKEN_HEADER, required = false) String tokenHeader,
            @RequestHeader(value = "Content-Type", required = false) String contentType,
            @RequestBody(required = false) String body) {
        if (tooLarge(body)) {
            return write(new DeviceCallbackReceipt(413, "回调正文超过 1 MB", commandNo));
        }
        String realToken = StrUtil.blankToDefault(token, tokenHeader);
        return write(deviceCallbackService.receive(commandNo, realToken, body, contentType));
    }

    /**
     * 正文是否超过上限
     */
    private static boolean tooLarge(String body) {
        return body != null && body.length() > MAX_BODY_LENGTH;
    }

    /**
     * 答复写成简单 JSON，HTTP 状态码直接表达结果，方便设备判断要不要重发
     */
    private ResponseEntity<String> write(DeviceCallbackReceipt receipt) {
        JSONObject body = new JSONObject();
        body.set("code", receipt.httpStatus() == 200 ? 0 : receipt.httpStatus());
        body.set("msg", receipt.message());
        body.set("commandNo", receipt.commandNo());
        return ResponseEntity.status(receipt.httpStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body.toString());
    }

}
