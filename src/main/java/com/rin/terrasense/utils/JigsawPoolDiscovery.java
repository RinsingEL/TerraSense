package com.rin.terrasense.utils;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

public class JigsawPoolDiscovery {
    public record PoolInfo(ResourceLocation id, List<ResourceLocation> startingTargets) {
        public ResourceLocation defaultTarget() {
            return startingTargets.isEmpty() ? null : startingTargets.get(0);
        }
    }

    public static List<PoolInfo> scanAllPools(ServerLevel level) {
        List<PoolInfo> pools = new ArrayList<>();
        level.registryAccess()
                .registryOrThrow(Registries.TEMPLATE_POOL)
                .entrySet()
                .forEach(entry -> {
                    ResourceLocation id = entry.getKey().location();
                    StructureTemplatePool pool = entry.getValue();
                    if (pool != null) {
                        pools.add(new PoolInfo(id, findStartingTargets(level, id, pool)));
                    }
                });
        pools.sort(Comparator.comparing(info -> info.id().toString()));
        return pools;
    }

    private static List<ResourceLocation> findStartingTargets(ServerLevel level, ResourceLocation poolId, StructureTemplatePool pool) {
        Set<ResourceLocation> targets = new TreeSet<>(Comparator.comparing(ResourceLocation::toString));
        RandomSource random = RandomSource.create(poolId.toString().hashCode());
        for (var element : pool.getShuffledTemplates(random)) {
            List<StructureTemplate.StructureBlockInfo> jigsawBlocks = element.getShuffledJigsawBlocks(
                    level.getStructureManager(),
                    BlockPos.ZERO,
                    Rotation.NONE,
                    random
            );
            for (StructureTemplate.StructureBlockInfo blockInfo : jigsawBlocks) {
                CompoundTag nbt = blockInfo.nbt();
                if (nbt != null && nbt.contains("name")) {
                    ResourceLocation target = ResourceLocation.tryParse(nbt.getString("name"));
                    if (target != null) {
                        targets.add(target);
                    }
                }
            }
        }
        return new ArrayList<>(targets);
    }
}
