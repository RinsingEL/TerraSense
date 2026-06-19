package com.rin.terrasense.server;

import com.mojang.logging.LogUtils; // 新增：日志工具
import com.rin.terrasense.data.StructureMetadata;
import com.rin.terrasense.network.PacketHandler;
import com.rin.terrasense.network.PacketSyncMeta;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.JigsawBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger; // 新增：日志接口

import java.util.*;

@SuppressWarnings("ALL")
public class StructurePlacer {
    // 引入日志记录器
    private static final Logger LOGGER = LogUtils.getLogger();

    // 固定的拍摄生成点
    public static final BlockPos ORIGIN = new BlockPos(0, 100, 0);
    private static final int AUTOTEST_CLEAR_HORIZONTAL_RADIUS = 96;
    private static final int AUTOTEST_CLEAR_DOWN = 8;
    private static final int AUTOTEST_CLEAR_UP = 80;
    private static final int AUTOTEST_FLOOR_RADIUS = 72;
    private static final String SAMPLE_JIGSAW_ASSEMBLY = "jigsaw_assembly";
    private static final String SAMPLE_STRUCTURE_ASSEMBLY = "structure_assembly";
    private static final int ASSEMBLY_CLEAR_HORIZONTAL_RADIUS = 160;
    private static final int ASSEMBLY_CLEAR_DOWN = 16;
    private static final int ASSEMBLY_CLEAR_UP = 112;
    private static final int ASSEMBLY_FLOOR_RADIUS = 128;
    private static final int STRUCTURE_ASSEMBLY_SCAN_DOWN = 16;
    private static final int STRUCTURE_ASSEMBLY_SCAN_UP = 160;
    private static final int STRUCTURE_ASSEMBLY_SURFACE_SAMPLE_RING = ASSEMBLY_CLEAR_HORIZONTAL_RADIUS + 32;

    public static void placeAndAnalyze(ServerPlayer player, String structIdStr) {
        placeAndAnalyze(player, structIdStr, "manual");
    }

    public static void placeAndAnalyze(ServerPlayer player, String structIdStr, String sampleType) {
        placeAndAnalyze(player, structIdStr, sampleType, "");
    }

    public static void placeAndAnalyze(ServerPlayer player, String structIdStr, String sampleType, String placementCommand) {
        ServerLevel level = player.serverLevel();
        ResourceLocation id = new ResourceLocation(structIdStr);

        LOGGER.info("[TerraSense] Request received to place structure: {}", structIdStr);

        if (isCommandAssemblySample(sampleType)) {
            placeCommandAssemblyAndAnalyze(player, structIdStr, sampleType, placementCommand);
            return;
        }

        // 1. 获取结构
        Optional<StructureTemplate> templateOpt = level.getStructureManager().get(id);
        if (templateOpt.isEmpty()) {
            String errorMsg = "Error: Structure not found: " + structIdStr;
            player.sendSystemMessage(Component.literal("§c" + errorMsg));
            LOGGER.error("[TerraSense] " + errorMsg);
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMeta(
                    StructureMetadata.failed(structIdStr, sampleType, errorMsg)
            ));
            return;
        }
        StructureTemplate template = templateOpt.get();
        Vec3i size = template.getSize();

        // 2. 清理场地并放置底部白色混凝土 (方便抠图)
        if (isAutotestSample(sampleType)) {
            clearAutotestStage(level);
        } else {
            clearLocalStage(level, size);
        }

        // 4. 放置结构
        StructurePlaceSettings settings = new StructurePlaceSettings();
        template.placeInWorld(level, ORIGIN, ORIGIN, settings, level.getRandom(), 2);
        LOGGER.info("[TerraSense] Structure placed at {}", ORIGIN);

        // 5. 分析数据 & 控制台输出
        AnalysisResult analysis = analyzePlacedBlocks(
                level,
                ORIGIN,
                ORIGIN.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1),
                ORIGIN,
                false
        );

        player.sendSystemMessage(Component.literal("§aStructure analyzed! Check console for sockets. Teleporting..."));

        // 6. 发回元数据给客户端，触发截图流程
        StructureMetadata meta = StructureMetadata.success(
                structIdStr,
                sampleType,
                size.getX(),
                size.getY(),
                size.getZ(),
                analysis.palette,
                analysis.jigsawList
        );
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMeta(meta));
    }

    private static void placeCommandAssemblyAndAnalyze(ServerPlayer player, String structIdStr, String sampleType, String placementCommand) {
        ServerLevel level = player.serverLevel();
        String command = normalizeAssemblyCommand(structIdStr, sampleType, placementCommand);
        LOGGER.info("[TerraSense] Request received to place command assembly: {} ({}) via {}", structIdStr, sampleType, command);

        AssemblyScanPlan scanPlan = assemblyScanPlan(level, sampleType);
        BaselineSnapshot baseline = isStructureAssemblySample(sampleType)
                ? captureBaseline(level, scanPlan.scanMin, scanPlan.scanMax)
                : null;

        CommandSourceStack source = player.createCommandSourceStack()
                .withPermission(4)
                .withSuppressedOutput()
                .withPosition(Vec3.atLowerCornerOf(scanPlan.commandAnchor))
                .withLevel(level);

        int result;
        try {
            result = level.getServer().getCommands().performPrefixedCommand(source, command);
        } catch (Exception e) {
            String errorMsg = "Error: " + commandAssemblyLabel(sampleType) + " command failed: " + e.getMessage();
            player.sendSystemMessage(Component.literal("§c" + errorMsg));
            LOGGER.error("[TerraSense] " + errorMsg, e);
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMeta(
                    StructureMetadata.failed(structIdStr, sampleType, errorMsg)
            ));
            return;
        }

        if (result <= 0) {
            String errorMsg = commandAssemblyFailureMessage(sampleType, command);
            player.sendSystemMessage(Component.literal("§c" + errorMsg));
            LOGGER.error("[TerraSense] " + errorMsg);
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMeta(
                    StructureMetadata.failed(structIdStr, sampleType, errorMsg)
            ));
            return;
        }

        clearTransientEntities(level, scanPlan.entityBox);

        Bounds bounds = baseline == null
                ? findGeneratedBounds(level, scanPlan.scanMin, scanPlan.scanMax, true)
                : findChangedGeneratedBounds(level, scanPlan.scanMin, scanPlan.scanMax, baseline);
        if (bounds == null) {
            String errorMsg = "Error: " + commandAssemblyLabel(sampleType) + " produced no scannable blocks: " + command;
            player.sendSystemMessage(Component.literal("§c" + errorMsg));
            LOGGER.error("[TerraSense] " + errorMsg);
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMeta(
                    StructureMetadata.failed(structIdStr, sampleType, errorMsg)
            ));
            return;
        }

        AnalysisResult analysis = baseline == null
                ? analyzePlacedBlocks(level, bounds.min, bounds.max, bounds.min, true)
                : analyzeChangedPlacedBlocks(level, bounds.min, bounds.max, bounds.min, baseline);
        player.sendSystemMessage(Component.literal("§a" + commandAssemblyLabel(sampleType) + " analyzed! Check Studio workspace."));

        StructureMetadata meta = StructureMetadata.success(
                structIdStr,
                sampleType,
                bounds.width(),
                bounds.height(),
                bounds.depth(),
                bounds.min.getX() - scanPlan.commandAnchor.getX(),
                bounds.min.getY() - scanPlan.commandAnchor.getY(),
                bounds.min.getZ() - scanPlan.commandAnchor.getZ(),
                scanPlan.commandAnchor.getX() - ORIGIN.getX(),
                scanPlan.commandAnchor.getY() - ORIGIN.getY(),
                scanPlan.commandAnchor.getZ() - ORIGIN.getZ(),
                analysis.palette,
                analysis.jigsawList,
                command
        );
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMeta(meta));
    }

    private static boolean isAutotestSample(String sampleType) {
        return sampleType != null && !sampleType.isBlank() && !"manual".equals(sampleType);
    }

    private static boolean isJigsawAssemblySample(String sampleType) {
        return SAMPLE_JIGSAW_ASSEMBLY.equals(sampleType);
    }

    private static boolean isStructureAssemblySample(String sampleType) {
        return SAMPLE_STRUCTURE_ASSEMBLY.equals(sampleType);
    }

    private static boolean isCommandAssemblySample(String sampleType) {
        return isJigsawAssemblySample(sampleType) || isStructureAssemblySample(sampleType);
    }

    private static String normalizeAssemblyCommand(String sourceId, String sampleType, String placementCommand) {
        String command = placementCommand == null ? "" : placementCommand.trim();
        if (command.startsWith("/")) {
            command = command.substring(1);
        }
        if (!command.isBlank()) {
            return command;
        }
        if (isJigsawAssemblySample(sampleType)) {
            return "place jigsaw " + sourceId + " minecraft:town_centers 7";
        }
        return "place structure " + sourceId;
    }

    private static String commandAssemblyLabel(String sampleType) {
        return isStructureAssemblySample(sampleType) ? "Structure assembly" : "Jigsaw assembly";
    }

    private static String commandAssemblyFailureMessage(String sampleType, String command) {
        if (isStructureAssemblySample(sampleType)) {
            return "Error: Structure assembly command returned no placed pieces: " + command
                    + ". The structure id may not exist in the worldgen structure registry.";
        }
        return "Error: Jigsaw assembly command returned no placed pieces: " + command
                + ". The target may not exist in the selected start pool; leave target blank in /ts_jigsaw_ui for auto target.";
    }

    private static AssemblyScanPlan assemblyScanPlan(ServerLevel level, String sampleType) {
        if (isStructureAssemblySample(sampleType)) {
            BlockPos commandAnchor = structureAssemblySurfaceAnchor(level);
            clearStructureAssemblyStage(level, commandAnchor);
            int minY = clampY(level, commandAnchor.getY() - STRUCTURE_ASSEMBLY_SCAN_DOWN);
            int maxY = clampY(level, commandAnchor.getY() + STRUCTURE_ASSEMBLY_SCAN_UP);
            BlockPos scanMin = new BlockPos(
                    ORIGIN.getX() - ASSEMBLY_CLEAR_HORIZONTAL_RADIUS,
                    minY,
                    ORIGIN.getZ() - ASSEMBLY_CLEAR_HORIZONTAL_RADIUS
            );
            BlockPos scanMax = new BlockPos(
                    ORIGIN.getX() + ASSEMBLY_CLEAR_HORIZONTAL_RADIUS,
                    maxY,
                    ORIGIN.getZ() + ASSEMBLY_CLEAR_HORIZONTAL_RADIUS
            );
            AABB entityBox = boxFrom(scanMin, scanMax);
            LOGGER.info("[TerraSense] Structure assembly surface scan prepared: anchor={}, scan={} -> {}",
                    commandAnchor.toShortString(), scanMin.toShortString(), scanMax.toShortString());
            return new AssemblyScanPlan(commandAnchor, scanMin, scanMax, entityBox);
        }

        clearAssemblyStage(level);
        BlockPos scanMin = ORIGIN.offset(-ASSEMBLY_CLEAR_HORIZONTAL_RADIUS, -ASSEMBLY_CLEAR_DOWN, -ASSEMBLY_CLEAR_HORIZONTAL_RADIUS);
        BlockPos scanMax = ORIGIN.offset(ASSEMBLY_CLEAR_HORIZONTAL_RADIUS, ASSEMBLY_CLEAR_UP, ASSEMBLY_CLEAR_HORIZONTAL_RADIUS);
        return new AssemblyScanPlan(ORIGIN, scanMin, scanMax, boxFrom(scanMin, scanMax));
    }

    private static BlockPos structureAssemblySurfaceAnchor(ServerLevel level) {
        List<Integer> heights = new ArrayList<>();
        int ring = STRUCTURE_ASSEMBLY_SURFACE_SAMPLE_RING;
        int[] offsets = new int[]{-ring, 0, ring};
        for (int dx : offsets) {
            for (int dz : offsets) {
                if (Math.abs(dx) != ring && Math.abs(dz) != ring) {
                    continue;
                }
                heights.add(level.getHeight(Heightmap.Types.WORLD_SURFACE, ORIGIN.getX() + dx, ORIGIN.getZ() + dz));
            }
        }
        if (heights.isEmpty()) {
            heights.add(level.getHeight(Heightmap.Types.WORLD_SURFACE, ORIGIN.getX(), ORIGIN.getZ()));
        }
        Collections.sort(heights);
        int surfaceY = heights.get(heights.size() / 2);
        return new BlockPos(ORIGIN.getX(), clampY(level, surfaceY), ORIGIN.getZ());
    }

    private static void clearLocalStage(ServerLevel level, Vec3i size) {
        BlockPos endPos = ORIGIN.offset(size.getX() + 5, size.getY() + 5, size.getZ() + 5);
        BlockPos min = ORIGIN.offset(-5, -1, -5);
        fill(level, min, endPos, Blocks.AIR.defaultBlockState(), 2);
        fill(level, ORIGIN.offset(-10, -1, -10), ORIGIN.offset(size.getX() + 10, -1, size.getZ() + 10),
                Blocks.WHITE_CONCRETE.defaultBlockState(), 3);
        clearNonPlayerEntities(level, boxFrom(min, endPos));
    }

    private static void clearAutotestStage(ServerLevel level) {
        BlockPos min = ORIGIN.offset(-AUTOTEST_CLEAR_HORIZONTAL_RADIUS, -AUTOTEST_CLEAR_DOWN, -AUTOTEST_CLEAR_HORIZONTAL_RADIUS);
        BlockPos max = ORIGIN.offset(AUTOTEST_CLEAR_HORIZONTAL_RADIUS, AUTOTEST_CLEAR_UP, AUTOTEST_CLEAR_HORIZONTAL_RADIUS);
        fill(level, min, max, Blocks.AIR.defaultBlockState(), 2);
        fill(level, ORIGIN.offset(-AUTOTEST_FLOOR_RADIUS, -1, -AUTOTEST_FLOOR_RADIUS),
                ORIGIN.offset(AUTOTEST_FLOOR_RADIUS, -1, AUTOTEST_FLOOR_RADIUS),
                Blocks.WHITE_CONCRETE.defaultBlockState(), 3);
        clearNonPlayerEntities(level, boxFrom(min, max));
        LOGGER.info("[TerraSense] Autotest stage cleared: {} -> {}", min.toShortString(), max.toShortString());
    }

    private static void clearAssemblyStage(ServerLevel level) {
        BlockPos min = ORIGIN.offset(-ASSEMBLY_CLEAR_HORIZONTAL_RADIUS, -ASSEMBLY_CLEAR_DOWN, -ASSEMBLY_CLEAR_HORIZONTAL_RADIUS);
        BlockPos max = ORIGIN.offset(ASSEMBLY_CLEAR_HORIZONTAL_RADIUS, ASSEMBLY_CLEAR_UP, ASSEMBLY_CLEAR_HORIZONTAL_RADIUS);
        fill(level, min, max, Blocks.AIR.defaultBlockState(), 2);
        fill(level, ORIGIN.offset(-ASSEMBLY_FLOOR_RADIUS, -1, -ASSEMBLY_FLOOR_RADIUS),
                ORIGIN.offset(ASSEMBLY_FLOOR_RADIUS, -1, ASSEMBLY_FLOOR_RADIUS),
                Blocks.WHITE_CONCRETE.defaultBlockState(), 3);
        clearNonPlayerEntities(level, boxFrom(
                new BlockPos(min.getX(), level.getMinBuildHeight(), min.getZ()),
                new BlockPos(max.getX(), level.getMaxBuildHeight() - 1, max.getZ())
        ));
        LOGGER.info("[TerraSense] Assembly stage cleared: {} -> {}", min.toShortString(), max.toShortString());
    }

    private static void clearStructureAssemblyStage(ServerLevel level, BlockPos commandAnchor) {
        BlockPos min = new BlockPos(
                ORIGIN.getX() - ASSEMBLY_CLEAR_HORIZONTAL_RADIUS,
                clampY(level, commandAnchor.getY()),
                ORIGIN.getZ() - ASSEMBLY_CLEAR_HORIZONTAL_RADIUS
        );
        BlockPos max = new BlockPos(
                ORIGIN.getX() + ASSEMBLY_CLEAR_HORIZONTAL_RADIUS,
                clampY(level, commandAnchor.getY() + STRUCTURE_ASSEMBLY_SCAN_UP),
                ORIGIN.getZ() + ASSEMBLY_CLEAR_HORIZONTAL_RADIUS
        );
        fill(level, min, max, Blocks.AIR.defaultBlockState(), 2);
        clearNonPlayerEntities(level, boxFrom(
                new BlockPos(min.getX(), level.getMinBuildHeight(), min.getZ()),
                new BlockPos(max.getX(), level.getMaxBuildHeight() - 1, max.getZ())
        ));
        LOGGER.info("[TerraSense] Structure assembly surface stage cleared: {} -> {}", min.toShortString(), max.toShortString());
    }

    private static Bounds findGeneratedBounds(ServerLevel level, BlockPos min, BlockPos max, boolean ignoreStageFloor) {
        BoundsAccumulator bounds = new BoundsAccumulator();
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            BlockState state = level.getBlockState(p);
            if (isScannableBlock(p, state, ignoreStageFloor)) {
                bounds.include(p);
            }
        }
        return bounds.toBounds();
    }

    private static Bounds findChangedGeneratedBounds(ServerLevel level, BlockPos min, BlockPos max, BaselineSnapshot baseline) {
        BoundsAccumulator bounds = new BoundsAccumulator();
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            BlockState state = level.getBlockState(p);
            if (isChangedScannableBlock(p, state, baseline)) {
                bounds.include(p);
            }
        }
        return bounds.toBounds();
    }

    private static AnalysisResult analyzePlacedBlocks(ServerLevel level, BlockPos min, BlockPos max, BlockPos localOrigin, boolean ignoreStageFloor) {
        Map<String, Integer> palette = new HashMap<>();
        List<StructureMetadata.JigsawInfo> jigsawList = new ArrayList<>();

        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            BlockState state = level.getBlockState(p);
            if (!isScannableBlock(p, state, ignoreStageFloor)) {
                continue;
            }

            String key = state.getBlock().getDescriptionId();
            palette.put(key, palette.getOrDefault(key, 0) + 1);

            if (state.is(Blocks.JIGSAW)) {
                BlockEntity be = level.getBlockEntity(p);
                if (be instanceof JigsawBlockEntity) {
                    jigsawList.add(readJigsawInfo(p, localOrigin, state, be));
                }
            }
        }

        return new AnalysisResult(palette, jigsawList);
    }

    private static AnalysisResult analyzeChangedPlacedBlocks(ServerLevel level, BlockPos min, BlockPos max, BlockPos localOrigin, BaselineSnapshot baseline) {
        Map<String, Integer> palette = new HashMap<>();
        List<StructureMetadata.JigsawInfo> jigsawList = new ArrayList<>();

        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            BlockState state = level.getBlockState(p);
            if (!isChangedScannableBlock(p, state, baseline)) {
                continue;
            }

            String key = state.getBlock().getDescriptionId();
            palette.put(key, palette.getOrDefault(key, 0) + 1);

            if (state.is(Blocks.JIGSAW)) {
                BlockEntity be = level.getBlockEntity(p);
                if (be instanceof JigsawBlockEntity) {
                    jigsawList.add(readJigsawInfo(p, localOrigin, state, be));
                }
            }
        }

        return new AnalysisResult(palette, jigsawList);
    }

    private static BaselineSnapshot captureBaseline(ServerLevel level, BlockPos min, BlockPos max) {
        Map<Long, BlockState> nonAirStates = new HashMap<>();
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            BlockState state = level.getBlockState(p);
            if (!state.isAir() && !state.is(Blocks.STRUCTURE_VOID)) {
                nonAirStates.put(p.asLong(), state);
            }
        }
        LOGGER.info("[TerraSense] Captured structure assembly surface baseline: {} non-air blocks", nonAirStates.size());
        return new BaselineSnapshot(nonAirStates);
    }

    private static boolean isScannableBlock(BlockPos pos, BlockState state, boolean ignoreStageFloor) {
        if (state.isAir() || state.is(Blocks.STRUCTURE_VOID)) {
            return false;
        }
        return !ignoreStageFloor || pos.getY() != ORIGIN.getY() - 1 || !state.is(Blocks.WHITE_CONCRETE);
    }

    private static boolean isChangedScannableBlock(BlockPos pos, BlockState state, BaselineSnapshot baseline) {
        if (state.isAir() || state.is(Blocks.STRUCTURE_VOID)) {
            return false;
        }
        BlockState previous = baseline.nonAirStates.get(pos.asLong());
        return previous == null || !previous.equals(state);
    }

    private static StructureMetadata.JigsawInfo readJigsawInfo(BlockPos pos, BlockPos localOrigin, BlockState state, BlockEntity be) {
        String name = "unknown";
        String target = "unknown";
        String pool = "";
        String joint = "";
        String finalState = "";
        String orientationRaw = state.getValue(JigsawBlock.ORIENTATION).toString();
        Direction front = JigsawBlock.getFrontFacing(state);
        Direction top = JigsawBlock.getTopFacing(state);

        try {
            CompoundTag tag = be.saveWithoutMetadata();
            if (tag.contains("name")) name = tag.getString("name");
            if (tag.contains("target")) target = tag.getString("target");
            if (tag.contains("pool")) pool = tag.getString("pool");
            if (tag.contains("joint")) joint = tag.getString("joint");
            if (tag.contains("final_state")) finalState = tag.getString("final_state");
        } catch (Exception ignored) {}

        BlockPos relativePos = pos.subtract(localOrigin);

        LOGGER.info("[TerraSense] Found Jigsaw Socket at {}: Name='{}', Target='{}', Pool='{}', Orientation='{}', Front='{}', Top='{}'",
                pos.toShortString(), name, target, pool, orientationRaw, front.getName(), top.getName());

        return new StructureMetadata.JigsawInfo(
                name,
                target,
                pool,
                orientationRaw,
                front.getName(),
                top.getName(),
                joint,
                finalState,
                relativePos
        );
    }

    private static void fill(ServerLevel level, BlockPos min, BlockPos max, BlockState state, int flags) {
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            if (!level.getBlockState(p).equals(state)) {
                level.setBlock(p, state, flags);
            }
        }
    }

    private static AABB boxFrom(BlockPos min, BlockPos max) {
        return new AABB(
                min.getX(),
                min.getY(),
                min.getZ(),
                max.getX() + 1.0,
                max.getY() + 1.0,
                max.getZ() + 1.0
        );
    }

    private static int clampY(ServerLevel level, int y) {
        return Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, y));
    }

    private static void clearNonPlayerEntities(ServerLevel level, AABB box) {
        int removed = 0;
        for (Entity entity : level.getEntities((Entity) null, box, entity -> !(entity instanceof ServerPlayer))) {
            entity.discard();
            removed++;
        }
        if (removed > 0) {
            LOGGER.info("[TerraSense] Cleared {} non-player entities from stage", removed);
        }
    }

    private static void clearTransientEntities(ServerLevel level, AABB box) {
        int removed = 0;
        for (Entity entity : level.getEntities((Entity) null, box, entity -> entity instanceof ItemEntity || entity instanceof Mob)) {
            entity.discard();
            removed++;
        }
        if (removed > 0) {
            LOGGER.info("[TerraSense] Cleared {} transient entities after placement", removed);
        }
    }

    private record AnalysisResult(Map<String, Integer> palette, List<StructureMetadata.JigsawInfo> jigsawList) {}

    private record AssemblyScanPlan(BlockPos commandAnchor, BlockPos scanMin, BlockPos scanMax, AABB entityBox) {}

    private record BaselineSnapshot(Map<Long, BlockState> nonAirStates) {}

    private record Bounds(BlockPos min, BlockPos max) {
        int width() {
            return max.getX() - min.getX() + 1;
        }

        int height() {
            return max.getY() - min.getY() + 1;
        }

        int depth() {
            return max.getZ() - min.getZ() + 1;
        }
    }

    private static class BoundsAccumulator {
        private int minX = Integer.MAX_VALUE;
        private int minY = Integer.MAX_VALUE;
        private int minZ = Integer.MAX_VALUE;
        private int maxX = Integer.MIN_VALUE;
        private int maxY = Integer.MIN_VALUE;
        private int maxZ = Integer.MIN_VALUE;

        void include(BlockPos pos) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }

        Bounds toBounds() {
            if (minX == Integer.MAX_VALUE) {
                return null;
            }
            return new Bounds(new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ));
        }
    }
}
