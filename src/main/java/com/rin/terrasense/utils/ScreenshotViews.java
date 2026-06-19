package com.rin.terrasense.utils;

import java.util.List;

public final class ScreenshotViews {
    private static final List<ViewSpec> VIEWS = List.of(
            new ViewSpec("front", "Front", "front.png", 0.0f, 8.0f),
            new ViewSpec("right", "Right", "right.png", 90.0f, 8.0f),
            new ViewSpec("top", "Top", "top.png", 0.0f, 82.0f),
            new ViewSpec("iso_45", "45 Degree", "iso_45.png", 45.0f, 35.0f)
    );

    private ScreenshotViews() {
    }

    public static List<ViewSpec> all() {
        return VIEWS;
    }

    public static ViewSpec byIndex(int oneBasedIndex) {
        if (oneBasedIndex < 1 || oneBasedIndex > VIEWS.size()) {
            throw new IllegalArgumentException("Unknown screenshot view index: " + oneBasedIndex);
        }
        return VIEWS.get(oneBasedIndex - 1);
    }

    public static String relativePath(ViewSpec view) {
        return "screenshots/" + view.fileName();
    }

    public record ViewSpec(String id, String label, String fileName, float yawDeg, float pitchDeg) {
    }
}
