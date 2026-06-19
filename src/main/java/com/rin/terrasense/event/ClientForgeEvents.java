package com.rin.terrasense.event;

import com.rin.terrasense.TerraSense;
import com.rin.terrasense.client.autotest.AutotestScanManager;
import com.rin.terrasense.client.scanner.AutoScanController;
import com.rin.terrasense.client.screen.JigsawAssemblyPoolScreen;
import com.rin.terrasense.client.screen.StructureAssemblyScreen;
import com.rin.terrasense.client.screen.StructureExportScreen;
import com.rin.terrasense.utils.JigsawPoolDiscovery;
import com.rin.terrasense.utils.StructureAssemblyDiscovery;
import com.rin.terrasense.utils.StructureDiscovery;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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

        event.getDispatcher().register(Commands.literal("ts_jigsaw_ui")
                .executes(context -> {
                    Minecraft mc = Minecraft.getInstance();
                    IntegratedServer server = mc.getSingleplayerServer();

                    if (server == null) {
                        context.getSource().sendFailure(Component.literal("§cError: This command only works in Singleplayer!"));
                        return 0;
                    }

                    context.getSource().sendSystemMessage(Component.literal("§eScanning jigsaw template pools..."));

                    server.execute(() -> {
                        try {
                            List<JigsawPoolDiscovery.PoolInfo> pools = JigsawPoolDiscovery.scanAllPools(server.overworld());

                            if (pools.isEmpty()) {
                                mc.execute(() -> context.getSource().sendFailure(Component.literal("§cNo jigsaw template pools found.")));
                                return;
                            }

                            mc.execute(() -> mc.setScreen(new JigsawAssemblyPoolScreen(null, pools)));
                        } catch (Exception e) {
                            e.printStackTrace();
                            mc.execute(() -> context.getSource().sendFailure(Component.literal("§cFailed to scan jigsaw template pools: " + e.getMessage())));
                        }
                    });
                    return 1;
                })
        );

        event.getDispatcher().register(Commands.literal("ts_structure_ui")
                .executes(context -> {
                    Minecraft mc = Minecraft.getInstance();
                    IntegratedServer server = mc.getSingleplayerServer();

                    if (server == null) {
                        context.getSource().sendFailure(Component.literal("§cError: This command only works in Singleplayer!"));
                        return 0;
                    }

                    context.getSource().sendSystemMessage(Component.literal("§eScanning configured structures..."));

                    server.execute(() -> {
                        try {
                            List<StructureAssemblyDiscovery.StructureInfo> structures = StructureAssemblyDiscovery.scanAllStructures(server.overworld());

                            if (structures.isEmpty()) {
                                mc.execute(() -> context.getSource().sendFailure(Component.literal("§cNo configured structures found.")));
                                return;
                            }

                            mc.execute(() -> mc.setScreen(new StructureAssemblyScreen(null, structures)));
                        } catch (Exception e) {
                            e.printStackTrace();
                            mc.execute(() -> context.getSource().sendFailure(Component.literal("§cFailed to scan configured structures: " + e.getMessage())));
                        }
                    });
                    return 1;
                })
        );

        event.getDispatcher().register(Commands.literal("ts_jigsaw_assembly_scan")
                .then(Commands.argument("start_pool", ResourceLocationArgument.id())
                        .executes(context -> startJigsawAssemblyScan(
                                ResourceLocationArgument.getId(context, "start_pool"),
                                ResourceLocation.fromNamespaceAndPath("minecraft", "town_centers"),
                                7,
                                context.getSource()
                        ))
                        .then(Commands.argument("target", ResourceLocationArgument.id())
                                .executes(context -> startJigsawAssemblyScan(
                                        ResourceLocationArgument.getId(context, "start_pool"),
                                        ResourceLocationArgument.getId(context, "target"),
                                        7,
                                        context.getSource()
                                ))
                                .then(Commands.argument("max_depth", IntegerArgumentType.integer(0, 20))
                                        .executes(context -> startJigsawAssemblyScan(
                                                ResourceLocationArgument.getId(context, "start_pool"),
                                                ResourceLocationArgument.getId(context, "target"),
                                                IntegerArgumentType.getInteger(context, "max_depth"),
                                                context.getSource()
                                        )))))
        );

        event.getDispatcher().register(Commands.literal("ts_structure_assembly_scan")
                .then(Commands.argument("structure_id", ResourceLocationArgument.id())
                        .executes(context -> startStructureAssemblyScan(
                                ResourceLocationArgument.getId(context, "structure_id"),
                                context.getSource()
                        )))
        );
    }

    private static int startJigsawAssemblyScan(ResourceLocation startPool, ResourceLocation target, int maxDepth, net.minecraft.commands.CommandSourceStack source) {
        boolean started = AutotestScanManager.INSTANCE.startJigsawAssembly(startPool, target.toString(), maxDepth, "command");
        if (!started) {
            source.sendFailure(Component.literal("§cError: This command only works in Singleplayer after world load."));
            return 0;
        }
        source.sendSystemMessage(Component.literal("§aTerraSense jigsaw assembly scan started: " + startPool));
        return 1;
    }

    private static int startStructureAssemblyScan(ResourceLocation structureId, net.minecraft.commands.CommandSourceStack source) {
        boolean started = AutotestScanManager.INSTANCE.startStructureAssembly(structureId, "command");
        if (!started) {
            source.sendFailure(Component.literal("§cError: This command only works in Singleplayer after world load."));
            return 0;
        }
        source.sendSystemMessage(Component.literal("§aTerraSense structure assembly scan started: " + structureId));
        return 1;
    }
}
