package com.rin.terrasense.ai;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;

public class KimiClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new Gson();

    // 指向你本地的 Node 服务
    private static final String NODE_SERVER_URL = "http://localhost:3000/analyze";

    // Kimi 有时候反应慢一点，给它 60秒 超时
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(60))
            .build();

    /**
     * 调用本地 Node 服务进行分析
     */
    public static CompletableFuture<String> analyze(File imageFile, String structureMetadata) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (!imageFile.exists()) return null;

                LOGGER.info("[TerraSense] Uploading to Kimi via Node...");

                // 1. 准备 Payload
                JsonObject payload = new JsonObject();
                payload.addProperty("image", encodeImage(imageFile)); // 纯 Base64
                payload.addProperty("structureData", structureMetadata);

                // 2. 发送 POST 请求
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(NODE_SERVER_URL))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload)))
                        .build();

                HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

                if (response.statusCode() == 200) {
                    LOGGER.info("[TerraSense] AI Analysis Success!");
                    // 格式化一下 JSON 字符串返回，或者直接返回
                    return response.body();
                } else {
                    LOGGER.error("[TerraSense] Node Server Error ({}): {}", response.statusCode(), response.body());
                    return null;
                }

            } catch (Exception e) {
                LOGGER.error("[TerraSense] Failed to connect to Node server.", e);
                return null;
            }
        });
    }

    private static String encodeImage(File file) throws Exception {
        byte[] bytes = Files.readAllBytes(file.toPath());
        return Base64.getEncoder().encodeToString(bytes);
    }
}