package cn.boheng.frame.module.transport.simulation.agv;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** 按 AGV 标准接口向仿真车下发一次取放任务。 */
@Component
public class SimAgvClient {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Value("${boheng.transport.agv.base-url:http://127.0.0.1:48180/stub/1/device/AGV-SIM-01}")
    private String baseUrl;

    /** 下发 startTask，返回车端同步响应。 */
    public JSONObject startTask(JSONObject body) {
        return post("/device/agv/startTask", body);
    }

    private JSONObject post(String path, JSONObject body) {
        String url = baseUrl.replaceAll("/+$", "") + path;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("仿真车返回 HTTP " + response.statusCode() + " " + response.body());
            }
            return JSONUtil.parseObj(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("调用仿真车被中断", e);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("调用仿真车失败: " + e.getMessage(), e);
        }
    }
}
