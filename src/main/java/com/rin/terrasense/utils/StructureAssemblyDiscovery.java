package com.rin.terrasense.utils;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class StructureAssemblyDiscovery {
    public record StructureInfo(ResourceLocation id) {
        @Override
        public String toString() {
            return id.toString();
        }
    }

    public static List<StructureInfo> scanAllStructures(ServerLevel level) {
        List<StructureInfo> structures = new ArrayList<>();
        level.registryAccess()
                .registryOrThrow(Registries.STRUCTURE)
                .entrySet()
                .forEach(entry -> {
                    ResourceLocation id = entry.getKey().location();
                    Structure structure = entry.getValue();
                    if (id != null && structure != null) {
                        structures.add(new StructureInfo(id));
                    }
                });
        structures.sort(Comparator.comparing(info -> info.id().toString()));
        return structures;
    }
}
