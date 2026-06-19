package com.rin.terrasense.client.screen;

import com.rin.terrasense.client.autotest.AutotestScanManager;
import com.rin.terrasense.utils.StructureAssemblyDiscovery;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class StructureAssemblyScreen extends Screen {
    private final Screen parent;
    private final List<StructureAssemblyDiscovery.StructureInfo> allStructures;
    private final Set<ResourceLocation> selectedStructures = new HashSet<>();

    private EditBox searchBox;
    private Button startBtn;
    private StructureListWidget structureList;

    public StructureAssemblyScreen(Screen parent, List<StructureAssemblyDiscovery.StructureInfo> allStructures) {
        super(Component.literal("TerraSense Structure Assembly"));
        this.parent = parent;
        this.allStructures = allStructures;
    }

    @Override
    protected void init() {
        int margin = 12;
        int top = 12;
        int listTop = 40;
        int bottom = this.height - 40;

        this.searchBox = new EditBox(this.font, margin, top, Math.max(120, this.width - 24), 20, Component.literal("Search"));
        this.searchBox.setHint(Component.literal("Filter configured structures..."));
        this.searchBox.setResponder(text -> refreshStructureList());
        addRenderableWidget(this.searchBox);

        this.structureList = new StructureListWidget(this.minecraft, this.width - 24, this.height, listTop, bottom, 24);
        this.structureList.setLeftPos(margin);
        addRenderableWidget(this.structureList);

        addRenderableWidget(Button.builder(Component.literal("Select View"), b -> selectCurrentView())
                .bounds(margin, this.height - 28, 96, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
            selectedStructures.clear();
            updateStartButton();
            refreshStructureList();
        }).bounds(margin + 104, this.height - 28, 64, 20).build());

        this.startBtn = addRenderableWidget(Button.builder(Component.literal("Start Batch (0)"), b -> startBatch())
                .bounds(this.width - 156, this.height - 28, 144, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(this.width - 228, this.height - 28, 64, 20).build());

        refreshStructureList();
        updateStartButton();
    }

    private void refreshStructureList() {
        if (structureList == null) return;
        String query = searchBox == null ? "" : searchBox.getValue().toLowerCase();
        List<StructureAssemblyDiscovery.StructureInfo> visible = allStructures.stream()
                .filter(info -> query.isBlank() || info.id().toString().toLowerCase().contains(query))
                .collect(Collectors.toList());
        structureList.refreshEntries(visible);
    }

    private void selectCurrentView() {
        List<StructureAssemblyDiscovery.StructureInfo> visible = structureList.children().stream()
                .map(entry -> entry.info)
                .collect(Collectors.toList());
        boolean allSelected = visible.stream().allMatch(info -> selectedStructures.contains(info.id()));
        if (allSelected) {
            visible.forEach(info -> selectedStructures.remove(info.id()));
        } else {
            visible.forEach(info -> selectedStructures.add(info.id()));
        }
        updateStartButton();
        refreshStructureList();
    }

    private void startBatch() {
        if (selectedStructures.isEmpty()) return;
        boolean started = AutotestScanManager.INSTANCE.startStructureAssemblies(
                selectedStructures.stream().sorted().collect(Collectors.toList()),
                "ui"
        );
        if (started) {
            onClose();
        }
    }

    private void updateStartButton() {
        if (startBtn != null) {
            startBtn.setMessage(Component.literal("Start Batch (" + selectedStructures.size() + ")"));
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);

        StructureListWidget.Entry hovered = structureList == null ? null : structureList.getHoveredEntry(mouseX, mouseY);
        if (hovered != null) {
            g.renderTooltip(this.font, Component.literal(hovered.info.id().toString()), mouseX, mouseY);
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    class StructureListWidget extends ObjectSelectionList<StructureListWidget.Entry> {
        StructureListWidget(Minecraft mc, int width, int height, int top, int bottom, int itemHeight) {
            super(mc, width, height, top, bottom, itemHeight);
            this.setRenderBackground(false);
        }

        void refreshEntries(List<StructureAssemblyDiscovery.StructureInfo> structures) {
            this.clearEntries();
            for (StructureAssemblyDiscovery.StructureInfo info : structures) {
                this.addEntry(new Entry(info));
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
            final StructureAssemblyDiscovery.StructureInfo info;

            Entry(StructureAssemblyDiscovery.StructureInfo info) {
                this.info = info;
            }

            @Override
            public void render(GuiGraphics g, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean isHovering, float partialTick) {
                if (isHovering) {
                    g.fill(left, top, left + width, top + height, 0x30FFFFFF);
                }
                boolean checked = selectedStructures.contains(info.id());
                int cbX = left + 4;
                int cbY = top + (height - 12) / 2;
                g.fill(cbX, cbY, cbX + 12, cbY + 12, 0xFF000000);
                g.fill(cbX + 1, cbY + 1, cbX + 11, cbY + 11, 0xFF888888);
                if (checked) {
                    g.fill(cbX + 3, cbY + 3, cbX + 9, cbY + 9, 0xFF55FF55);
                }

                String label = info.id().toString();
                int maxTextWidth = width - 34;
                if (minecraft.font.width(label) > maxTextWidth) {
                    label = minecraft.font.substrByWidth(Component.literal(label), maxTextWidth - 6).getString() + "...";
                }
                g.drawString(minecraft.font, label, left + 22, top + 7, 0xFFFFFFFF);
            }

            @Override
            public boolean mouseClicked(double mouseX, double mouseY, int button) {
                if (button == 0) {
                    if (selectedStructures.contains(info.id())) {
                        selectedStructures.remove(info.id());
                    } else {
                        selectedStructures.add(info.id());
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
