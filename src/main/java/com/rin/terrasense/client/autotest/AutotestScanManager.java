package com.rin.terrasense.client.autotest;

import com.rin.terrasense.client.scanner.ScanQueueManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

public class AutotestScanManager {
    public static final AutotestScanManager INSTANCE = new AutotestScanManager();

    private static final List<AutotestSample> DEFAULT_SAMPLES = List.of(
            new AutotestSample("single", ResourceLocation.fromNamespaceAndPath("minecraft", "shipwreck/rightsideup_full")),
            new AutotestSample("template", ResourceLocation.fromNamespaceAndPath("minecraft", "village/plains/streets/turn_01")),
            new AutotestSample("single_template", ResourceLocation.fromNamespaceAndPath("minecraft", "village/plains/houses/plains_small_house_1"))
    );

    private boolean autoStarted = false;

    public void tick(Minecraft client) {
        if (!isAutotestEnabled() || autoStarted) return;
        if (client.player == null || client.level == null || client.getSingleplayerServer() == null) return;

        autoStarted = true;
        startDefaultSamples("env");
    }

    public boolean startDefaultSamples(String trigger) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.getSingleplayerServer() == null) {
            return false;
        }

        client.player.displayClientMessage(
                Component.literal("§a[TerraSense] Autotest v1 started (" + trigger + ")."), false
        );
        ScanWorkspaceWriter.INSTANCE.reset(DEFAULT_SAMPLES);
        ScanQueueManager.INSTANCE.startAutotest(DEFAULT_SAMPLES);
        return true;
    }

    public boolean isAutotestEnabled() {
        return "1".equals(System.getenv("TERRASENSE_AUTOTEST_V1"))
                || "true".equalsIgnoreCase(System.getenv("TERRASENSE_AUTOTEST_V1"));
    }
}
