package com.rin.terrasense.network;

import com.rin.terrasense.TerraSense;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

@SuppressWarnings("ALL")
public class PacketHandler {
    private static final String PROTOCOL_VERSION = "1";
    public static final SimpleChannel INSTANCE = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(TerraSense.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    public static void register() {
        int id = 0;
        // 注册 C2S 包 (请求扫描)
        INSTANCE.registerMessage(id++, PacketRequestScan.class, PacketRequestScan::encode, PacketRequestScan::decode, PacketRequestScan::handle);
        // 注册 S2C 包 (同步数据)
        INSTANCE.registerMessage(id++, PacketSyncMeta.class, PacketSyncMeta::encode, PacketSyncMeta::decode, PacketSyncMeta::handle);
    }
}