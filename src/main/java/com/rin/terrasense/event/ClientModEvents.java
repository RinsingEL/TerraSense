package com.rin.terrasense.event;

import com.rin.terrasense.TerraSense;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;

// 这里监听的是 Mod 总线 (用于 FMLClientSetupEvent 等)
@Mod.EventBusSubscriber(modid = TerraSense.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public class ClientModEvents {

    // 目前这里为空，因为 RegisterClientCommandsEvent 移走了
    // 以后可以在这里添加:
    // @SubscribeEvent
    // public static void onClientSetup(FMLClientSetupEvent event) { ... }
}