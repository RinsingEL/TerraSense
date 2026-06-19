package com.rin.terrasense.client.scanner;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.rin.terrasense.ai.KimiClient;
import com.rin.terrasense.client.autotest.ScanWorkspaceWriter;
import com.rin.terrasense.data.StructureMetadata;
import com.rin.terrasense.server.StructurePlacer;
import com.rin.terrasense.utils.CameraDirector;
import com.rin.terrasense.utils.ScreenshotViews;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.io.File;
import java.io.FileWriter;
import java.nio.file.Files;

public class AutoScanController {
    public static final AutoScanController INSTANCE = new AutoScanController();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // 增加 WAIT_IO 状态，用于等待文件写入
    private enum State { IDLE, WAITING_SERVER_RENDER, SETUP_VIEW, WAIT_RENDER, EXPORT, FINISH }

    private State state = State.IDLE;
    private int timer = 0;
    private int viewIndex = 0;
    private StructureMetadata currentMeta;
    private boolean workspaceMode = false;

    // 用于“钉”住玩家的位置
    private Vec3 targetPos = null;
    private float targetYaw = 0;
    private float targetPitch = 0;

    public void tick(Minecraft client) {
        if (state == State.IDLE) return;
        if (client.player == null) return;

        timer++;

        // --- 防坠落核心逻辑 ---
        // 如果当前设定了目标位置，每一帧都强制传送回去，抵消重力
        if (targetPos != null && state != State.FINISH) {
            client.player.setPos(targetPos.x, targetPos.y, targetPos.z);
            client.player.setYRot(targetYaw);
            client.player.setXRot(targetPitch);
            client.player.setDeltaMovement(Vec3.ZERO); // 清除速度
        }
        // ---------------------

        switch (state) {
            case WAITING_SERVER_RENDER:
                if (currentMeta.hasError()) {
                    handleScanFailure(client, currentMeta.error);
                    transition(State.FINISH);
                    break;
                }
                // 等待服务端放置
                if (timer > 40) {
                    // 为了防止UI干扰截图，隐藏GUI
                    client.setScreen(null);
                    // 尝试切换旁观模式 (如果有权限) - 可选
                    client.player.connection.sendCommand("gamemode spectator");

                    viewIndex = 0;
                    transition(State.SETUP_VIEW);
                }
                break;

            case SETUP_VIEW:
                setupCamera(client, ScreenshotViews.all().get(viewIndex));
                transition(State.WAIT_RENDER);
                break;

            case WAIT_RENDER:
                if (timer > 40) {
                    takeScreenshot(client, ScreenshotViews.all().get(viewIndex));
                    viewIndex++;
                    transition(viewIndex < ScreenshotViews.all().size() ? State.SETUP_VIEW : State.EXPORT);
                }
                break;

            case EXPORT:
                exportCurrentScan(client);
                break;

            case FINISH:
                client.player.displayClientMessage(Component.literal("§7Process done: " + currentMeta.structureId), true);

                // 恢复模式 (可选)
                client.player.connection.sendCommand("gamemode creative");

                // 停止锁定位置
                targetPos = null;
                state = State.IDLE;

                // 下一个
                ScanQueueManager.INSTANCE.onCurrentScanFinished();
                break;
        }
    }

    public void startClientScan(StructureMetadata meta) {
        this.currentMeta = meta;
        this.workspaceMode = ScanWorkspaceWriter.INSTANCE.isWorkspaceMode();
        if (workspaceMode) {
            ScanWorkspaceWriter.INSTANCE.markScanning(meta);
        }
        this.timer = 0;
        this.viewIndex = 0;
        this.state = State.WAITING_SERVER_RENDER;
    }

    private void transition(State next) {
        this.state = next;
        this.timer = 0;
    }

    private void setupCamera(Minecraft client, ScreenshotViews.ViewSpec view) {
        CameraDirector.CameraResult res = CameraDirector.calculateShot(
                StructurePlacer.ORIGIN.offset(
                        currentMeta.commandAnchorOffsetX + currentMeta.originOffsetX,
                        currentMeta.commandAnchorOffsetY + currentMeta.originOffsetY,
                        currentMeta.commandAnchorOffsetZ + currentMeta.originOffsetZ
                ),
                currentMeta.width, currentMeta.height, currentMeta.depth,
                view.yawDeg(), view.pitchDeg()
        );

        // 记录目标位置，交给 tick() 去每帧锁定
        this.targetPos = res.position();

        Vec3 dir = res.lookAtTarget().subtract(res.position()).normalize();
        double d = Math.sqrt(dir.x * dir.x + dir.z * dir.z);
        this.targetYaw = (float)(Math.toDegrees(Math.atan2(-dir.x, dir.z)));
        this.targetPitch = (float)(Math.toDegrees(Math.atan2(-dir.y, d)));

        // 立即执行一次
        client.player.setPos(targetPos.x, targetPos.y, targetPos.z);
        client.player.setYRot(targetYaw);
        client.player.setXRot(targetPitch);
        client.levelRenderer.allChanged();
    }

    private void takeScreenshot(Minecraft client, ScreenshotViews.ViewSpec view) {
        File outputDir;
        String fileName;
        if (workspaceMode) {
            outputDir = ScanWorkspaceWriter.INSTANCE.structureDir(currentMeta);
            fileName = view.fileName();
        } else {
            outputDir = new File(client.gameDirectory.getAbsoluteFile(), "scans/" + sanitize(currentMeta.structureId));
            fileName = sanitize(currentMeta.structureId) + "_" + view.id() + ".png";
        }
        if (!outputDir.exists()) outputDir.mkdirs();

        try {
            Screenshot.grab(
                    outputDir,
                    fileName,
                    client.getMainRenderTarget(),
                    (msg) -> {
                        // 打印一下实际保存路径，方便调试
                        System.out.println("[TerraSense] Real path: " + msg.getString());
                    }
            );
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    private void exportJson(Minecraft client, File file) {
        if (file.getParentFile() != null && !file.getParentFile().exists()) {
            file.getParentFile().mkdirs();
        }

        try (FileWriter writer = new FileWriter(file)) {
            GSON.toJson(currentMeta, writer);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private String sanitize(String id) {
        return id.replace(":", "_").replace("/", "_");
    }

    public boolean isScanning() {
        return state != State.IDLE;
    }

    private void exportCurrentScan(Minecraft client) {
        if (workspaceMode) {
            var missing = ScreenshotViews.all().stream()
                    .map(view -> ScanWorkspaceWriter.INSTANCE.screenshotFile(currentMeta, view))
                    .filter(file -> !file.exists())
                    .map(File::getAbsolutePath)
                    .toList();
            if (missing.isEmpty()) {
                ScanWorkspaceWriter.INSTANCE.writeData(currentMeta);
                ScanWorkspaceWriter.INSTANCE.writeScanConfig(currentMeta);
                ScanWorkspaceWriter.INSTANCE.markScreenshot(currentMeta);
                transition(State.FINISH);
            } else if (timer > 100) {
                String message = "Screenshot not found: " + String.join(" / ", missing);
                handleScanFailure(client, message);
                transition(State.FINISH);
            }
            return;
        }

        String safeId = sanitize(currentMeta.structureId);
        File scanDir = new File(client.gameDirectory.getAbsoluteFile(), "scans/" + safeId);
        File jsonFile = new File(scanDir, "data.json");
        if (!jsonFile.exists()) {
            exportJson(client, jsonFile);
        }

        File screenshotsSubDir = new File(scanDir, "screenshots");
        File imgFile = new File(screenshotsSubDir, safeId + "_front.png");

        if (imgFile.exists()) {
            performAIAnalysis(client, jsonFile, imgFile);
            transition(State.FINISH);
        } else if (timer > 100) {
            client.player.displayClientMessage(Component.literal("§c[TerraSense] Error: Screenshot not found!"), false);
            System.err.println("Expected but missing: " + imgFile.getAbsolutePath());
            transition(State.FINISH);
        }
    }

    private void handleScanFailure(Minecraft client, String error) {
        String message = error == null || error.isBlank() ? "unknown scan failure" : error;
        if (workspaceMode) {
            ScanWorkspaceWriter.INSTANCE.markFailed(currentMeta, message);
        }
        if (client.player != null) {
            client.player.displayClientMessage(Component.literal("§c[TerraSense] " + message), false);
        }
    }

    private void performAIAnalysis(Minecraft client, File jsonFile, File screenshotFile) {
        // ... 代码保持不变 ...
        // 调用 KimiClient.analyze ...
        try {
            String jsonContent = Files.readString(jsonFile.toPath());
            client.player.displayClientMessage(Component.literal("§b[TerraSense] Uploading to AI..."), true);

            KimiClient.analyze(screenshotFile, jsonContent)
                    .thenAccept(aiResultJson -> {
                        if (aiResultJson != null) {
                            saveAIResult(jsonFile.getParentFile(), aiResultJson);
                            client.execute(() -> client.player.displayClientMessage(Component.literal("§a[TerraSense] AI Analysis Complete!"), false));
                        } else {
                            client.execute(() -> client.player.displayClientMessage(Component.literal("§c[TerraSense] AI Analysis Failed."), false));
                        }
                    });
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void saveAIResult(File dir, String json) {
        try {
            Files.writeString(new File(dir, "ai_analysis.json").toPath(), json);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
