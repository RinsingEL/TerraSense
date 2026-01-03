//package com.rin.terrasense.event;
//
//import com.rin.terrasense.TerraSense;
//import com.rin.terrasense.client.screen.StructureExportScreen;
//import com.rin.terrasense.utils.StructureDiscovery;
//import net.minecraft.client.Minecraft;
//import net.minecraft.client.server.IntegratedServer;
//import net.minecraft.commands.Commands;
//import net.minecraft.network.chat.Component;
//import net.minecraftforge.api.distmarker.Dist;
//import net.minecraftforge.client.event.RegisterClientCommandsEvent;
//import net.minecraftforge.eventbus.api.SubscribeEvent;
//import net.minecraftforge.fml.common.Mod;
//
//import java.util.List;
//
//@Mod.EventBusSubscriber(modid = TerraSense.MODID, value = Dist.CLIENT)
//public class ClientEvents {
//
//    @SubscribeEvent
//    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
//        event.getDispatcher().register(Commands.literal("ts_ui")
//                .executes(context -> {
//                    Minecraft mc = Minecraft.getInstance();
//
//                    // 1. 获取集成服务端 (Integrated Server)
//                    // 你的 StructureDiscovery 需要 ServerLevel，这只在单人游戏(或局域网主机)中存在
//                    IntegratedServer server = mc.getSingleplayerServer();
//
//                    if (server == null) {
//                        context.getSource().sendFailure(Component.literal("§cError: This command only works in Singleplayer (Integrated Server)!"));
//                        return 0;
//                    }
//
//                    // 发送反馈
//                    context.getSource().sendSystemMessage(Component.literal("§eScanning structures... This may take a moment."));
//
//                    // 2. 执行扫描 (在主线程执行，可能会有一瞬间卡顿，考虑到是工具类Mod可以接受)
//                    // server.overworld() 获取主世界的 ServerLevel
//                    try {
//                        List<StructureDiscovery.StructureInfo> structures = StructureDiscovery.scanAllStructures(server.overworld());
//
//                        if (structures.isEmpty()) {
//                            context.getSource().sendFailure(Component.literal("§cNo structures found in data packs."));
//                            return 0;
//                        }
//
//                        // 3. 打开 GUI
//                        // setScreen 必须在客户端主线程执行
//                        mc.execute(() -> {
//                            mc.setScreen(new StructureExportScreen(null, structures));
//                        });
//
//                        return 1;
//                    } catch (Exception e) {
//                        context.getSource().sendFailure(Component.literal("§cScan failed: " + e.getMessage()));
//                        e.printStackTrace();
//                        return 0;
//                    }
//                })
//        );
//    }
//}