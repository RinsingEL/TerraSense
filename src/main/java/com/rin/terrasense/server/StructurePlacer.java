package com.rin.terrasense.server;

import com.mojang.logging.LogUtils; // 新增：日志工具
import com.rin.terrasense.data.StructureMetadata;
import com.rin.terrasense.network.PacketHandler;
import com.rin.terrasense.network.PacketSyncMeta;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.JigsawBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger; // 新增：日志接口

import java.util.*;

@SuppressWarnings("ALL")
public class StructurePlacer {
    // 引入日志记录器
    private static final Logger LOGGER = LogUtils.getLogger();

    // 固定的拍摄生成点
    public static final BlockPos ORIGIN = new BlockPos(0, 300, 0);
    private static final int AUTOTEST_CLEAR_HORIZONTAL_RADIUS = 96;
    private static final int AUTOTEST_CLEAR_DOWN = 8;
    private static final int AUTOTEST_CLEAR_UP = 80;
    private static final int AUTOTEST_FLOOR_RADIUS = 72;

    public static void placeAndAnalyze(ServerPlayer player, String structIdStr) {
        placeAndAnalyze(player, structIdStr, "manual");
    }

    public static void placeAndAnalyze(ServerPlayer player, String structIdStr, String sampleType) {
        ServerLevel level = player.serverLevel();
        ResourceLocation id = new ResourceLocation(structIdStr);

        LOGGER.info("[TerraSense] Request received to place structure: {}", structIdStr);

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
        Map<String, Integer> palette = new HashMap<>();
        List<StructureMetadata.JigsawInfo> jigsawList = new ArrayList<>();

        BlockPos.betweenClosedStream(ORIGIN, ORIGIN.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1)).forEach(p -> {
            BlockState state = level.getBlockState(p);
            if (!state.isAir() && !state.is(Blocks.STRUCTURE_VOID)) {
                String key = state.getBlock().getDescriptionId();
                palette.put(key, palette.getOrDefault(key, 0) + 1);
            }

            if (state.is(Blocks.JIGSAW)) {
                BlockEntity be = level.getBlockEntity(p);
                if (be instanceof JigsawBlockEntity) {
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

                    BlockPos relativePos = p.subtract(ORIGIN);

                    jigsawList.add(new StructureMetadata.JigsawInfo(
                            name,
                            target,
                            pool,
                            orientationRaw,
                            front.getName(),
                            top.getName(),
                            joint,
                            finalState,
                            relativePos
                    ));

                    LOGGER.info("[TerraSense] Found Jigsaw Socket at {}: Name='{}', Target='{}', Pool='{}', Orientation='{}', Front='{}', Top='{}'",
                            p.toShortString(), name, target, pool, orientationRaw, front.getName(), top.getName());
                }
            }
        });

        player.sendSystemMessage(Component.literal("§aStructure analyzed! Check console for sockets. Teleporting..."));

        // 6. 发回元数据给客户端，触发截图流程
        StructureMetadata meta = StructureMetadata.success(structIdStr, sampleType, size.getX(), size.getY(), size.getZ(), palette, jigsawList);
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMeta(meta));
    }

    private static boolean isAutotestSample(String sampleType) {
        return sampleType != null && !sampleType.isBlank() && !"manual".equals(sampleType);
    }

    private static void clearLocalStage(ServerLevel level, Vec3i size) {
        BlockPos endPos = ORIGIN.offset(size.getX() + 5, size.getY() + 5, size.getZ() + 5);
        fill(level, ORIGIN.offset(-5, -1, -5), endPos, Blocks.AIR.defaultBlockState(), 2);
        fill(level, ORIGIN.offset(-10, -1, -10), ORIGIN.offset(size.getX() + 10, -1, size.getZ() + 10),
                Blocks.WHITE_CONCRETE.defaultBlockState(), 3);
    }

    private static void clearAutotestStage(ServerLevel level) {
        BlockPos min = ORIGIN.offset(-AUTOTEST_CLEAR_HORIZONTAL_RADIUS, -AUTOTEST_CLEAR_DOWN, -AUTOTEST_CLEAR_HORIZONTAL_RADIUS);
        BlockPos max = ORIGIN.offset(AUTOTEST_CLEAR_HORIZONTAL_RADIUS, AUTOTEST_CLEAR_UP, AUTOTEST_CLEAR_HORIZONTAL_RADIUS);
        fill(level, min, max, Blocks.AIR.defaultBlockState(), 2);
        fill(level, ORIGIN.offset(-AUTOTEST_FLOOR_RADIUS, -1, -AUTOTEST_FLOOR_RADIUS),
                ORIGIN.offset(AUTOTEST_FLOOR_RADIUS, -1, AUTOTEST_FLOOR_RADIUS),
                Blocks.WHITE_CONCRETE.defaultBlockState(), 3);
        LOGGER.info("[TerraSense] Autotest stage cleared: {} -> {}", min.toShortString(), max.toShortString());
    }

    private static void fill(ServerLevel level, BlockPos min, BlockPos max, BlockState state, int flags) {
        for (BlockPos p : BlockPos.betweenClosed(min, max)) {
            if (!level.getBlockState(p).equals(state)) {
                level.setBlock(p, state, flags);
            }
        }
    }
}
