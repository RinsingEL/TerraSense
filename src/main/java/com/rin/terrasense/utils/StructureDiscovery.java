package com.rin.terrasense.utils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

@SuppressWarnings("removal")
public class StructureDiscovery {

    // 内部 Record 类
    public record StructureInfo(ResourceLocation id, Vec3i size) {
        @Override
        public String toString() {
            return id.toString();
        }
    }

    /**
     * 扫描游戏中所有已加载的 NBT 结构文件
     */
    public static List<StructureInfo> scanAllStructures(ServerLevel level) {
        List<StructureInfo> result = new ArrayList<>();

        // 获取服务端的资源管理器
        ResourceManager resourceManager = level.getServer().getResourceManager();
        StructureTemplateManager templateManager = level.getStructureManager();

        // 【关键修改】 Minecraft 标准路径通常是 "structure" (单数) 而不是 "structures"
        // 为了保险起见，我们可以两个都试一下，或者只用 "structure"
        String[] searchPaths = new String[]{"structure", "structures"};

        for (String baseDir : searchPaths) {
            try {
                Map<ResourceLocation, net.minecraft.server.packs.resources.Resource> resources =
                        resourceManager.listResources(baseDir, path -> path.getPath().endsWith(".nbt"));

                for (ResourceLocation fileLoc : resources.keySet()) {
                    try {
                        String namespace = fileLoc.getNamespace();
                        String path = fileLoc.getPath();

                        // 路径解析: structure/village/plains/house.nbt -> village/plains/house
                        if (path.startsWith(baseDir + "/") && path.endsWith(".nbt")) {
                            String structPath = path.substring(baseDir.length() + 1, path.length() - ".nbt".length());
                            ResourceLocation structId = new ResourceLocation(namespace, structPath);

                            // 尝试加载模板以获取大小
                            // 这一步在大量结构时可能会耗时，但为了获取 Size 是必须的
                            Optional<StructureTemplate> templateOp = templateManager.get(structId);
                            if (templateOp.isPresent()) {
                                StructureTemplate t = templateOp.get();
                                result.add(new StructureInfo(structId, t.getSize()));
                            }
                        }
                    } catch (Exception e) {
                        // 单个文件解析失败不影响整体
                    }
                }
            } catch (Exception ignored) {
                // 如果目录不存在(比如没有 structures 文件夹)，忽略
            }
        }

        System.out.println("[StructureDiscovery] Scanned " + result.size() + " structures.");

        // 排序
        return result.stream()
                .sorted(Comparator.comparing(s -> s.id.toString()))
                .collect(Collectors.toList());
    }

    /**
     * 将结构列表导出为 JSON 文件到 config 目录 (如果你在 GUI 里还需要导出功能的话保留)
     */
    public static void exportToConfig(List<StructureInfo> list, String filename) {
        try {
            JsonArray array = new JsonArray();
            for (StructureInfo info : list) {
                JsonObject obj = new JsonObject();
                obj.addProperty("id", info.id.toString());
                obj.addProperty("size_x", info.size.getX());
                obj.addProperty("size_y", info.size.getY());
                obj.addProperty("size_z", info.size.getZ());
                obj.addProperty("type", guessCategory(info.id.getPath()));
                array.add(obj);
            }

            Gson gson = new GsonBuilder().setPrettyPrinting().create();
            String jsonOutput = gson.toJson(array);

            Path path = FMLPaths.CONFIGDIR.get().resolve(filename);
            Files.writeString(path, jsonOutput);

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static String guessCategory(String path) {
        path = path.toLowerCase();
        if (path.contains("house") || path.contains("home")) return "residential";
        if (path.contains("street") || path.contains("road")) return "road";
        if (path.contains("center") || path.contains("meet")) return "center";
        if (path.contains("field") || path.contains("farm")) return "farm";
        if (path.contains("tower") || path.contains("watch")) return "military";
        if (path.contains("decor")) return "decoration";
        return "structure";
    }
}