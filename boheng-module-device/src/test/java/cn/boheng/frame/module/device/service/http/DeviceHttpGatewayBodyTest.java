package cn.boheng.frame.module.device.service.http;

import cn.boheng.frame.module.device.controller.admin.device.vo.DeviceInvokeRespVO;
import cn.boheng.frame.module.device.dal.dataobject.action.DeviceActionDO;
import cn.boheng.frame.module.device.dal.dataobject.device.DeviceInfoDO;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * G-02 回归：HTTP 层必须原样返回响应全文。
 *
 * <p>曾经的实现在 {@code exchange} 里把 {@code response.body()} 截到 4000 字符，
 * 而这个值随后要用于三处：结果判定、L0 原始数据落库、codec 解析。
 * 酶标仪 96 孔读数、流式原始数据都远超 4KB，截断等于静默丢测量数据，
 * 且被截断的 JSON 会直接让解析失败。</p>
 *
 * <p>本用例起一个真实 HTTP 服务返回 20KB 报文，断言一字节不少。</p>
 */
class DeviceHttpGatewayBodyTest {

    /** 20KB 报文，末尾带哨兵字段：被截断就丢，长度也会不等 */
    private static final String BIG_BODY = buildBody(20_000);

    private HttpServer server;

    private String endpoint;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/read", exchange -> {
            byte[] bytes = BIG_BODY.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void invoke_keeps_response_body_larger_than_4k() {
        DeviceInfoDO device = DeviceInfoDO.builder()
                .id(1L)
                .deviceCode("TEST_DEVICE")
                .endpointUrl(endpoint)
                .build();
        DeviceActionDO action = DeviceActionDO.builder()
                .actionCode("READ_PLATE")
                .requestPath("/read")
                .httpMethod("GET")
                .bodyFormat("JSON")
                .build();

        DeviceInvokeRespVO resp = new DeviceHttpGateway().invoke(device, action, null, null, null);

        assertEquals(200, resp.getStatus());
        assertEquals(BIG_BODY.length(), resp.getBody().length(),
                "响应正文被截断：判定与解析会基于残缺报文进行");
        assertTrue(resp.getBody().endsWith("\"tail\":\"END\"}"),
                "尾部哨兵缺失：说明正文在中途被切断");
    }

    /**
     * 构造一个合法 JSON：前缀填充到指定长度，末尾是可断言的哨兵。
     */
    private static String buildBody(int totalLength) {
        String suffix = "\"tail\":\"END\"}";
        String prefix = "{\"data\":\"" ;
        int fill = totalLength - prefix.length() - suffix.length();
        return prefix + "x".repeat(Math.max(fill, 0)) + suffix;
    }

}
