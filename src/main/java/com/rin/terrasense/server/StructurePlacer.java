package com.rin.terrasense.server;

import com.mojang.logging.LogUtils; // 新增：日志工具
import com.rin.terrasense.data.StructureMetadata;
import com.rin.terrasense.network.PacketHandler;
import com.rin.terrasense.network.PacketSyncMeta;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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

    public static void placeAndAnalyze(ServerPlayer player, String structIdStr) {
        ServerLevel level = player.serverLevel();
        ResourceLocation id = new ResourceLocation(structIdStr);

        LOGGER.info("[TerraSense] Request received to place structure: {}", structIdStr);

        // 1. 获取结构
        Optional<StructureTemplate> templateOpt = level.getStructureManager().get(id);
        if (templateOpt.isEmpty()) {
            String errorMsg = "Error: Structure not found: " + structIdStr;
            player.sendSystemMessage(Component.literal("§c" + errorMsg));
            LOGGER.error("[TerraSense] " + errorMsg);
            return;
        }
        StructureTemplate template = templateOpt.get();
        Vec3i size = template.getSize();

        // 2. 清理场地 (简单填充空气)
        BlockPos endPos = ORIGIN.offset(size.getX() + 5, size.getY() + 5, size.getZ() + 5);
        for (BlockPos p : BlockPos.betweenClosed(ORIGIN.offset(-5, -1, -5), endPos)) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        }

        // 3. 放置底部白色混凝土 (方便抠图)
        for (BlockPos p : BlockPos.betweenClosed(ORIGIN.offset(-10, -1, -10), ORIGIN.offset(size.getX()+10, -1, size.getZ()+10))) {
            level.setBlock(p, Blocks.WHITE_CONCRETE.defaultBlockState(), 3);
        }

        // 4. 放置结构
        StructurePlaceSettings settings = new StructurePlaceSettings();
        template.placeInWorld(level, ORIGIN, ORIGIN, settings, level.getRandom(), 2);
        LOGGER.info("[TerraSense] Structure placed at {}", ORIGIN);

        // 5. 分析数据 & 控制台输出
        Map<String, Integer> palette = new HashMap<>();
        List<StructureMetadata.JigsawInfo> jigsawList = new ArrayList<>(); // 【新增】

        BlockPos.betweenClosedStream(ORIGIN, ORIGIN.offset(size.getX(), size.getY(), size.getZ())).forEach(p -> {
            BlockState state = level.getBlockState(p);
            // ... Palette 统计保持不变 ...

            // 检测拼图方块
            if (state.is(Blocks.JIGSAW)) {
                BlockEntity be = level.getBlockEntity(p);
                if (be instanceof JigsawBlockEntity) {
                    String name = "unknown";
                    String target = "unknown";
                    String pool = "";
                    String facing = state.getValue(net.minecraft.world.level.block.JigsawBlock.ORIENTATION).toString();

                    try {
                        CompoundTag tag = be.saveWithoutMetadata();
                        if (tag.contains("name")) name = tag.getString("name");
                        if (tag.contains("target")) target = tag.getString("target");
                        if (tag.contains("pool")) pool = tag.getString("pool");
                    } catch (Exception ignored) {}

                    // 计算相对坐标
                    BlockPos relativePos = p.subtract(ORIGIN);

                    // 【新增】添加到列表
                    jigsawList.add(new StructureMetadata.JigsawInfo(name, target, pool, facing, relativePos));

                    LOGGER.info("Jigsaw found: {} -> {} (pool={})", name, target, pool);
                }
            }
        });

        // 遍历所有方块
        BlockPos.betweenClosedStream(ORIGIN, ORIGIN.offset(size.getX(), size.getY(), size.getZ())).forEach(p -> {
            BlockState state = level.getBlockState(p);

            // 统计 Palette
            if (!state.isAir() && !state.is(Blocks.STRUCTURE_VOID)) {
                String key = state.getBlock().getDescriptionId();
                palette.put(key, palette.getOrDefault(key, 0) + 1);
            }

            // 检测拼图方块并输出日志
            if (state.is(Blocks.JIGSAW)) {
                BlockEntity be = level.getBlockEntity(p);
                if (be instanceof JigsawBlockEntity) {
                    // 读取 NBT 数据
                    String name = "unknown";
                    String target = "unknown";
                    String pool = "";
                    String facing = state.getValue(net.minecraft.world.level.block.JigsawBlock.ORIENTATION).toString();

                    try {
                        CompoundTag tag = be.saveWithoutMetadata();
                        if (tag.contains("name")) name = tag.getString("name");
                        if (tag.contains("target")) target = tag.getString("target");
                        if (tag.contains("pool")) pool = tag.getString("pool");
                    } catch (Exception ignored) {}

                    // --- 核心修改：直接打印到控制台，不再生成实体 ---
                    LOGGER.info("[TerraSense] Found Jigsaw Socket at {}: Name='{}', Target='{}', Pool='{}', Facing='{}'",
                            p.toShortString(), name, target, pool, facing);
                }
            }
        });

        player.sendSystemMessage(Component.literal("§aStructure analyzed! Check console for sockets. Teleporting..."));

        // 6. 发回元数据给客户端，触发截图流程
        StructureMetadata meta = new StructureMetadata(structIdStr, size.getX(), size.getY(), size.getZ(), palette, jigsawList);
        PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> player), new PacketSyncMeta(meta));
    }
}
