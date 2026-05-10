package com.rin.terrasense.client.autotest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.rin.terrasense.data.StructureMetadata;
import com.rin.terrasense.server.StructurePlacer;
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
            Entry entry = new Entry(sample.sampleType(), sample.structureId(), sample.safeStructureId());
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
        String fileName = angleIndex == 1 ? "angle_01.png" : "angle_02.png";
        return new File(screenshotsDir(meta), fileName);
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
        JsonObject a1 = new JsonObject();
        a1.addProperty("file", "screenshots/angle_01.png");
        a1.addProperty("yaw", 45.0);
        a1.addProperty("pitch", 35.0);
        angles.add(a1);
        JsonObject a2 = new JsonObject();
        a2.addProperty("file", "screenshots/angle_02.png");
        a2.addProperty("yaw", 225.0);
        a2.addProperty("pitch", 35.0);
        angles.add(a2);
        camera.add("angles", angles);
        root.add("camera", camera);

        JsonObject placement = new JsonObject();
        placement.add("origin", posObject(StructurePlacer.ORIGIN.getX(), StructurePlacer.ORIGIN.getY(), StructurePlacer.ORIGIN.getZ()));
        placement.addProperty("clear_margin", 5);
        placement.addProperty("floor_block", "minecraft:white_concrete");
        root.add("placement", placement);

        JsonArray files = new JsonArray();
        files.add("screenshots/angle_01.png");
        files.add("screenshots/angle_02.png");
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
        footprint.add("origin_offset", posObject(0, 0, 0));
        footprint.addProperty("width", meta.width);
        footprint.addProperty("depth", meta.depth);
        root.add("footprint", footprint);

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
            entry = new Entry(meta.sampleType, id, meta.structureId.replace(":", "__").replace("/", "_"));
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

            JsonObject paths = new JsonObject();
            String base = "structures/" + entry.safeStructureId + "/";
            paths.addProperty("data", base + "data.json");
            paths.addProperty("scan_config", base + "scan_config.json");
            JsonArray screenshots = new JsonArray();
            screenshots.add(base + "screenshots/angle_01.png");
            screenshots.add(base + "screenshots/angle_02.png");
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

    private static boolean isHorizontal(String front) {
        if (front == null || front.isBlank()) return false;
        Direction direction = Direction.byName(front);
        return direction != null && direction.getAxis().isHorizontal();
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
        String state = "pending";
        String error = "";

        Entry(String sampleType, ResourceLocation structureId, String safeStructureId) {
            this.sampleType = sampleType;
            this.structureId = structureId;
            this.safeStructureId = safeStructureId;
        }
    }
}
