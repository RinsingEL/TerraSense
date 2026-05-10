package com.rin.terrasense.client.autotest;

import net.minecraft.resources.ResourceLocation;

public record AutotestSample(String sampleType, ResourceLocation structureId) {
    public String safeStructureId() {
        return structureId.toString().replace(":", "__").replace("/", "_");
    }
}
