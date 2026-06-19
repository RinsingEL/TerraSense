package com.rin.terrasense.client.screen;

import com.rin.terrasense.client.autotest.AutotestScanManager;
import com.rin.terrasense.utils.JigsawPoolDiscovery;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class JigsawAssemblyPoolScreen extends Screen {
    private static final String DEFAULT_DEPTH = "7";

    private final Screen parent;
    private final List<JigsawPoolDiscovery.PoolInfo> allPools;
    private final Set<ResourceLocation> selectedPools = new HashSet<>();

    private EditBox searchBox;
    private EditBox targetBox;
    private EditBox depthBox;
    private Button startBtn;
    private PoolListWidget poolList;

    public JigsawAssemblyPoolScreen(Screen parent, List<JigsawPoolDiscovery.PoolInfo> allPools) {
        super(Component.literal("TerraSense Jigsaw Assembly"));
        this.parent = parent;
        this.allPools = allPools;
    }

    @Override
    protected void init() {
        int margin = 12;
        int top = 12;
        int listTop = 66;
        int bottom = this.height - 40;

        int searchW = Math.max(120, this.width - 24);
        this.searchBox = new EditBox(this.font, margin, top, searchW, 20, Component.literal("Search"));
        this.searchBox.setHint(Component.literal("Filter start pools..."));
        this.searchBox.setResponder(text -> refreshPoolList());
        addRenderableWidget(this.searchBox);

        int targetW = Math.max(120, this.width - 160);
        this.targetBox = new EditBox(this.font, margin, top + 28, targetW, 20, Component.literal("Target"));
        this.targetBox.setHint(Component.literal("Auto target"));
        addRenderableWidget(this.targetBox);

        this.depthBox = new EditBox(this.font, margin + targetW + 8, top + 28, 58, 20, Component.literal("Depth"));
        this.depthBox.setValue(DEFAULT_DEPTH);
        addRenderableWidget(this.depthBox);

        this.poolList = new PoolListWidget(this.minecraft, this.width - 24, this.height, listTop, bottom, 24);
        this.poolList.setLeftPos(margin);
        addRenderableWidget(this.poolList);

        addRenderableWidget(Button.builder(Component.literal("Select View"), b -> selectCurrentView())
                .bounds(margin, this.height - 28, 96, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
            selectedPools.clear();
            updateStartButton();
            refreshPoolList();
        }).bounds(margin + 104, this.height - 28, 64, 20).build());

        this.startBtn = addRenderableWidget(Button.builder(Component.literal("Start Batch (0)"), b -> startBatch())
                .bounds(this.width - 156, this.height - 28, 144, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(this.width - 228, this.height - 28, 64, 20).build());

        refreshPoolList();
        updateStartButton();
    }

    private void refreshPoolList() {
        if (poolList == null) return;
        String query = searchBox == null ? "" : searchBox.getValue().toLowerCase();
        List<JigsawPoolDiscovery.PoolInfo> visible = allPools.stream()
                .filter(pool -> query.isBlank() || pool.id().toString().toLowerCase().contains(query))
                .collect(Collectors.toList());
        poolList.refreshEntries(visible);
    }

    private void selectCurrentView() {
        List<JigsawPoolDiscovery.PoolInfo> visible = poolList.children().stream()
                .map(entry -> entry.info)
                .collect(Collectors.toList());
        boolean allSelected = visible.stream().allMatch(pool -> selectedPools.contains(pool.id()));
        if (allSelected) {
            visible.forEach(pool -> selectedPools.remove(pool.id()));
        } else {
            visible.forEach(pool -> selectedPools.add(pool.id()));
        }
        updateStartButton();
        refreshPoolList();
    }

    private void startBatch() {
        if (selectedPools.isEmpty()) return;

        String target = targetBox.getValue().trim();
        int maxDepth = parseDepth(depthBox.getValue());
        List<JigsawPoolDiscovery.PoolInfo> selected = selectedPoolInfos();
        boolean started = target.isBlank()
                ? AutotestScanManager.INSTANCE.startJigsawAssemblies(selected, maxDepth, "ui")
                : AutotestScanManager.INSTANCE.startJigsawAssemblies(new ArrayList<>(selectedPools), target, maxDepth, "ui");
        if (started) {
            onClose();
        }
    }

    private List<JigsawPoolDiscovery.PoolInfo> selectedPoolInfos() {
        return allPools.stream()
                .filter(pool -> selectedPools.contains(pool.id()))
                .collect(Collectors.toList());
    }

    private int parseDepth(String raw) {
        try {
            return Math.max(0, Math.min(20, Integer.parseInt(raw.trim())));
        } catch (Exception ignored) {
            return Integer.parseInt(DEFAULT_DEPTH);
        }
    }

    private void updateStartButton() {
        if (startBtn != null) {
            startBtn.setMessage(Component.literal("Start Batch (" + selectedPools.size() + ")"));
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        g.drawString(this.font, "target override", 12, 43, 0xFFAAAAAA);
        g.drawString(this.font, "depth", this.width - 94, 43, 0xFFAAAAAA);
        super.render(g, mouseX, mouseY, partialTick);

        PoolListWidget.Entry hovered = poolList == null ? null : poolList.getHoveredEntry(mouseX, mouseY);
        if (hovered != null) {
            g.renderTooltip(this.font, Component.literal(hovered.info.id().toString()), mouseX, mouseY);
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    class PoolListWidget extends ObjectSelectionList<PoolListWidget.Entry> {
        PoolListWidget(Minecraft mc, int width, int height, int top, int bottom, int itemHeight) {
            super(mc, width, height, top, bottom, itemHeight);
            this.setRenderBackground(false);
        }

        void refreshEntries(List<JigsawPoolDiscovery.PoolInfo> pools) {
            this.clearEntries();
            for (JigsawPoolDiscovery.PoolInfo pool : pools) {
                this.addEntry(new Entry(pool));
            }
            setScrollAmount(0);
        }

        Entry getHoveredEntry(double mouseX, double mouseY) {
            return getEntryAtPosition(mouseX, mouseY);
        }

        @Override
        public int getRowWidth() {
            return this.width - 20;
        }

        @Override
        protected int getScrollbarPosition() {
            return getRight() - 6;
        }

        class Entry extends ObjectSelectionList.Entry<Entry> {
            final JigsawPoolDiscovery.PoolInfo info;

            Entry(JigsawPoolDiscovery.PoolInfo info) {
                this.info = info;
            }

            @Override
            public void render(GuiGraphics g, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean isHovering, float partialTick) {
                if (isHovering) {
                    g.fill(left, top, left + width, top + height, 0x30FFFFFF);
                }
                boolean checked = selectedPools.contains(info.id());
                int cbX = left + 4;
                int cbY = top + (height - 12) / 2;
                g.fill(cbX, cbY, cbX + 12, cbY + 12, 0xFF000000);
                g.fill(cbX + 1, cbY + 1, cbX + 11, cbY + 11, 0xFF888888);
                if (checked) {
                    g.fill(cbX + 3, cbY + 3, cbX + 9, cbY + 9, 0xFF55FF55);
                }

                String label = info.id().toString();
                if (info.defaultTarget() != null) {
                    label += " -> " + info.defaultTarget();
                } else {
                    label += " -> no starting target";
                }
                int maxTextWidth = width - 34;
                if (minecraft.font.width(label) > maxTextWidth) {
                    label = minecraft.font.substrByWidth(Component.literal(label), maxTextWidth - 6).getString() + "...";
                }
                g.drawString(minecraft.font, label, left + 22, top + 7, 0xFFFFFFFF);
            }

            @Override
            public boolean mouseClicked(double mouseX, double mouseY, int button) {
                if (button == 0) {
                    if (selectedPools.contains(info.id())) {
                        selectedPools.remove(info.id());
                    } else {
                        selectedPools.add(info.id());
                    }
                    updateStartButton();
                    return true;
                }
                return false;
            }

            @Override
            public Component getNarration() {
                return Component.literal(info.id().toString());
            }
        }
    }
}
