package com.rin.terrasense.network;

import com.rin.terrasense.client.scanner.AutoScanController;
import com.rin.terrasense.data.StructureMetadata;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class PacketSyncMeta {
    private final StructureMetadata meta;

    public PacketSyncMeta(StructureMetadata meta) {
        this.meta = meta;
    }

    public static void encode(PacketSyncMeta msg, FriendlyByteBuf buf) {
        msg.meta.writeToBuf(buf); // 复用之前 Data 类的 write
    }

    public static PacketSyncMeta decode(FriendlyByteBuf buf) {
        return new PacketSyncMeta(StructureMetadata.readFromBuf(buf)); // 复用 Data 类的 read
    }

    public static void handle(PacketSyncMeta msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            // 在客户端主线程启动扫描流程
            // 必须使用 DistExecutor 或简单的类加载保护来防止服务端崩溃，但在此处 handle 仅在客户端触发
            AutoScanController.INSTANCE.startClientScan(msg.meta);
        });
        ctx.get().setPacketHandled(true);
    }
}