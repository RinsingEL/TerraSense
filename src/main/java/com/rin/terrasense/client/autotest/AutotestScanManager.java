package com.rin.terrasense.client.autotest;

import com.rin.terrasense.client.scanner.ScanQueueManager;
import com.rin.terrasense.utils.JigsawPoolDiscovery;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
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
        if (autoStarted) return;
        if (client.player == null || client.level == null || client.getSingleplayerServer() == null) return;

        String structureAssemblyId = System.getenv("TERRASENSE_STRUCTURE_ASSEMBLY_ID");
        if (structureAssemblyId != null && !structureAssemblyId.isBlank()) {
            autoStarted = true;
            ResourceLocation structureId = ResourceLocation.tryParse(structureAssemblyId);
            if (structureId == null) {
                client.player.displayClientMessage(Component.literal("§c[TerraSense] Invalid TERRASENSE_STRUCTURE_ASSEMBLY_ID: " + structureAssemblyId), false);
                return;
            }
            startStructureAssembly(structureId, "env");
            return;
        }

        String assemblyPool = System.getenv("TERRASENSE_ASSEMBLY_START_POOL");
        if (assemblyPool != null && !assemblyPool.isBlank()) {
            autoStarted = true;
            ResourceLocation startPool = ResourceLocation.tryParse(assemblyPool);
            if (startPool == null) {
                client.player.displayClientMessage(Component.literal("§c[TerraSense] Invalid TERRASENSE_ASSEMBLY_START_POOL: " + assemblyPool), false);
                return;
            }
            String target = System.getenv("TERRASENSE_ASSEMBLY_TARGET");
            int maxDepth = parseInt(System.getenv("TERRASENSE_ASSEMBLY_MAX_DEPTH"), 7);
            startJigsawAssembly(startPool, target == null || target.isBlank() ? "minecraft:town_centers" : target, maxDepth, "env");
            return;
        }
        if (!isAutotestEnabled()) return;
        autoStarted = true;
        startDefaultSamples("env");
    }

    public boolean startDefaultSamples(String trigger) {
        return startSamples(DEFAULT_SAMPLES, "Autotest v1", trigger);
    }

    public boolean startJigsawAssembly(ResourceLocation startPool, String target, int maxDepth, String trigger) {
        return startSamples(List.of(jigsawAssemblySample(startPool, target, maxDepth)), "Jigsaw assembly scan", trigger);
    }

    public boolean startStructureAssembly(ResourceLocation structureId, String trigger) {
        return startSamples(List.of(structureAssemblySample(structureId)), "Structure assembly scan", trigger);
    }

    public boolean startStructureAssemblies(List<ResourceLocation> structureIds, String trigger) {
        List<AutotestSample> samples = new ArrayList<>();
        for (ResourceLocation structureId : structureIds) {
            samples.add(structureAssemblySample(structureId));
        }
        return startSamples(samples, "Structure assembly batch", trigger);
    }

    public boolean startJigsawAssemblies(List<ResourceLocation> startPools, String target, int maxDepth, String trigger) {
        List<AutotestSample> samples = new ArrayList<>();
        for (ResourceLocation startPool : startPools) {
            samples.add(jigsawAssemblySample(startPool, target, maxDepth));
        }
        return startSamples(samples, "Jigsaw assembly batch", trigger);
    }

    public boolean startJigsawAssemblies(List<JigsawPoolDiscovery.PoolInfo> pools, int maxDepth, String trigger) {
        List<AutotestSample> samples = new ArrayList<>();
        int skipped = 0;
        for (JigsawPoolDiscovery.PoolInfo pool : pools) {
            ResourceLocation target = pool.defaultTarget();
            if (target == null) {
                skipped++;
                continue;
            }
            samples.add(jigsawAssemblySample(pool.id(), target.toString(), maxDepth));
        }

        Minecraft client = Minecraft.getInstance();
        if (skipped > 0 && client.player != null) {
            client.player.displayClientMessage(
                    Component.literal("§e[TerraSense] Skipped " + skipped + " pools without starting jigsaw target."), false
            );
        }
        return startSamples(samples, "Jigsaw assembly batch", trigger);
    }

    private boolean startSamples(List<AutotestSample> samples, String label, String trigger) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.getSingleplayerServer() == null) {
            return false;
        }

        client.player.displayClientMessage(
                Component.literal("§a[TerraSense] " + label + " started (" + trigger + ")."), false
        );
        ScanWorkspaceWriter.INSTANCE.reset(samples);
        ScanQueueManager.INSTANCE.startAutotest(samples);
        return true;
    }

    public boolean isAutotestEnabled() {
        return "1".equals(System.getenv("TERRASENSE_AUTOTEST_V1"))
                || "true".equalsIgnoreCase(System.getenv("TERRASENSE_AUTOTEST_V1"));
    }

    private static AutotestSample jigsawAssemblySample(ResourceLocation startPool, String target, int maxDepth) {
        String command = "place jigsaw "
                + startPool
                + " "
                + (target == null || target.isBlank() ? "minecraft:town_centers" : target)
                + " "
                + Math.max(0, maxDepth);
        return new AutotestSample("jigsaw_assembly", startPool, command);
    }

    private static AutotestSample structureAssemblySample(ResourceLocation structureId) {
        return new AutotestSample("structure_assembly", structureId, "place structure " + structureId);
    }

    private static int parseInt(String value, int fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
