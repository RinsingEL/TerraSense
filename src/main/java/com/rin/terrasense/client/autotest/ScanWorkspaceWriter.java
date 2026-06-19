package com.rin.terrasense.client.autotest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.rin.terrasense.data.StructureMetadata;
import com.rin.terrasense.server.StructurePlacer;
import com.rin.terrasense.utils.ScreenshotViews;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ScanWorkspaceWriter {
    public static final ScanWorkspaceWriter INSTANCE = new ScanWorkspaceWriter();

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int WORKSPACE_VERSION = 1;

    private final Map<String, Entry> entries = new HashMap<>();
    private File workspaceRoot;
    private String runId;
    private String startedAt;
    private String status = "idle";

    public void reset(List<AutotestSample> samples) {
        Minecraft client = Minecraft.getInstance();
        this.workspaceRoot = configuredWorkspaceRoot(client);
        this.runId = "autotest-v1-" + Instant.now().toString().replace(":", "-");
        this.startedAt = Instant.now().toString();
        this.status = "running";
        this.entries.clear();

        deleteRecursively(workspaceRoot);
        File structuresDir = new File(workspaceRoot, "structures");
        structuresDir.mkdirs();

        for (AutotestSample sample : samples) {
            Entry entry = new Entry(sample.sampleType(), sample.structureId(), sample.safeStructureId(), sample.placementCommand());
            entries.put(sample.structureId().toString(), entry);
        }
        writeManifest();
    }

    public boolean isWorkspaceMode() {
        return workspaceRoot != null && "running".equals(status);
    }

    public File structureDir(StructureMetadata meta) {
        Entry entry = entryFor(meta);
        return new File(new File(workspaceRoot, "structures"), entry.safeStructureId);
    }

    public File screenshotsDir(StructureMetadata meta) {
        return new File(structureDir(meta), "screenshots");
    }

    public File screenshotFile(StructureMetadata meta, int angleIndex) {
        return screenshotFile(meta, ScreenshotViews.byIndex(angleIndex));
    }

    public File screenshotFile(StructureMetadata meta, ScreenshotViews.ViewSpec view) {
        return new File(screenshotsDir(meta), view.fileName());
    }

    public void markScanning(StructureMetadata meta) {
        Entry entry = entryFor(meta);
        entry.state = "scanning";
        entry.error = "";
        writeManifest();
    }

    public void writeScanConfig(StructureMetadata meta) {
        File file = new File(structureDir(meta), "scan_config.json");
        JsonObject root = new JsonObject();
        root.addProperty("sample_type", meta.sampleType);

        JsonObject camera = new JsonObject();
        JsonArray angles = new JsonArray();
        for (ScreenshotViews.ViewSpec view : ScreenshotViews.all()) {
            JsonObject item = new JsonObject();
            item.addProperty("id", view.id());
            item.addProperty("label", view.label());
            item.addProperty("file", ScreenshotViews.relativePath(view));
            item.addProperty("yaw", view.yawDeg());
            item.addProperty("pitch", view.pitchDeg());
            angles.add(item);
        }
        camera.add("angles", angles);
        root.add("camera", camera);

        JsonObject placement = new JsonObject();
        placement.add("origin", posObject(StructurePlacer.ORIGIN.getX(), StructurePlacer.ORIGIN.getY(), StructurePlacer.ORIGIN.getZ()));
        placement.add("command_anchor", posObject(
                StructurePlacer.ORIGIN.getX() + meta.commandAnchorOffsetX,
                StructurePlacer.ORIGIN.getY() + meta.commandAnchorOffsetY,
                StructurePlacer.ORIGIN.getZ() + meta.commandAnchorOffsetZ
        ));
        placement.add("content_origin", posObject(
                contentOriginX(meta),
                contentOriginY(meta),
                contentOriginZ(meta)
        ));
        placement.add("origin_offset", posObject(meta.originOffsetX, meta.originOffsetY, meta.originOffsetZ));
        placement.add("command_anchor_offset", posObject(
                meta.commandAnchorOffsetX,
                meta.commandAnchorOffsetY,
                meta.commandAnchorOffsetZ
        ));
        placement.addProperty("clear_margin", 5);
        placement.addProperty("floor_block", "structure_assembly".equals(meta.sampleType)
                ? "existing_world_surface"
                : "minecraft:white_concrete");
        if (meta.placementCommand != null && !meta.placementCommand.isBlank()) {
            placement.addProperty("command", meta.placementCommand);
        }
        root.add("placement", placement);

        JsonArray files = new JsonArray();
        for (ScreenshotViews.ViewSpec view : ScreenshotViews.all()) {
            files.add(ScreenshotViews.relativePath(view));
        }
        root.add("screenshot_files", files);

        JsonObject scanOptions = new JsonObject();
        scanOptions.addProperty("skip_ai", true);
        scanOptions.addProperty("force_rescan", true);
        root.add("scan_options", scanOptions);

        writeJson(file, root);
        writeManifest();
    }

    public void writeData(StructureMetadata meta) {
        File file = new File(structureDir(meta), "data.json");
        JsonObject root = new JsonObject();
        root.addProperty("structure_id", meta.structureId);
        root.addProperty("sample_type", meta.sampleType);
        if (isCommandAssembly(meta.sampleType)) {
            root.addProperty("profile_type", "jigsaw_system");
            root.addProperty("independent_semantic_unit", true);
            root.addProperty("placement_kind", placementKind(meta.sampleType));
            root.addProperty("placement_command", meta.placementCommand);
        }

        JsonObject size = new JsonObject();
        size.addProperty("width", meta.width);
        size.addProperty("height", meta.height);
        size.addProperty("depth", meta.depth);
        root.add("size", size);

        ResourceLocation id = ResourceLocation.parse(meta.structureId);
        JsonObject source = new JsonObject();
        source.addProperty("namespace", id.getNamespace());
        source.addProperty("path", id.getPath());
        source.addProperty("mod_hint", id.getNamespace());
        root.add("source", source);

        JsonObject palette = new JsonObject();
        meta.palette.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> palette.addProperty(e.getKey(), e.getValue()));
        root.add("palette", palette);

        JsonArray jigsawPoints = new JsonArray();
        JsonArray connectors = new JsonArray();
        for (StructureMetadata.JigsawInfo info : meta.jigsaws) {
            JsonObject item = new JsonObject();
            item.add("local_pos", posObject(info.pos.getX(), info.pos.getY(), info.pos.getZ()));
            item.addProperty("orientation_raw", info.orientationRaw);
            item.addProperty("front", info.front);
            item.addProperty("top", info.top);
            item.addProperty("name", info.name);
            item.addProperty("target", info.target);
            item.addProperty("pool", info.pool);
            item.addProperty("joint", info.joint);
            item.addProperty("final_state", info.finalState);
            jigsawPoints.add(item);

            if (isHorizontal(info.front)) {
                JsonObject connector = new JsonObject();
                connector.add("local_pos", posObject(info.pos.getX(), info.pos.getY(), info.pos.getZ()));
                connector.addProperty("facing", info.front);
                connector.addProperty("name", info.name);
                connector.addProperty("target", info.target);
                connector.addProperty("pool", info.pool);
                connectors.add(connector);
            }
        }
        root.add("jigsaw_points", jigsawPoints);
        root.add("connectors", connectors);

        JsonObject footprint = new JsonObject();
        footprint.add("origin_offset", posObject(meta.originOffsetX, meta.originOffsetY, meta.originOffsetZ));
        footprint.addProperty("width", meta.width);
        footprint.addProperty("depth", meta.depth);
        root.add("footprint", footprint);

        if (isCommandAssembly(meta.sampleType)) {
            JsonObject assembly = new JsonObject();
            if ("jigsaw_assembly".equals(meta.sampleType)) {
                assembly.addProperty("start_pool", meta.structureId);
            } else {
                assembly.addProperty("structure", meta.structureId);
            }
            assembly.addProperty("placement_command", meta.placementCommand);
            assembly.addProperty("command_anchor", "structure_assembly".equals(meta.sampleType)
                    ? "surface_anchor"
                    : "stage_origin");
            assembly.add("command_anchor_world_pos", posObject(
                    StructurePlacer.ORIGIN.getX() + meta.commandAnchorOffsetX,
                    StructurePlacer.ORIGIN.getY() + meta.commandAnchorOffsetY,
                    StructurePlacer.ORIGIN.getZ() + meta.commandAnchorOffsetZ
            ));
            assembly.add("command_anchor_offset", posObject(
                    meta.commandAnchorOffsetX,
                    meta.commandAnchorOffsetY,
                    meta.commandAnchorOffsetZ
            ));
            assembly.add("content_origin_world_pos", posObject(
                    contentOriginX(meta),
                    contentOriginY(meta),
                    contentOriginZ(meta)
            ));
            root.add("assembly", assembly);
        }

        writeJson(file, root);
        Entry entry = entryFor(meta);
        entry.state = "scanned";
        entry.error = "";
        updateOverallStatus();
        writeManifest();
    }

    public void markFailed(StructureMetadata meta, String error) {
        Entry entry = entryFor(meta);
        entry.state = "failed";
        entry.error = error == null ? "unknown error" : error;
        updateOverallStatus();
        writeManifest();
    }

    public void markScreenshot(StructureMetadata meta) {
        Entry entry = entryFor(meta);
        entry.state = "scanned";
        updateOverallStatus();
        writeManifest();
    }

    public void finish() {
        updateOverallStatus();
        writeManifest();
    }

    private Entry entryFor(StructureMetadata meta) {
        Entry entry = entries.get(meta.structureId);
        if (entry == null) {
            ResourceLocation id = ResourceLocation.parse(meta.structureId);
            String safeId = meta.structureId.replace(":", "__").replace("/", "_");
            if ("jigsaw_assembly".equals(meta.sampleType)) {
                safeId = "jigsaw_assembly__" + safeId;
            } else if ("structure_assembly".equals(meta.sampleType)) {
                safeId = "structure_assembly__" + safeId;
            }
            entry = new Entry(meta.sampleType, id, safeId, meta.placementCommand);
            entries.put(meta.structureId, entry);
        }
        return entry;
    }

    private File configuredWorkspaceRoot(Minecraft client) {
        String configured = System.getenv("TERRASENSE_WORKSPACE_DIR");
        if (configured != null && !configured.isBlank()) {
            return new File(configured);
        }
        return new File(client.gameDirectory.getAbsoluteFile(), "terrasense_workspace/autotest/latest");
    }

    private void writeManifest() {
        if (workspaceRoot == null) return;

        JsonObject root = new JsonObject();
        root.addProperty("workspace_version", WORKSPACE_VERSION);
        root.addProperty("run_id", runId);
        root.addProperty("created_at", startedAt);
        root.addProperty("updated_at", Instant.now().toString());

        JsonObject source = new JsonObject();
        source.addProperty("minecraft_version", "1.20.1");
        source.addProperty("forge_version", "47.4.13");
        source.addProperty("terrasense_version", "1.0-SNAPSHOT");
        source.addProperty("mod_summary", "development runClient");
        root.add("source", source);

        JsonArray sampleSet = new JsonArray();
        for (Entry entry : entries.values()) {
            JsonObject sample = new JsonObject();
            sample.addProperty("sample_type", entry.sampleType);
            sample.addProperty("structure_id", entry.structureId.toString());
            if (entry.placementCommand != null && !entry.placementCommand.isBlank()) {
                sample.addProperty("placement_command", entry.placementCommand);
            }
            sampleSet.add(sample);
        }
        root.add("sample_set", sampleSet);

        JsonArray structures = new JsonArray();
        for (Entry entry : entries.values()) {
            JsonObject item = new JsonObject();
            item.addProperty("structure_id", entry.structureId.toString());
            item.addProperty("safe_structure_id", entry.safeStructureId);
            item.addProperty("sample_type", entry.sampleType);
            item.addProperty("state", entry.state);
            if (entry.placementCommand != null && !entry.placementCommand.isBlank()) {
                item.addProperty("placement_command", entry.placementCommand);
            }

            JsonObject paths = new JsonObject();
            String base = "structures/" + entry.safeStructureId + "/";
            paths.addProperty("data", base + "data.json");
            paths.addProperty("scan_config", base + "scan_config.json");
            JsonArray screenshots = new JsonArray();
            for (ScreenshotViews.ViewSpec view : ScreenshotViews.all()) {
                screenshots.add(base + ScreenshotViews.relativePath(view));
            }
            paths.add("screenshots", screenshots);
            paths.addProperty("ai_suggestion", base + "ai_suggestion.json");
            paths.addProperty("review", base + "review.json");
            item.add("paths", paths);

            if (entry.error != null && !entry.error.isBlank()) {
                item.addProperty("error", entry.error);
            }
            structures.add(item);
        }
        root.add("structures", structures);
        root.addProperty("status", status);

        JsonArray errors = new JsonArray();
        for (Entry entry : entries.values()) {
            if (entry.error != null && !entry.error.isBlank()) {
                JsonObject error = new JsonObject();
                error.addProperty("structure_id", entry.structureId.toString());
                error.addProperty("message", entry.error);
                errors.add(error);
            }
        }
        root.add("errors", errors);

        writeJson(new File(workspaceRoot, "scan_manifest.json"), root);
    }

    private void updateOverallStatus() {
        boolean failed = entries.values().stream().anyMatch(e -> "failed".equals(e.state));
        boolean allTerminal = entries.values().stream().allMatch(e -> "scanned".equals(e.state) || "failed".equals(e.state));
        if (failed && allTerminal) {
            status = entries.values().stream().allMatch(e -> "failed".equals(e.state)) ? "failed" : "partial";
        } else if (allTerminal) {
            status = "completed";
        } else {
            status = "running";
        }
    }

    private static JsonObject posObject(int x, int y, int z) {
        JsonObject pos = new JsonObject();
        pos.addProperty("x", x);
        pos.addProperty("y", y);
        pos.addProperty("z", z);
        return pos;
    }

    private static int contentOriginX(StructureMetadata meta) {
        return StructurePlacer.ORIGIN.getX() + meta.commandAnchorOffsetX + meta.originOffsetX;
    }

    private static int contentOriginY(StructureMetadata meta) {
        return StructurePlacer.ORIGIN.getY() + meta.commandAnchorOffsetY + meta.originOffsetY;
    }

    private static int contentOriginZ(StructureMetadata meta) {
        return StructurePlacer.ORIGIN.getZ() + meta.commandAnchorOffsetZ + meta.originOffsetZ;
    }

    private static boolean isHorizontal(String front) {
        if (front == null || front.isBlank()) return false;
        Direction direction = Direction.byName(front);
        return direction != null && direction.getAxis().isHorizontal();
    }

    private static boolean isCommandAssembly(String sampleType) {
        return "jigsaw_assembly".equals(sampleType) || "structure_assembly".equals(sampleType);
    }

    private static String placementKind(String sampleType) {
        if ("structure_assembly".equals(sampleType)) {
            return "minecraft_place_structure";
        }
        return "minecraft_place_jigsaw";
    }

    private static void writeJson(File file, JsonObject root) {
        try {
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            try (FileWriter writer = new FileWriter(file)) {
                GSON.toJson(root, writer);
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        try {
            if (file.isDirectory()) {
                try (var stream = Files.list(file.toPath())) {
                    stream.forEach(path -> deleteRecursively(path.toFile()));
                }
            }
            Files.deleteIfExists(file.toPath());
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static class Entry {
        final String sampleType;
        final ResourceLocation structureId;
        final String safeStructureId;
        final String placementCommand;
        String state = "pending";
        String error = "";

        Entry(String sampleType, ResourceLocation structureId, String safeStructureId, String placementCommand) {
            this.sampleType = sampleType;
            this.structureId = structureId;
            this.safeStructureId = safeStructureId;
            this.placementCommand = placementCommand == null ? "" : placementCommand;
        }
    }
}
