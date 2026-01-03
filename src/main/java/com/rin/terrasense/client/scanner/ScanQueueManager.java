package com.rin.terrasense.client.scanner;

import com.rin.terrasense.network.PacketHandler;
import com.rin.terrasense.network.PacketRequestScan;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

public class ScanQueueManager {
    public static final ScanQueueManager INSTANCE = new ScanQueueManager();

    // 待处理的结构队列
    private final Queue<ResourceLocation> queue = new LinkedList<>();
    private boolean isRunning = false;
    private int totalTasks = 0;
    private int processedCount = 0;

    // --- API: 开始一批任务 ---
    public void startBatch(List<ResourceLocation> structures) {
        if (structures.isEmpty()) return;

        this.queue.clear();
        this.queue.addAll(structures);
        this.totalTasks = structures.size();
        this.processedCount = 0;
        this.isRunning = true;

        Minecraft.getInstance().player.displayClientMessage(
                Component.literal("§a[TerraSense] Batch started: " + totalTasks + " structures in queue."), false
        );

        // 开始处理第一个
        processNext();
    }

    // --- 内部逻辑: 处理下一个 ---
    private void processNext() {
        if (queue.isEmpty()) {
            finishBatch();
            return;
        }

        ResourceLocation nextId = queue.poll();
        processedCount++;

        Minecraft.getInstance().player.displayClientMessage(
                Component.literal("§e[" + processedCount + "/" + totalTasks + "] Requesting scan: " + nextId.toString()), true
        );

        // 发送网络包请求服务端放置结构
        // 这会触发服务端的 StructurePlacer -> 返回 PacketSyncMeta -> 触发 AutoScanController
        PacketHandler.INSTANCE.sendToServer(new PacketRequestScan(nextId.toString()));
    }

    // --- API: 由 AutoScanController 调用 ---
    public void onCurrentScanFinished() {
        if (!isRunning) return;

        // 稍微延迟一会再请求下一个，或者直接请求
        // 这里直接请求，因为 AutoScanController 已经处理了 IDLE 状态
        processNext();
    }

    private void finishBatch() {
        this.isRunning = false;
        Minecraft.getInstance().player.displayClientMessage(
                Component.literal("§a[TerraSense] Batch Scan Complete! All " + totalTasks + " structures processed."), false
        );
    }

    // 如果需要中断任务可以调用这个
    public void stop() {
        this.isRunning = false;
        this.queue.clear();
        Minecraft.getInstance().player.displayClientMessage(
                Component.literal("§c[TerraSense] Batch scan stopped manually."), false
        );
    }
}