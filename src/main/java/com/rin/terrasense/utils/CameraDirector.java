package com.rin.terrasense.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public class CameraDirector {

    public static CameraResult calculateShot(BlockPos origin, int w, int h, int d, float yawDeg, float pitchDeg) {
        // 1. 中心点
        double cx = origin.getX() + w / 2.0;
        double cy = origin.getY() + h / 2.0;
        double cz = origin.getZ() + d / 2.0;
        Vec3 center = new Vec3(cx, cy, cz);

        // 2. 计算最大维度 (长宽高里最大的那个)
        double maxDim = Math.max(w, Math.max(h, d));

        // 3. 计算覆盖所需的最小距离
        // 假设 FOV 是 70度，为了让 maxDim 完全放入画面，我们需要:
        // distance = (maxDim / 2) / tan(FOV / 2)
        double fovRad = Math.toRadians(70);
        double minDistance = (maxDim / 2.0) / Math.tan(fovRad / 2.0);

        // 4. 施加安全倍率 (Margin)
        // 之前是 1.3，现在改成 2.0 或 2.2，以此拉远镜头
        // 对于特别小的建筑，给一个最小距离保证 (比如至少 10 格)
        double dist = Math.max(minDistance * 2.2, 10.0);

        // 5. 球坐标转笛卡尔 (保持不变)
        double yawRad = Math.toRadians(yawDeg);
        double pitchRad = Math.toRadians(pitchDeg);

        double hDist = dist * Math.cos(pitchRad);
        double yOffset = dist * Math.sin(pitchRad);

        double xOffset = hDist * Math.sin(yawRad);
        double zOffset = hDist * Math.cos(yawRad); // 注意: 这里如果方向反了，试试改成 -Math.cos

        Vec3 pos = new Vec3(cx + xOffset, cy + yOffset, cz + zOffset);

        return new CameraResult(pos, center);
    }

    public record CameraResult(Vec3 position, Vec3 lookAtTarget) {}
}