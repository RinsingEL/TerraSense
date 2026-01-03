package com.rin.terrasense;

import com.rin.terrasense.network.PacketHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@SuppressWarnings("ALL")
@Mod("terrasense")
public class TerraSense {
    public static final String MODID = "terrasense";

    public TerraSense() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        // 注册通用设置 (网络初始化放在这)
        modEventBus.addListener(this::commonSetup);

        // 注册自身到 Forge 总线
        MinecraftForge.EVENT_BUS.register(this);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        // 初始化网络通道
        PacketHandler.register();
    }
}