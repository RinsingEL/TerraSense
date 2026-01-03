package com.rin.terrasense.client.screen;

import com.rin.terrasense.client.scanner.ScanQueueManager;
import com.rin.terrasense.utils.StructureDiscovery;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.*;
import java.util.stream.Collectors;

public class StructureExportScreen extends Screen {
    private final Screen parent;
    private final List<StructureDiscovery.StructureInfo> allStructures;

    // --- 数据结构 ---
    // Namespace -> [Category1, Category2, ...]
    private final Map<String, List<String>> namespaceToCategories = new TreeMap<>();
    // CategoryKey (ns:cat) -> [Structure1, Structure2, ...]
    private final Map<String, List<StructureDiscovery.StructureInfo>> categoryToStructures = new HashMap<>();

    // --- 状态变量 ---
    private List<String> allNamespaces;
    private String selectedNamespace; // 当前选中的 Namespace (下拉栏的值)
    private String selectedCategory;  // 当前选中的 Category (左侧列表的值)

    private final Set<ResourceLocation> selectedStructures = new HashSet<>();

    // --- 分页相关 ---
    private int categoryPage = 0;
    private final int CATEGORIES_PER_PAGE = 10; // 每页显示多少个分类

    // --- 控件 ---
    private Button btnNamespaceDropdown; // 左上角的下拉按钮
    private boolean isDropdownOpen = false; // 下拉栏是否展开
    private float dropdownScroll = 0; // 下拉栏滚动条 (简单实现)

    private Button btnPrevPage;
    private Button btnNextPage;
    private EditBox searchBox;
    private Button exportBtn;
    private StructureListWidget structureList;

    public StructureExportScreen(Screen parent, List<StructureDiscovery.StructureInfo> allStructures) {
        super(Component.literal("TerraSense Explorer"));
        this.parent = parent;
        this.allStructures = allStructures;
        processData();
    }

    // 1. 数据预处理
    private void processData() {
        for (StructureDiscovery.StructureInfo info : allStructures) {
            String ns = info.id().getNamespace();
            String path = info.id().getPath();

            // 提取分类: village/plains/house -> village
            String category = "misc";
            int slashIdx = path.indexOf('/');
            if (slashIdx > 0) category = path.substring(0, slashIdx);

            // 存入结构映射表
            String fullKey = ns + ":" + category;
            categoryToStructures.computeIfAbsent(fullKey, k -> new ArrayList<>()).add(info);

            // 存入分类映射表
            namespaceToCategories.computeIfAbsent(ns, k -> new ArrayList<>());
            if (!namespaceToCategories.get(ns).contains(category)) {
                namespaceToCategories.get(ns).add(category);
            }
        }

        // 排序
        allNamespaces = new ArrayList<>(namespaceToCategories.keySet());
        Collections.sort(allNamespaces);

        // 默认选中第一个
        if (!allNamespaces.isEmpty()) {
            selectedNamespace = allNamespaces.get(0);
            updateCategoryList();
        }
    }

    private void updateCategoryList() {
        categoryPage = 0; // 切换 Namespace 时重置页码
        List<String> cats = getCurrentCategories();
        if (!cats.isEmpty()) {
            selectedCategory = cats.get(0);
        } else {
            selectedCategory = null;
        }
        if (structureList != null) refreshStructureList();
        updatePageButtons();
    }

    @Override
    protected void init() {
        int leftW = 160;
        int listX = leftW + 10;
        int listW = this.width - listX - 20;

        // --- 1. 左侧控件 ---

        // Namespace 下拉按钮
        this.btnNamespaceDropdown = addRenderableWidget(Button.builder(Component.literal(selectedNamespace), b -> {
            isDropdownOpen = !isDropdownOpen; // 切换下拉状态
        }).bounds(10, 10, leftW - 20, 20).build());

        // 分页按钮 (位于左下角)
        this.btnPrevPage = addRenderableWidget(Button.builder(Component.literal("<"), b -> {
            if (categoryPage > 0) categoryPage--;
            updatePageButtons();
        }).bounds(10, this.height - 55, 65, 20).build());

        this.btnNextPage = addRenderableWidget(Button.builder(Component.literal(">"), b -> {
            if (hasMorePages()) categoryPage++;
            updatePageButtons();
        }).bounds(leftW - 75, this.height - 55, 65, 20).build());

        updatePageButtons();

        // --- 2. 右侧控件 ---

        // 搜索框
        this.searchBox = new EditBox(this.font, listX, 10, listW - 60, 20, Component.literal("Search"));
        this.searchBox.setHint(Component.literal("Filter..."));
        this.searchBox.setResponder(text -> refreshStructureList());
        addRenderableWidget(this.searchBox);

        // Clear 按钮
        addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
            searchBox.setValue("");
            refreshStructureList();
        }).bounds(listX + listW - 55, 10, 55, 20).build());

        // 结构列表
        this.structureList = new StructureListWidget(this.minecraft, listW, this.height, 40, this.height - 40, 24);
        this.structureList.setLeftPos(listX);
        addRenderableWidget(structureList);

        // 底部功能按钮
        addRenderableWidget(Button.builder(Component.literal("Select All"), b -> selectAll())
                .bounds(listX, this.height - 30, 100, 20).build());

        this.exportBtn = addRenderableWidget(Button.builder(Component.literal("Start Batch (0)"), b -> startBatch())
                .bounds(this.width - 160, this.height - 30, 150, 20).build());
        updateExportBtn();

        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
                .bounds(10, this.height - 30, 80, 20).build());

        refreshStructureList();
    }

    // --- 逻辑辅助方法 ---

    private List<String> getCurrentCategories() {
        if (selectedNamespace == null) return Collections.emptyList();
        return namespaceToCategories.getOrDefault(selectedNamespace, Collections.emptyList());
    }

    private boolean hasMorePages() {
        int total = getCurrentCategories().size();
        return (categoryPage + 1) * CATEGORIES_PER_PAGE < total;
    }

    private void updatePageButtons() {
        if (btnPrevPage == null || btnNextPage == null) return;

        btnPrevPage.active = categoryPage > 0;
        btnNextPage.active = hasMorePages();
        // 如果下拉菜单打开，禁用分页按钮以防误触
        btnPrevPage.visible = !isDropdownOpen;
        btnNextPage.visible = !isDropdownOpen;
    }

    private void refreshStructureList() {
        String query = searchBox != null ? searchBox.getValue().toLowerCase() : "";
        List<StructureDiscovery.StructureInfo> list;

        if (!query.isEmpty()) {
            // 全局搜索模式
            list = allStructures.stream()
                    .filter(s -> s.id().toString().toLowerCase().contains(query))
                    .collect(Collectors.toList());
        } else if (selectedCategory != null) {
            // 分类模式
            String key = selectedNamespace + ":" + selectedCategory;
            list = categoryToStructures.getOrDefault(key, Collections.emptyList());
        } else {
            list = Collections.emptyList();
        }

        if (structureList != null) {
            structureList.refreshEntries(list);
        }
    }

    private void selectAll() {
        // 略 (同之前)
        List<StructureDiscovery.StructureInfo> currentView = structureList.children().stream().map(e -> e.info).collect(Collectors.toList());
        boolean all = currentView.stream().allMatch(s -> selectedStructures.contains(s.id()));
        if(all) currentView.forEach(s -> selectedStructures.remove(s.id()));
        else currentView.forEach(s -> selectedStructures.add(s.id()));
        updateExportBtn();
    }

    private void startBatch() {
        if(selectedStructures.isEmpty()) return;
        ScanQueueManager.INSTANCE.startBatch(new ArrayList<>(selectedStructures));
        onClose();
    }

    private void updateExportBtn() {
        exportBtn.setMessage(Component.literal("Start Batch (" + selectedStructures.size() + ")"));
    }

    // --- 渲染逻辑 ---

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);

        int leftW = 160;

        // 1. 绘制左侧背景
        g.fill(0, 0, leftW, this.height, 0xFF222222);
        g.vLine(leftW, 0, this.height, 0xFF888888);

        // 2. 绘制右侧列表
        structureList.render(g, mouseX, mouseY, partialTick);

        // 3. 绘制左侧分类列表 (如果在下拉菜单关闭状态)
        if (!isDropdownOpen) {
            renderCategoryList(g, mouseX, mouseY, leftW);
        }

        // 绘制通用控件 (按钮、搜索框等)
        super.render(g, mouseX, mouseY, partialTick);

        // 4. 绘制下拉菜单 (覆盖在最上层)
        if (isDropdownOpen) {
            renderNamespaceDropdown(g, mouseX, mouseY);
        }

        // Tooltip
        var hovered = structureList.getHoveredEntry(mouseX, mouseY);
        if (hovered != null && !isDropdownOpen) {
            g.renderTooltip(this.font, Component.literal(hovered.info.id().toString()), mouseX, mouseY);
        }
    }

    private void renderCategoryList(GuiGraphics g, int mouseX, int mouseY, int w) {
        List<String> cats = getCurrentCategories();
        int start = categoryPage * CATEGORIES_PER_PAGE;
        int end = Math.min(start + CATEGORIES_PER_PAGE, cats.size());

        int listTop = 45;
        int listBottom = this.height - 60; // 【关键】给底部按钮留出空间 (按钮在 height-55)
        int h = 18; // 行高

        // 绘制页码标题
        g.drawCenteredString(this.font, "Category (" + (categoryPage+1) + "/" + ((cats.size()-1)/CATEGORIES_PER_PAGE + 1) + ")", w/2, 32, 0xFFAAAAAA);

        // 参数通常是 (minX, minY, maxX, maxY)
        g.enableScissor(0, listTop, w, listBottom);

        int y = listTop; // 从顶部开始画

        for (int i = start; i < end; i++) {
            // 如果这一行已经超出了显示范围，就不画了
            if (y + h > listBottom) break;

            String cat = cats.get(i);
            boolean isSelected = cat.equals(selectedCategory);
            // 只有当鼠标也在这个裁剪范围内时，才算悬停
            boolean isHovered = mouseX < w && mouseY >= y && mouseY < y + h && mouseY < listBottom;

            if (isSelected) {
                g.fill(5, y, w - 5, y + h, 0xFF0055AA);
            } else if (isHovered) {
                g.fill(5, y, w - 5, y + h, 0xFF444444);
            }

            g.drawString(this.font, cat, 15, y + 5, 0xFFFFFF);
            y += h;
        }

        g.disableScissor();
    }

    private void renderNamespaceDropdown(GuiGraphics g, int mouseX, int mouseY) {
        int x = 10;
        int y = 32; // 按钮下方
        int w = 140;
        int h = Math.min(allNamespaces.size() * 14 + 4, this.height - 50); // 自适应高度

        // 绘制下拉框背景
        g.fill(x, y, x + w, y + h, 0xFF000000); // 黑底
        g.renderOutline(x, y, w, h, 0xFFFFFFFF); // 白边

        int itemY = y + 2;
        for (String ns : allNamespaces) {
            // 简单的裁剪，防止画出框外
            if (itemY + 12 > y + h) break;

            boolean isHovered = mouseX >= x && mouseX <= x + w && mouseY >= itemY && mouseY < itemY + 12;
            boolean isSelected = ns.equals(selectedNamespace);

            if (isSelected) {
                g.fill(x + 1, itemY, x + w - 1, itemY + 12, 0xFF005500); // 绿色选中
            } else if (isHovered) {
                g.fill(x + 1, itemY, x + w - 1, itemY + 12, 0xFF333333);
            }

            g.drawString(this.font, ns, x + 5, itemY + 2, 0xFFFFFF);
            itemY += 12;
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        // 1. 处理下拉菜单点击
        if (isDropdownOpen) {
            int x = 10;
            int y = 32;
            int w = 140;
            int h = Math.min(allNamespaces.size() * 14 + 4, this.height - 50);

            if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY < y + h) {
                int idx = (int)((mouseY - (y + 2)) / 12);
                if (idx >= 0 && idx < allNamespaces.size()) {
                    this.selectedNamespace = allNamespaces.get(idx);
                    this.btnNamespaceDropdown.setMessage(Component.literal(selectedNamespace));
                    this.isDropdownOpen = false; // 关闭下拉
                    updateCategoryList(); // 刷新分类
                    return true;
                }
            } else {
                // 点击下拉框外部，关闭下拉
                // 除非点的是下拉按钮本身
                if (!btnNamespaceDropdown.isMouseOver(mouseX, mouseY)) {
                    isDropdownOpen = false;
                    updatePageButtons(); // 恢复按钮显示
                    return true;
                }
            }
        }

        // 2. 处理分类列表点击 (仅当下拉关闭时)
        if (!isDropdownOpen && mouseX < 160 && mouseY > 45 && mouseY < this.height - 60) {
            int y = 45;
            int h = 18;
            List<String> cats = getCurrentCategories();
            int start = categoryPage * CATEGORIES_PER_PAGE;
            int end = Math.min(start + CATEGORIES_PER_PAGE, cats.size());

            for (int i = start; i < end; i++) {
                // 判断点击是否在当前行内
                if (mouseY >= y && mouseY < y + h) {
                    this.selectedCategory = cats.get(i);
                    this.searchBox.setValue("");
                    refreshStructureList();
                    // 播放音效
                    Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    return true;
                }
                y += h;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    // ... StructureListWidget 内部类保持不变 ...
    class StructureListWidget extends ObjectSelectionList<StructureListWidget.Entry> {
        // 直接复用之前的代码即可，逻辑不需要变
        public StructureListWidget(Minecraft mc, int width, int height, int top, int bottom, int itemHeight) {
            super(mc, width, height, top, bottom, itemHeight);
            this.setRenderBackground(false);
        }
        public void refreshEntries(List<StructureDiscovery.StructureInfo> list) {
            this.clearEntries();
            for (StructureDiscovery.StructureInfo info : list) {
                this.addEntry(new Entry(info));
            }
            setScrollAmount(0);
        }
        public Entry getHoveredEntry(double mouseX, double mouseY) { return getEntryAtPosition(mouseX, mouseY); }
        @Override
        public int getRowWidth() { return this.width - 20; }
        @Override
        protected int getScrollbarPosition() { return getRight() - 6; }

        class Entry extends ObjectSelectionList.Entry<Entry> {
            final StructureDiscovery.StructureInfo info;
            final String name;
            public Entry(StructureDiscovery.StructureInfo info) {
                this.info = info;
                String fullPath = info.id().getPath();
                int lastSlash = fullPath.lastIndexOf('/');
                // 如果有斜杠，只取斜杠后面的部分；否则显示全名
                this.name = (lastSlash >= 0) ? fullPath.substring(lastSlash + 1) : fullPath;
            }
            @Override
            public void render(GuiGraphics g, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean isHovering, float partialTick) {
                if (isHovering) g.fill(left, top, left + width, top + height, 0x30FFFFFF);
                boolean isChecked = selectedStructures.contains(info.id());

                int cbX = left + 4, cbY = top + (height - 12) / 2;
                g.fill(cbX, cbY, cbX + 12, cbY + 12, 0xFF000000);
                g.fill(cbX + 1, cbY + 1, cbX + 11, cbY + 11, 0xFF888888);
                if (isChecked) g.fill(cbX + 3, cbY + 3, cbX + 9, cbY + 9, 0xFF55FF55);

                String renderName = name;

                // --- 修复部分 ---
                if (minecraft.font.width(renderName) > width - 40) {
                    // 将 String 包装为 Component
                    renderName = minecraft.font.substrByWidth(Component.literal(renderName), width - 45).getString() + "...";
                }
                // ----------------

                g.drawString(minecraft.font, renderName, left + 20, top + 6, 0xFFFFFF);
            }
            @Override
            public boolean mouseClicked(double mouseX, double mouseY, int button) {
                if(button==0) {
                    if(selectedStructures.contains(info.id())) selectedStructures.remove(info.id());
                    else selectedStructures.add(info.id());
                    updateExportBtn();
                    return true;
                }
                return false;
            }
            @Override
            public Component getNarration() { return Component.literal(name); }
        }
    }
}