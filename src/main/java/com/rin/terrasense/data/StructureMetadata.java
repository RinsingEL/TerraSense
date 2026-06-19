package com.rin.terrasense.data;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class StructureMetadata {
    public final String structureId;
    public final String sampleType;
    public final int width;
    public final int height;
    public final int depth;
    public final int originOffsetX;
    public final int originOffsetY;
    public final int originOffsetZ;
    public final int commandAnchorOffsetX;
    public final int commandAnchorOffsetY;
    public final int commandAnchorOffsetZ;
    public final Map<String, Integer> palette;
    public final List<JigsawInfo> jigsaws;
    public final String error;
    public final String placementCommand;

    public StructureMetadata(String structureId, String sampleType, int width, int height, int depth,
                             Map<String, Integer> palette, List<JigsawInfo> jigsaws, String error) {
        this(structureId, sampleType, width, height, depth, 0, 0, 0, 0, 0, 0, palette, jigsaws, error, "");
    }

    public StructureMetadata(String structureId, String sampleType, int width, int height, int depth,
                             int originOffsetX, int originOffsetY, int originOffsetZ,
                             Map<String, Integer> palette, List<JigsawInfo> jigsaws, String error,
                             String placementCommand) {
        this(structureId, sampleType, width, height, depth,
                originOffsetX, originOffsetY, originOffsetZ,
                0, 0, 0,
                palette, jigsaws, error, placementCommand);
    }

    public StructureMetadata(String structureId, String sampleType, int width, int height, int depth,
                             int originOffsetX, int originOffsetY, int originOffsetZ,
                             int commandAnchorOffsetX, int commandAnchorOffsetY, int commandAnchorOffsetZ,
                             Map<String, Integer> palette, List<JigsawInfo> jigsaws, String error,
                             String placementCommand) {
        this.structureId = structureId;
        this.sampleType = sampleType == null || sampleType.isBlank() ? "manual" : sampleType;
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.originOffsetX = originOffsetX;
        this.originOffsetY = originOffsetY;
        this.originOffsetZ = originOffsetZ;
        this.commandAnchorOffsetX = commandAnchorOffsetX;
        this.commandAnchorOffsetY = commandAnchorOffsetY;
        this.commandAnchorOffsetZ = commandAnchorOffsetZ;
        this.palette = palette;
        this.jigsaws = jigsaws;
        this.error = error == null ? "" : error;
        this.placementCommand = placementCommand == null ? "" : placementCommand;
    }

    public static StructureMetadata success(String structureId, String sampleType, int width, int height, int depth,
                                            Map<String, Integer> palette, List<JigsawInfo> jigsaws) {
        return new StructureMetadata(structureId, sampleType, width, height, depth, palette, jigsaws, "");
    }

    public static StructureMetadata success(String structureId, String sampleType, int width, int height, int depth,
                                            int originOffsetX, int originOffsetY, int originOffsetZ,
                                            Map<String, Integer> palette, List<JigsawInfo> jigsaws,
                                            String placementCommand) {
        return success(
                structureId,
                sampleType,
                width,
                height,
                depth,
                originOffsetX,
                originOffsetY,
                originOffsetZ,
                0,
                0,
                0,
                palette,
                jigsaws,
                placementCommand
        );
    }

    public static StructureMetadata success(String structureId, String sampleType, int width, int height, int depth,
                                            int originOffsetX, int originOffsetY, int originOffsetZ,
                                            int commandAnchorOffsetX, int commandAnchorOffsetY, int commandAnchorOffsetZ,
                                            Map<String, Integer> palette, List<JigsawInfo> jigsaws,
                                            String placementCommand) {
        return new StructureMetadata(
                structureId,
                sampleType,
                width,
                height,
                depth,
                originOffsetX,
                originOffsetY,
                originOffsetZ,
                commandAnchorOffsetX,
                commandAnchorOffsetY,
                commandAnchorOffsetZ,
                palette,
                jigsaws,
                "",
                placementCommand
        );
    }

    public static StructureMetadata failed(String structureId, String sampleType, String error) {
        return new StructureMetadata(structureId, sampleType, 0, 0, 0, new HashMap<>(), new ArrayList<>(), error);
    }

    public boolean hasError() {
        return error != null && !error.isBlank();
    }

    public void writeToBuf(FriendlyByteBuf buf) {
        buf.writeUtf(structureId);
        buf.writeUtf(sampleType);
        buf.writeInt(width);
        buf.writeInt(height);
        buf.writeInt(depth);
        buf.writeInt(originOffsetX);
        buf.writeInt(originOffsetY);
        buf.writeInt(originOffsetZ);
        buf.writeInt(commandAnchorOffsetX);
        buf.writeInt(commandAnchorOffsetY);
        buf.writeInt(commandAnchorOffsetZ);

        buf.writeInt(palette.size());
        palette.forEach((k, v) -> {
            buf.writeUtf(k);
            buf.writeInt(v);
        });

        buf.writeInt(jigsaws.size());
        for (JigsawInfo info : jigsaws) {
            info.write(buf);
        }
        buf.writeUtf(error);
        buf.writeUtf(placementCommand);
    }

    public static StructureMetadata readFromBuf(FriendlyByteBuf buf) {
        String id = buf.readUtf();
        String sampleType = buf.readUtf();
        int w = buf.readInt();
        int h = buf.readInt();
        int d = buf.readInt();
        int originOffsetX = buf.readInt();
        int originOffsetY = buf.readInt();
        int originOffsetZ = buf.readInt();
        int commandAnchorOffsetX = buf.readInt();
        int commandAnchorOffsetY = buf.readInt();
        int commandAnchorOffsetZ = buf.readInt();

        int pSize = buf.readInt();
        Map<String, Integer> p = new HashMap<>();
        for (int i = 0; i < pSize; i++) {
            p.put(buf.readUtf(), buf.readInt());
        }

        int jSize = buf.readInt();
        List<JigsawInfo> j = new ArrayList<>();
        for (int i = 0; i < jSize; i++) {
            j.add(JigsawInfo.read(buf));
        }
        String error = buf.readUtf();
        String placementCommand = buf.readUtf();

        return new StructureMetadata(id, sampleType, w, h, d,
                originOffsetX, originOffsetY, originOffsetZ,
                commandAnchorOffsetX, commandAnchorOffsetY, commandAnchorOffsetZ,
                p, j, error, placementCommand);
    }

    public static class JigsawInfo {
        public final String name;
        public final String target;
        public final String pool;
        public final String orientationRaw;
        public final String front;
        public final String top;
        public final String joint;
        public final String finalState;
        public final BlockPos pos; // 相对坐标

        public JigsawInfo(String name, String target, String pool, String orientationRaw, String front, String top,
                          String joint, String finalState, BlockPos pos) {
            this.name = name;
            this.target = target;
            this.pool = pool;
            this.orientationRaw = orientationRaw;
            this.front = front;
            this.top = top;
            this.joint = joint;
            this.finalState = finalState;
            this.pos = pos;
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(name);
            buf.writeUtf(target);
            buf.writeUtf(pool);
            buf.writeUtf(orientationRaw);
            buf.writeUtf(front);
            buf.writeUtf(top);
            buf.writeUtf(joint);
            buf.writeUtf(finalState);
            buf.writeBlockPos(pos);
        }

        public static JigsawInfo read(FriendlyByteBuf buf) {
            return new JigsawInfo(
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readBlockPos()
            );
        }
    }
}
