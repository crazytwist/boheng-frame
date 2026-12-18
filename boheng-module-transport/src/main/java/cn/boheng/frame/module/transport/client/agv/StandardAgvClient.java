package cn.boheng.frame.module.transport.client.agv;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** 按《AGV标准接口文档》向车辆下发任务、放行等待，并主动查询实时快照。真车与仿真桩共用这一套协议。 */
@Component
public class StandardAgvClient {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Value("${boheng.transport.agv.base-url:http://127.0.0.1:48180/stub/1/device/AGV-SIM-01}")
    private String defaultBaseUrl;

    /** 按默认地址下发 startTask。 */
    public JSONObject startTask(JSONObject body) {
        return startTask(defaultBaseUrl, body);
    }

    /** 按指定车辆接口地址下发 startTask，返回车端同步响应。 */
    public JSONObject startTask(String endpointUrl, JSONObject body) {
        return post(resolveBaseUrl(endpointUrl), "/device/agv/startTask", body);
    }

    /** 按默认地址下发 startAgain，放行处于 waitSignal 挂起的任务。 */
    public JSONObject startAgain(String taskId) {
        return startAgain(defaultBaseUrl, taskId);
    }

    /** 按指定车辆接口地址下发 startAgain，返回车端同步响应。 */
    public JSONObject startAgain(String endpointUrl, String taskId) {
        JSONObject body = new JSONObject();
        body.set("taskId", taskId);
        return post(resolveBaseUrl(endpointUrl), "/device/agv/startAgain", body);
    }

    /** 主动查询 AGV 运行状态（GET /device/agv/getAgvState）。 */
    public JSONObject getAgvState(String endpointUrl) {
        return get(resolveBaseUrl(endpointUrl), "/device/agv/getAgvState");
    }

    /** 主动查询 AGV 当前站点（GET /device/agv/getAgvStation）。 */
    public JSONObject getAgvStation(String endpointUrl) {
        return get(resolveBaseUrl(endpointUrl), "/device/agv/getAgvStation");
    }

    /** 主动查询 AGV 车载库位状态（GET /device/agv/getSlotState）。 */
    public JSONObject getSlotState(String endpointUrl) {
        return get(resolveBaseUrl(endpointUrl), "/device/agv/getSlotState");
    }

    private String resolveBaseUrl(String endpointUrl) {
        String raw = (endpointUrl == null || endpointUrl.isBlank()) ? defaultBaseUrl : endpointUrl;
        return raw.replaceAll("/+$", "");
    }

    private JSONObject post(String baseUrl, String path, JSONObject body) {
        String url = baseUrl + path;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("AGV 返回 HTTP " + response.statusCode() + " " + response.body());
            }
            return JSONUtil.parseObj(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("调用 AGV 被中断", e);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("调用 AGV 失败: " + e.getMessage(), e);
        }
    }

    private JSONObject get(String baseUrl, String path) {
        String url = baseUrl + path;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("AGV 查询返回 HTTP " + response.statusCode() + " " + response.body());
            }
            return JSONUtil.parseObj(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("查询 AGV 被中断", e);
        } catch (Exception e) {
            throw new IllegalStateException("查询 AGV 失败: " + e.getMessage(), e);
        }
    }
}
