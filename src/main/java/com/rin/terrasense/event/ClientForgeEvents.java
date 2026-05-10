package com.rin.terrasense.event;

import com.rin.terrasense.TerraSense;
import com.rin.terrasense.client.autotest.AutotestScanManager;
import com.rin.terrasense.client.scanner.AutoScanController;
import com.rin.terrasense.client.screen.StructureExportScreen;
import com.rin.terrasense.utils.StructureDiscovery;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent; // 确保导入这个
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

// 注意：这里没有 "bus = Bus.MOD"，默认监听 Forge 总线 (正确的)
@Mod.EventBusSubscriber(modid = TerraSense.MODID, value = Dist.CLIENT)
public class ClientForgeEvents {

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            AutoScanController.INSTANCE.tick(Minecraft.getInstance());
            AutotestScanManager.INSTANCE.tick(Minecraft.getInstance());
        }
    }

    // 【移到这里】注册客户端命令是 Forge 事件，不是 Mod 事件
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ts_ui")
                .executes(context -> {
                    Minecraft mc = Minecraft.getInstance();
                    IntegratedServer server = mc.getSingleplayerServer();

                    if (server == null) {
                        context.getSource().sendFailure(Component.literal("§cError: This command only works in Singleplayer!"));
                        return 0;
                    }

                    context.getSource().sendSystemMessage(Component.literal("§eScanning structures..."));

                    try {
                        List<StructureDiscovery.StructureInfo> structures = StructureDiscovery.scanAllStructures(server.overworld());

                        if (structures.isEmpty()) {
                            context.getSource().sendFailure(Component.literal("§cNo structures found."));
                            return 0;
                        }

                        mc.execute(() -> {
                            mc.setScreen(new StructureExportScreen(null, structures));
                        });
                        return 1;
                    } catch (Exception e) {
                        e.printStackTrace();
                        return 0;
                    }
                })
        );

        event.getDispatcher().register(Commands.literal("ts_autotest_scan")
                .executes(context -> {
                    boolean started = AutotestScanManager.INSTANCE.startDefaultSamples("command");
                    if (!started) {
                        context.getSource().sendFailure(Component.literal("§cError: This command only works in Singleplayer after world load."));
                        return 0;
                    }
                    context.getSource().sendSystemMessage(Component.literal("§aTerraSense autotest v1 queue started."));
                    return 1;
                })
        );
    }
}
