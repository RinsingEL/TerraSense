package com.rin.terrasense.client.autotest;

import net.minecraft.resources.ResourceLocation;

public record AutotestSample(String sampleType, ResourceLocation structureId, String placementCommand) {
    public AutotestSample(String sampleType, ResourceLocation structureId) {
        this(sampleType, structureId, "");
    }

    public String safeStructureId() {
        String safeId = structureId.toString().replace(":", "__").replace("/", "_");
        if ("jigsaw_assembly".equals(sampleType)) {
            return "jigsaw_assembly__" + safeId;
        }
        if ("structure_assembly".equals(sampleType)) {
            return "structure_assembly__" + safeId;
        }
        return safeId;
    }
}
