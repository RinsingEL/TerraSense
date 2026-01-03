package com.rin.terrasense.network;

import com.rin.terrasense.server.StructurePlacer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class PacketRequestScan {
    private final String structureId;

    public PacketRequestScan(String structureId) {
        this.structureId = structureId;
    }

    public static void encode(PacketRequestScan msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.structureId);
    }

    public static PacketRequestScan decode(FriendlyByteBuf buf) {
        return new PacketRequestScan(buf.readUtf());
    }

    public static void handle(PacketRequestScan msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            // 在主线程执行服务端逻辑
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                StructurePlacer.placeAndAnalyze(player, msg.structureId);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}