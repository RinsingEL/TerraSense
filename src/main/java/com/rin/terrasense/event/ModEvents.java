//package com.rin.terrasense.event;
//
//import com.mojang.brigadier.arguments.StringArgumentType;
//import com.rin.terrasense.TerraSense;
//import com.rin.terrasense.network.PacketHandler;
//import com.rin.terrasense.network.PacketRequestScan;
//import net.minecraft.commands.Commands;
//import net.minecraftforge.event.RegisterCommandsEvent;
//import net.minecraftforge.eventbus.api.SubscribeEvent;
//import net.minecraftforge.fml.common.Mod;
//
//@Mod.EventBusSubscriber(modid = TerraSense.MODID)
//public class ModEvents {
//
//    @SubscribeEvent
//    public static void onRegisterCommands(RegisterCommandsEvent event) {
//        event.getDispatcher().register(Commands.literal("scan")
//                .then(Commands.argument("id", StringArgumentType.string())
//                        .executes(context -> {
//                            String id = StringArgumentType.getString(context, "id");
//                            // 发包给服务端
//                            PacketHandler.INSTANCE.sendToServer(new PacketRequestScan(id));
//                            return 1;
//                        })
//                )
//        );
//    }
//}