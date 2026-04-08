package com.rin.terrasense.data;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class StructureMetadata {
    public final String structureId;
    public final int width;
    public final int height;
    public final int depth;
    public final Map<String, Integer> palette;
    // 【新增】存储拼图方块列表
    public final List<JigsawInfo> jigsaws;

    public StructureMetadata(String structureId, int width, int height, int depth,
                             Map<String, Integer> palette, List<JigsawInfo> jigsaws) {
        this.structureId = structureId;
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.palette = palette;
        this.jigsaws = jigsaws;
    }

    public void writeToBuf(FriendlyByteBuf buf) {
        buf.writeUtf(structureId);
        buf.writeInt(width);
        buf.writeInt(height);
        buf.writeInt(depth);

        // 写入 Palette
        buf.writeInt(palette.size());
        palette.forEach((k, v) -> {
            buf.writeUtf(k);
            buf.writeInt(v);
        });

        // 【新增】写入 Jigsaws
        buf.writeInt(jigsaws.size());
        for (JigsawInfo info : jigsaws) {
            info.write(buf);
        }
    }

    public static StructureMetadata readFromBuf(FriendlyByteBuf buf) {
        String id = buf.readUtf();
        int w = buf.readInt();
        int h = buf.readInt();
        int d = buf.readInt();

        // 读取 Palette
        int pSize = buf.readInt();
        Map<String, Integer> p = new HashMap<>();
        for (int i = 0; i < pSize; i++) {
            p.put(buf.readUtf(), buf.readInt());
        }

        // 【新增】读取 Jigsaws
        int jSize = buf.readInt();
        List<JigsawInfo> j = new ArrayList<>();
        for (int i = 0; i < jSize; i++) {
            j.add(JigsawInfo.read(buf));
        }

        return new StructureMetadata(id, w, h, d, p, j);
    }

    // --- 内部数据类 ---
    public static class JigsawInfo {
        public final String name;
        public final String targetPool;
        public final String pool;
        public final String facing;
        public final BlockPos pos; // 相对坐标

        public JigsawInfo(String name, String targetPool, String pool, String facing, BlockPos pos) {
            this.name = name;
            this.targetPool = targetPool;
            this.pool = pool;
            this.facing = facing;
            this.pos = pos;
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(name);
            buf.writeUtf(targetPool);
            buf.writeUtf(pool);
            buf.writeUtf(facing);
            buf.writeBlockPos(pos);
        }

        public static JigsawInfo read(FriendlyByteBuf buf) {
            return new JigsawInfo(buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readBlockPos());
        }
    }
}
