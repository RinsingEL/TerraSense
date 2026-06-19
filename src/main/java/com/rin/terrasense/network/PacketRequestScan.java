package com.rin.terrasense.network;

import com.rin.terrasense.server.StructurePlacer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class PacketRequestScan {
    private final String structureId;
    private final String sampleType;
    private final String placementCommand;

    public PacketRequestScan(String structureId) {
        this(structureId, "manual", "");
    }

    public PacketRequestScan(String structureId, String sampleType) {
        this(structureId, sampleType, "");
    }

    public PacketRequestScan(String structureId, String sampleType, String placementCommand) {
        this.structureId = structureId;
        this.sampleType = sampleType == null || sampleType.isBlank() ? "manual" : sampleType;
        this.placementCommand = placementCommand == null ? "" : placementCommand;
    }

    public static void encode(PacketRequestScan msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.structureId);
        buf.writeUtf(msg.sampleType);
        buf.writeUtf(msg.placementCommand);
    }

    public static PacketRequestScan decode(FriendlyByteBuf buf) {
        return new PacketRequestScan(buf.readUtf(), buf.readUtf(), buf.readUtf());
    }

    public static void handle(PacketRequestScan msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            // 在主线程执行服务端逻辑
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                StructurePlacer.placeAndAnalyze(player, msg.structureId, msg.sampleType, msg.placementCommand);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
