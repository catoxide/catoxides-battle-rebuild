package example.contentpack.tech.client;

import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryLayout;
import com.catoxide.catoxidesbattlerebuild.core.inventory.SlotPositions;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.tech.TechCost;
import example.contentpack.tech.TechItems;
import example.contentpack.tech.TechNode;
import example.contentpack.tech.TechRequirement;
import example.contentpack.tech.TechRequirementEngine;
import example.contentpack.tech.TechTiers;
import example.contentpack.tech.TechTree;
import example.contentpack.tech.TechTreeLoader;
import example.contentpack.tech.TechTreeMenu;
import example.contentpack.tech.client.layout.LayoutNode;
import example.contentpack.tech.client.layout.LayoutSolver;
import example.contentpack.tech.client.layout.TechLayoutEdits;
import example.contentpack.tech.client.layout.TechLayoutEdits.DividerMode;
import example.contentpack.tech.client.layout.TechLayoutLoader;
import example.contentpack.tech.client.layout.TechLayoutStore;
import example.contentpack.tech.network.TechResearchTargetPayload;
import example.contentpack.tech.network.TechStateRequestPayload;
import example.contentpack.tech.network.TechSubmitPayload;
import example.contentpack.tech.network.TechSyncPayload;
import example.contentpack.tech.network.TechUnlockPayload;
import example.contentpack.tech.network.TechUpgradePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 科技树界面：任务书式的分页布局 + 真物品栏 + 单一交付槽。
 *
 * <p>分栏结构不写死：每次布局变化都从 {@link TechLayoutStore} 取一棵分栏树，交给
 * {@link LayoutSolver} 解成矩形，各面板按矩形绘制、槽位按矩形摆放（布局文件改一个数值，
 * 界面跟着变）。画布部分仍是原来的节点图：示意图坐标 x/z 优先，拖动画布平移、滚轮以光标
 * 为锚点缩放。节点可见性与「条件是否满足」都由服务端快照判定，客户端只负责展示。
 *
 * <p>槽位坐标是绝对屏幕坐标：{@code leftPos/topPos} 归零、{@code imageWidth/Height} 铺满整屏，
 * 于是原版槽位循环直接落在分栏矩形里，拖放/Shift 移动全走原版语义。
 */
public final class TechTreeScreen extends AbstractContainerScreen<TechTreeMenu> {

    private static final int INSET = 6;
    private static final int NODE_W = 84;
    private static final int NODE_H = 40;
    private static final int COL_STRIDE = 128;
    private static final int ROW_STRIDE = 64;

    private static final int TAB_ROW_H = 20;
    private static final int TAB_GAP = 4;
    private static final int TAB_PAD = 3;

    private static final int SLOT_CELL = 18;
    private static final int SLOT_GRID_COLS = PlayerInventoryLayout.ROW_SLOTS;
    private static final int INV_LABEL_H = 12;
    private static final int INV_PAD = 4;

    private static final int RESEARCH_HEADER_H = 12;
    private static final int RESEARCH_CARD_W = 156;
    private static final int RESEARCH_CARD_H = 50;
    private static final int RESEARCH_CARD_GAP = 6;
    private static final int RESEARCH_BUTTON_H = 12;

    private static final int BUTTON_INSET = 6;
    private static final int TARGET_BUTTON_H = 12;
    private static final int UPGRADE_BUTTON_H = 14;
    private static final int UNLOCK_BUTTON_H = 20;

    private static final int BACKGROUND = 0xF0121212;
    /** 原版容器色板（RESEARCH_2026-11-14_原版UI美术风格.md §3）：板身 / 黑边 / 亮棱 / 暗棱。 */
    private static final int PANEL_BODY = 0xFFC6C6C6;
    private static final int PANEL_EDGE = 0xFF000000;
    private static final int PANEL_LIGHT = 0xFFFFFFFF;
    private static final int PANEL_DARK = 0xFF555555;
    /** 槽位色板（同报告 §4）：槽底 / 上左暗棱 / 下右亮棱。 */
    private static final int SLOT_BODY = 0xFF8B8B8B;
    private static final int SLOT_DARK = 0xFF373737;
    private static final int SLOT_LIGHT = 0xFFFFFFFF;
    /** 浅色板上的正文 / 次要文字。 */
    private static final int TEXT = 0xFF404040;
    private static final int TEXT_DIM = 0xFF5A5A5A;
    /** 树画布是深色视图：卡片文字与状态色另用一套，保证对比度。 */
    private static final int NODE_TEXT = 0xFFF0F0F0;
    private static final int NODE_DIM = 0xFF9A9A9A;
    private static final int NODE_OK = 0xFF8FD07A;
    private static final int NODE_MET = 0xFFE0C060;
    /** 按钮沿用原版 button 结构（黑边 + #AAAAAA 顶棱 + #565656 底棱），颜色只表达状态。 */
    private static final int BUTTON_EDGE = 0xFF000000;
    private static final int BUTTON_LIGHT = 0xFFAAAAAA;
    private static final int BUTTON_DARK = 0xFF565656;
    private static final int BUTTON_ENABLED = 0xFF3E6B25;
    private static final int BUTTON_DISABLED = 0xFF8B8B8B;
    private static final int BUTTON_BAD = 0xFF7A2A2A;
    private static final int BUTTON_DONE = 0xFF2C4A22;
    private static final int OK_COLOR = 0xFF2C6B1E;
    private static final int BAD_COLOR = 0xFF9A2222;
    private static final int MET_COLOR = 0xFF7A5A00;
    private static final int BAR_OK = 0xFF55AA33;
    private static final int PROGRESS_TRACK = 0xFF555555;
    /** 自动研究进度（转换机）。 */
    private static final int AUTO_COLOR = 0xFF35C4F0;
    /** 手动研究进度（台内提交 / 任务奖励）。 */
    private static final int MANUAL_COLOR = 0xFFE0B040;
    /** 蓝色高亮：选中节点的解锁需求（连线 + 需求节点外框）。 */
    private static final int HIGHLIGHT = 0xFF6FC8FF;
    /** 黄色高亮：选中节点通向「可解锁」条目的连线，以及这些条目本身。 */
    private static final int UNLOCK_HIGHLIGHT = 0xFFE0C060;
    /** 指向反方向的连线（子节点在父节点左侧）：用黄色区分，避免和常规前向连线混在一起。 */
    private static final int BACKWARD_COLOR = 0xFFE0C060;
    /** 分栏线常态只留一条淡痕：面板自己的黑边已经隔开了。 */
    private static final int DIVIDER = 0x60FFFFFF;
    /** F8 布局编辑：压暗整屏 + 描边 + 提示；拖动中的块转黄、悬停的落点转绿。 */
    private static final int EDIT_DIM = 0x77101010;
    private static final int EDIT_OUTLINE = 0xFF00E5FF;
    private static final int EDIT_DRAG = 0xFFFFE100;
    private static final int EDIT_DROP = 0xFF7FE7B0;
    private static final int EDIT_TEXT = 0xFFFFFFFF;
    /** 可换位的部件，按绘制顺序排列（命中也按这个顺序，面板之间不重叠）。 */
    private static final List<String> EDIT_PANELS = List.of(
            TechLayoutLoader.PANEL_TABS, TechLayoutLoader.PANEL_CANVAS,
            TechLayoutLoader.PANEL_RESEARCH, TechLayoutLoader.PANEL_TARGET,
            TechLayoutLoader.PANEL_PROGRESS, TechLayoutLoader.PANEL_INVENTORY,
            TechLayoutLoader.PANEL_DELIVERY);
    /** 连线分三遍画：普通 → 蓝 → 黄，后画的不会被先画的细线盖住。 */
    private static final int EDGE_NORMAL = 0;
    private static final int EDGE_REQUIRE = 1;
    private static final int EDGE_UNLOCKS = 2;

    private static final double ZOOM_MIN = 0.25;
    private static final double ZOOM_MAX = 2.0;
    private static final double ZOOM_STEP = 1.15;
    /** 低于此缩放时卡片文字已不可读，只绘制图标。 */
    private static final double ICON_ONLY_ZOOM = 0.62;

    /** 菜单侧约定的藏槽坐标：屏在分栏求解前先把所有槽藏起来，避免首帧误点。 */
    private static final int HIDDEN_SLOT = -9999;

    /** 分栏线的命中宽度（像素）：比线本身宽，方便点中。 */
    private static final int DIVIDER_HIT = 5;
    /** 容器至少保留的可拖宽度；叶节点用布局里声明的 min。 */
    private static final int CONTAINER_FLOOR = 48;

    private final TechTree tree;

    private String currentPage;
    private double zoom = 1.0;
    private double panX;
    private double panY;
    private boolean dragging;
    private TechNode selected;
    /** 当前选中节点的直接父节点 id（用于高亮）。 */
    private List<String> selectedParents = List.of();
    private boolean centeredAfterSync;
    private int syncTicks;
    /** 详情面板滚动偏移（像素）；内容高于可视区时出现滚动条。 */
    private int panelScroll;
    private int lastPanelContentHeight;

    private LayoutSolver.Solved solved;
    private UiRect canvas;
    private UiRect research;
    private UiRect target;
    private UiRect progress;
    private UiRect inventory;
    private UiRect delivery;
    private UiRect targetButton;
    private UiRect upgradeButton;
    private UiRect unlockButton;

    /** 当前求解用的树；拖拽期间用 {@link #layoutOverride} 覆盖 store。 */
    private LayoutNode layoutTree;
    private LayoutNode layoutOverride;
    private final List<Divider> dividers = new ArrayList<>();
    private Divider activeDivider;
    private int[] collapsiblePath;
    private UiRect collapsibleRect;
    private boolean collapsibleCollapsed;
    /** F8 布局编辑态：松手时把拖动的块与落点上的块对换。 */
    private boolean layoutEditing;
    private String draggedPanel;

    /**
     * 一条可拖的分栏线：路径指向父容器，{@code index} 是线左侧/上侧的子节点下标。
     *
     * <p>{@code leadStart}/{@code trailEnd} 是这对相邻节点在父容器主轴上的起止偏移，
     * 拖拽时只改这对之内、外框不动。
     */
    private record Divider(int[] parentPath, int index, boolean row, UiRect hit,
                           int alongStart, int leadStart, int trailEnd,
                           int leadFloor, int trailFloor) {
    }

    public TechTreeScreen(TechTreeMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.tree = TechTreeLoader.load();
        this.currentPage = tree.pages().get(0).id();
        TechClientState.bind(menu.tablePos(), menu.tier());
        if (Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(new TechStateRequestPayload());
        }
    }

    @Override
    protected void init() {
        super.init();
        // 槽位用绝对屏幕坐标：原版槽位循环的 pose 平移量归零，边界判定铺满整屏。
        leftPos = 0;
        topPos = 0;
        imageWidth = width;
        imageHeight = height;
        updateLayout();
        resetView();
        selectDefault();
    }

    /** 界面层由 {@link #renderBackground} 自绘，容器底不画原版背景。 */
    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
    }

    /** 原版会在 leftPos/topPos 处画标题与「物品栏」标签；本屏不要这些文字。 */
    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
    }

    /** 每秒向服务端要一次快照：背包变化、冷却结束、条件触发都能刷新。 */
    @Override
    protected void containerTick() {
        super.containerTick();
        // 顺带重解一次布局：解锁行数/可见研究项都可能在两帧之间变化，文件也要按 mtime 看。
        updateLayout();
        if (++syncTicks >= 20) {
            syncTicks = 0;
            if (Minecraft.getInstance().getConnection() != null) {
                PacketDistributor.sendToServer(new TechStateRequestPayload());
            }
        }
    }

    // ==================== 布局 ====================

    private void updateLayout() {
        LayoutNode tree = layoutOverride != null ? layoutOverride : TechLayoutStore.current();
        layoutTree = tree;
        int boundsW = Math.max(0, width - INSET * 2);
        int boundsH = Math.max(0, height - INSET * 2);
        solved = LayoutSolver.solve(tree,
                new UiRect(INSET, INSET, boundsW, boundsH), this::autoSize, TechLayoutStore::warn);

        canvas = panelRect(TechLayoutLoader.PANEL_CANVAS);
        research = panelRect(TechLayoutLoader.PANEL_RESEARCH);
        target = panelRect(TechLayoutLoader.PANEL_TARGET);
        progress = panelRect(TechLayoutLoader.PANEL_PROGRESS);
        inventory = panelRect(TechLayoutLoader.PANEL_INVENTORY);
        delivery = panelRect(TechLayoutLoader.PANEL_DELIVERY);

        targetButton = target == null ? null
                : new UiRect(target.x() + BUTTON_INSET, target.y() + target.height() - TARGET_BUTTON_H - 3,
                        Math.max(0, target.width() - BUTTON_INSET * 2), TARGET_BUTTON_H);
        // 研究台升级暂关（tree.table 无升级项时整块不出现）：没有下一级就不留按钮、不留空顶栏。
        upgradeButton = progress == null || nextUpgrade() == null ? null
                : new UiRect(progress.x() + BUTTON_INSET, progress.y() + 3,
                        Math.max(0, progress.width() - BUTTON_INSET * 2), UPGRADE_BUTTON_H);
        unlockButton = progress == null ? null
                : new UiRect(progress.x() + BUTTON_INSET,
                        progress.y() + Math.max(22, progress.height() - UNLOCK_BUTTON_H - 4),
                        Math.max(0, progress.width() - BUTTON_INSET * 2), UNLOCK_BUTTON_H);

        positionSlots();

        dividers.clear();
        collapsiblePath = null;
        collapsibleRect = null;
        collapsibleCollapsed = false;
        if (solved != null) {
            collectDecorations(solved, tree, new int[0]);
        }
    }

    // ==================== 分栏线与折叠按钮 ====================

    /** 一次遍历同时收集可拖分栏线和可折叠容器（两者都靠 solved 与布局树并行走）。 */
    private void collectDecorations(LayoutSolver.Solved solvedNode, LayoutNode node, int[] path) {
        if (solvedNode.isLeaf()) {
            return;
        }
        if (node.collapsible() && collapsiblePath == null) {
            collapsiblePath = path;
            collapsibleRect = solvedNode.rect();
            collapsibleCollapsed = node.collapsed();
            if (node.collapsed()) {
                return;
            }
        }
        List<LayoutNode> layoutChildren = node.children();
        List<LayoutSolver.Solved> solvedChildren = solvedNode.children();
        int count = Math.min(layoutChildren.size(), solvedChildren.size());
        for (int i = 0; i + 1 < count; i++) {
            Divider divider = makeDivider(solvedNode, layoutChildren, i, path);
            if (divider != null) {
                dividers.add(divider);
            }
        }
        for (int i = 0; i < count; i++) {
            collectDecorations(solvedChildren.get(i), layoutChildren.get(i),
                    TechLayoutEdits.childPath(path, i));
        }
    }

    /**
     * 可拖性由 {@link TechLayoutEdits#dividerMode} 定：邻座可定长就只写邻座（auto 继续热申报），
     * 两侧都是弹性尺寸时按 mode 把这条线定长。拖拽边界用解出来的矩形取这对节点的起止偏移。
     */
    private static Divider makeDivider(LayoutSolver.Solved parent, List<LayoutNode> children,
                                       int index, int[] path) {
        LayoutNode lead = children.get(index);
        LayoutNode trail = children.get(index + 1);
        if (TechLayoutEdits.dividerMode(lead, trail) == DividerMode.NONE) {
            return null;
        }

        boolean row = parent.node().kind() == LayoutNode.Kind.ROW;
        UiRect rect = parent.rect();
        int alongStart = row ? rect.x() : rect.y();
        int leadFloor = paneFloor(lead, row);
        int trailFloor = paneFloor(trail, row);
        UiRect leadRect = parent.children().get(index).rect();
        UiRect trailRect = parent.children().get(index + 1).rect();
        int leadStart = (row ? leadRect.x() : leadRect.y()) - alongStart;
        int trailEnd = (row ? trailRect.x() + trailRect.width()
                : trailRect.y() + trailRect.height()) - alongStart;
        if (trailEnd - leadStart <= leadFloor + trailFloor) {
            return null;
        }

        if (row) {
            int boundary = leadRect.x() + leadRect.width();
            int x = Math.max(rect.x(), Math.min(rect.x() + rect.width() - DIVIDER_HIT,
                    boundary - DIVIDER_HIT / 2));
            return new Divider(path, index, true, new UiRect(x, rect.y(), DIVIDER_HIT, rect.height()),
                    alongStart, leadStart, trailEnd, leadFloor, trailFloor);
        }
        int boundary = leadRect.y() + leadRect.height();
        int y = Math.max(rect.y(), Math.min(rect.y() + rect.height() - DIVIDER_HIT,
                boundary - DIVIDER_HIT / 2));
        return new Divider(path, index, false, new UiRect(rect.x(), y, rect.width(), DIVIDER_HIT),
                alongStart, leadStart, trailEnd, leadFloor, trailFloor);
    }

    /** 拖拽下限沿父容器主轴取；容器再兜一个可操作宽度，叶节点用聚合后的最小尺寸。 */
    private static int paneFloor(LayoutNode node, boolean row) {
        int required = Math.max(0, row ? node.requiredWidth() : node.requiredHeight());
        return node.isLeaf() ? required : Math.max(CONTAINER_FLOOR, required);
    }

    private Divider dividerAt(double mouseX, double mouseY) {
        for (Divider divider : dividers) {
            if (divider.hit().contains(mouseX, mouseY)) {
                return divider;
            }
        }
        return null;
    }

    /** 拖分栏线：光标换算成父容器主轴上的边界，交给纯函数改这对节点。 */
    private void dragDivider(Divider divider, double mouseX, double mouseY) {
        if (layoutTree == null) {
            return;
        }
        int boundary = (int) (divider.row() ? mouseX : mouseY) - divider.alongStart();
        LayoutNode edited = TechLayoutEdits.resizeBoundary(layoutTree, divider.parentPath(),
                divider.index(), divider.leadStart(), divider.trailEnd(), boundary,
                divider.leadFloor(), divider.trailFloor());
        if (edited != layoutTree) {
            layoutOverride = edited;
            updateLayout();
        }
    }

    /** 松手才落盘：拖动过程中只改内存树，避免每帧写文件。 */
    private void persistOverride() {
        LayoutNode edited = layoutOverride;
        if (edited == null) {
            return;
        }
        layoutOverride = null;
        TechLayoutStore.apply(edited);
        updateLayout();
    }

    private void toggleCollapsed() {
        if (collapsiblePath == null || layoutTree == null) {
            return;
        }
        LayoutNode edited = TechLayoutEdits.replace(layoutTree, collapsiblePath,
                node -> node.withCollapsed(!node.collapsed()));
        layoutOverride = null;
        TechLayoutStore.apply(edited);
        updateLayout();
    }

    private UiRect collapseButtonRect() {
        UiRect rect = collapsibleRect;
        if (rect == null) {
            return null;
        }
        // 开/关两态同尺寸：折叠时窄条居中，展开时贴右列右上角，按钮本体不变。
        int button = Math.max(1, Math.min(14, rect.width()));
        int x = collapsibleCollapsed
                ? rect.x() + (rect.width() - button) / 2
                : rect.x() + rect.width() - button - 2;
        return new UiRect(x, rect.y() + 2, button, 14);
    }

    private UiRect panelRect(String panelId) {
        if (solved == null) {
            return null;
        }
        LayoutSolver.Solved found = solved.find(panelId);
        return found == null ? null : found.rect();
    }

    private int autoSize(String rule) {
        return switch (rule) {
            case "inventory-rows" -> INV_LABEL_H + inventoryRows() * SLOT_CELL + INV_PAD;
            case "visible-research" -> RESEARCH_HEADER_H + RESEARCH_CARD_H + 4;
            default -> -1;
        };
    }

    private int inventoryRows() {
        int unlocked = Math.max(0,
                Math.min(menu.unlockedSlots(), PlayerInventoryLayout.ITEM_SLOTS));
        return Math.max(1, (unlocked + SLOT_GRID_COLS - 1) / SLOT_GRID_COLS);
    }

    private int visibleItemSlots() {
        return Math.max(0, Math.min(menu.unlockedSlots(), PlayerInventoryLayout.ITEM_SLOTS));
    }

    /** 物品格显示顺序：背包行在上、快捷栏占最后一行（与原版容器屏一致）。 */
    private UiRect itemCell(int itemIndex) {
        if (inventory == null) {
            return null;
        }
        int rows = inventoryRows();
        int row;
        int col;
        if (itemIndex < PlayerInventoryLayout.HOTBAR_SLOTS) {
            row = rows - 1;
            col = itemIndex;
        } else {
            int j = itemIndex - PlayerInventoryLayout.HOTBAR_SLOTS;
            row = j / SLOT_GRID_COLS;
            col = j % SLOT_GRID_COLS;
        }
        if (row < 0 || row >= rows) {
            return null;
        }
        int padX = Math.max(2, (inventory.width() - SLOT_GRID_COLS * SLOT_CELL) / 2);
        int x = inventory.x() + padX + col * SLOT_CELL;
        int y = inventory.y() + INV_LABEL_H + row * SLOT_CELL;
        if (y + SLOT_CELL > inventory.y() + inventory.height() + 1) {
            return null;
        }
        return new UiRect(x, y, SLOT_CELL, SLOT_CELL);
    }

    private UiRect deliveryCell() {
        if (delivery == null) {
            return null;
        }
        return new UiRect(delivery.x() + BUTTON_INSET, delivery.y() + 11, SLOT_CELL, SLOT_CELL);
    }

    private void positionSlots() {
        for (Slot slot : menu.slots) {
            moveSlot(slot, HIDDEN_SLOT, HIDDEN_SLOT);
        }
        UiRect cell = deliveryCell();
        if (cell != null) {
            placeSlot(menu.getSlot(TechTreeMenu.DELIVERY_SLOT), cell);
        }
        for (int i = 0; i < visibleItemSlots(); i++) {
            UiRect itemRect = itemCell(i);
            if (itemRect != null) {
                placeSlot(menu.getSlot(TechTreeMenu.ITEM_SLOT_START + i), itemRect);
            }
        }
    }

    private static void placeSlot(Slot slot, UiRect cell) {
        moveSlot(slot, cell.x() + 1, cell.y() + 1);
    }

    /** {@code Slot.x/y} 是 final：写入口在 core 的 {@link SlotPositions}，屏只管要挪到哪。 */
    private static void moveSlot(Slot slot, int x, int y) {
        SlotPositions.move(slot, x, y);
    }

    // ==================== 画布坐标 ====================

    private int viewLeft() {
        return canvas == null ? 0 : canvas.x();
    }

    private int viewTop() {
        return canvas == null ? 0 : canvas.y();
    }

    private int viewWidth() {
        return canvas == null ? 0 : canvas.width();
    }

    private int viewHeight() {
        return canvas == null ? 0 : canvas.height();
    }

    private boolean insideView(double mouseX, double mouseY) {
        return canvas != null && canvas.contains(mouseX, mouseY);
    }

    /** 内容坐标（未缩放）到屏幕坐标。 */
    private int screenX(double contentX) {
        return (int) Math.round(viewLeft() + panX + contentX * zoom);
    }

    private int screenY(double contentY) {
        return (int) Math.round(viewTop() + panY + contentY * zoom);
    }

    private double toContentX(double mouseX) {
        return (mouseX - viewLeft() - panX) / zoom;
    }

    private double toContentY(double mouseY) {
        return (mouseY - viewTop() - panY) / zoom;
    }

    /** 节点左上角的内容坐标；绘制统一在缩放后的 pose 里进行。 */
    private int nodeX(TechNode node) {
        return layoutCol(node) * COL_STRIDE;
    }

    private int nodeY(TechNode node) {
        return layoutRow(node) * ROW_STRIDE;
    }

    /** 示意图坐标（x/z）优先于页内网格坐标。 */
    private static int layoutCol(TechNode node) {
        return node.x() != null ? node.x() : node.col();
    }

    private static int layoutRow(TechNode node) {
        return node.z() != null ? node.z() : node.row();
    }

    private boolean onPage(TechNode node) {
        return node.page().equals(currentPage);
    }

    private List<TechNode> pageNodes() {
        List<TechNode> nodes = new ArrayList<>();
        for (TechNode node : tree.nodes()) {
            if (onPage(node) && TechClientState.isVisible(node.id())) {
                nodes.add(node);
            }
        }
        return nodes;
    }

    private List<TechTree.Research> visibleResearch() {
        List<TechTree.Research> entries = new ArrayList<>();
        for (TechTree.Research entry : tree.research()) {
            if (!entry.page().equals(currentPage)) {
                continue;
            }
            TechSyncPayload.ResearchState state = TechClientState.researchState(entry.id());
            if (!TechClientState.synced() || (state != null && state.visible())) {
                entries.add(entry);
            }
        }
        return entries;
    }

    private void resetView() {
        if (canvas == null) {
            return;
        }
        int minCol = Integer.MAX_VALUE;
        int maxCol = Integer.MIN_VALUE;
        int minRow = Integer.MAX_VALUE;
        int maxRow = Integer.MIN_VALUE;
        boolean any = false;
        for (TechNode node : pageNodes()) {
            any = true;
            minCol = Math.min(minCol, layoutCol(node));
            maxCol = Math.max(maxCol, layoutCol(node));
            minRow = Math.min(minRow, layoutRow(node));
            maxRow = Math.max(maxRow, layoutRow(node));
        }
        if (!any) {
            panX = viewWidth() / 2.0 - NODE_W * zoom / 2.0;
            panY = viewHeight() / 2.0 - NODE_H * zoom / 2.0;
            return;
        }
        double contentW = (maxCol - minCol) * COL_STRIDE + NODE_W;
        double contentH = (maxRow - minRow) * ROW_STRIDE + NODE_H;
        panX = (viewWidth() - contentW * zoom) / 2.0 - minCol * COL_STRIDE * zoom;
        panY = (viewHeight() - contentH * zoom) / 2.0 - minRow * ROW_STRIDE * zoom;
    }

    private void selectDefault() {
        if (selected != null && onPage(selected) && TechClientState.isVisible(selected.id())) {
            return;
        }
        List<TechNode> nodes = pageNodes();
        select(nodes.isEmpty() ? null : nodes.get(0));
    }

    private void select(TechNode node) {
        selected = node;
        selectedParents = node == null ? List.of() : List.copyOf(prereqIds(node));
        panelScroll = 0;
    }

    private void setPage(String pageId) {
        if (pageId == null || pageId.equals(currentPage)) {
            return;
        }
        currentPage = pageId;
        selected = null;
        selectedParents = List.of();
        panelScroll = 0;
        resetView();
        selectDefault();
    }

    // ==================== 渲染 ====================

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (solved == null) {
            updateLayout();
        }
        if (TechClientState.synced() && !centeredAfterSync) {
            centeredAfterSync = true;
            resetView();
            selectDefault();
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        if (layoutEditing) {
            renderLayoutEditor(graphics, mouseX, mouseY);
        }
    }

    // ==================== 布局编辑（F8：部件对换） ====================

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_F8) {
            layoutEditing = !layoutEditing;
            draggedPanel = null;
            return true;
        }
        if (layoutEditing) {
            // 编辑态吞掉所有按键：数字键会跟快捷栏换物品，ESC 会关屏。
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                layoutEditing = false;
                draggedPanel = null;
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void renderLayoutEditor(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(0, 0, width, height, EDIT_DIM);
        String hovered = panelAt(mouseX, mouseY);
        for (String panel : EDIT_PANELS) {
            UiRect rect = panelRect(panel);
            if (rect == null || rect.width() <= 0 || rect.height() <= 0) {
                continue;
            }
            int color = panel.equals(draggedPanel) ? EDIT_DRAG
                    : panel.equals(hovered) ? EDIT_DROP : EDIT_OUTLINE;
            outline(graphics, rect, color);
            graphics.drawString(font, panel, rect.x() + 3, rect.y() + 3, EDIT_TEXT, true);
        }
        String hint = tr("tech_tree_pack.ui.layout_edit_hint");
        graphics.drawCenteredString(font, hint, width / 2, height - 14, EDIT_TEXT);
    }

    private static void outline(GuiGraphics graphics, UiRect rect, int color) {
        int x1 = rect.x();
        int y1 = rect.y();
        int x2 = x1 + rect.width();
        int y2 = y1 + rect.height();
        graphics.fill(x1, y1, x2, y1 + 1, color);
        graphics.fill(x1, y2 - 1, x2, y2, color);
        graphics.fill(x1, y1, x1 + 1, y2, color);
        graphics.fill(x2 - 1, y1, x2, y2, color);
    }

    private @Nullable String panelAt(double mouseX, double mouseY) {
        for (String panel : EDIT_PANELS) {
            UiRect rect = panelRect(panel);
            if (rect != null && rect.width() > 4 && rect.height() > 4
                    && rect.contains(mouseX, mouseY)) {
                return panel;
            }
        }
        return null;
    }

    /** 松手时对换两个部件：同栏交换顺序，跨栏整栏换边；由纯函数 {@link TechLayoutEdits#swapPanels} 决定。 */
    private void swapPanels(String dragged, String dropped) {
        LayoutNode root = layoutTree != null ? layoutTree : TechLayoutStore.current();
        LayoutNode edited = TechLayoutEdits.swapPanels(root, dragged, dropped);
        if (edited == null) {
            return;
        }
        layoutOverride = null;
        TechLayoutStore.apply(edited);
        updateLayout();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, BACKGROUND);
        drawTabsPanel(graphics);
        drawCanvas(graphics, mouseX, mouseY);
        drawResearchPanel(graphics);
        drawTargetPanel(graphics);
        drawProgressPanel(graphics);
        drawInventoryPanel(graphics);
        drawDeliveryPanel(graphics);
        drawSlotFrames(graphics);
        drawCollapsedStrip(graphics);
        drawDividers(graphics, mouseX, mouseY);
        drawCollapseButton(graphics, mouseX, mouseY);
    }

    /** 原版容器面板：黑边一圈 + 上左白棱 / 下右暗棱 + 板身。 */
    private static void fillPanel(GuiGraphics graphics, UiRect rect) {
        int x = rect.x();
        int y = rect.y();
        int w = rect.width();
        int h = rect.height();
        if (w <= 0 || h <= 0) {
            return;
        }
        graphics.fill(x, y, x + w, y + h, PANEL_BODY);
        graphics.fill(x, y, x + w, y + 1, PANEL_EDGE);
        graphics.fill(x, y + h - 1, x + w, y + h, PANEL_EDGE);
        graphics.fill(x, y, x + 1, y + h, PANEL_EDGE);
        graphics.fill(x + w - 1, y, x + w, y + h, PANEL_EDGE);
        if (w < 4 || h < 4) {
            return;
        }
        graphics.fill(x + 1, y + 1, x + w - 1, y + 2, PANEL_LIGHT);
        graphics.fill(x + 1, y + 1, x + 2, y + h - 1, PANEL_LIGHT);
        graphics.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, PANEL_DARK);
        graphics.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, PANEL_DARK);
    }

    private void drawTabsPanel(GuiGraphics graphics) {
        UiRect panel = panelRect(TechLayoutLoader.PANEL_TABS);
        if (panel == null) {
            return;
        }
        fillPanel(graphics, panel);
        int tabY = panel.y() + Math.max(0, (panel.height() - TAB_ROW_H) / 2);
        int x = panel.x() + TAB_PAD;
        for (TechTree.Page page : tree.pages()) {
            int tabW = tabWidth(page);
            if (x + tabW > panel.x() + panel.width()) {
                break;
            }
            boolean active = page.id().equals(currentPage);
            graphics.fill(x, tabY, x + tabW, tabY + TAB_ROW_H, active ? PANEL_BODY : SLOT_BODY);
            graphics.fill(x, tabY, x + tabW, tabY + 1, PANEL_EDGE);
            graphics.fill(x, tabY + TAB_ROW_H - 1, x + tabW, tabY + TAB_ROW_H, PANEL_EDGE);
            graphics.fill(x, tabY, x + 1, tabY + TAB_ROW_H, PANEL_EDGE);
            graphics.fill(x + tabW - 1, tabY, x + tabW, tabY + TAB_ROW_H, PANEL_EDGE);
            if (active) {
                graphics.fill(x + 1, tabY + 1, x + tabW - 1, tabY + 2, PANEL_LIGHT);
            }
            ItemStack icon = TechItems.stack(page.icon(), page.iconCustomData());
            if (!icon.isEmpty()) {
                graphics.renderItem(icon, x + 2, tabY + 2);
            }
            int color = active ? TEXT : TEXT_DIM;
            graphics.drawString(font, font.plainSubstrByWidth(page.title(), tabW - 24),
                    x + 21, tabY + 6, color, false);
            x += tabW + TAB_GAP;
        }

        String hint = tr("tech_tree_pack.ui.hint");
        int hintW = font.width(hint);
        int hintX = panel.x() + panel.width() - hintW - 4;
        if (hintX >= x + 6) {
            graphics.drawString(font, hint, hintX, tabY + 6, TEXT_DIM, false);
        }
    }

    private int tabWidth(TechTree.Page page) {
        return Math.max(54, 24 + font.width(page.title()) + 8);
    }

    private TechTree.Page tabAt(double mouseX, double mouseY) {
        UiRect panel = panelRect(TechLayoutLoader.PANEL_TABS);
        if (panel == null) {
            return null;
        }
        int tabY = panel.y() + Math.max(0, (panel.height() - TAB_ROW_H) / 2);
        if (mouseY < tabY || mouseY >= tabY + TAB_ROW_H) {
            return null;
        }
        int x = panel.x() + TAB_PAD;
        for (TechTree.Page page : tree.pages()) {
            int tabW = tabWidth(page);
            if (x + tabW > panel.x() + panel.width()) {
                break;
            }
            if (mouseX >= x && mouseX < x + tabW) {
                return page;
            }
            x += tabW + TAB_GAP;
        }
        return null;
    }

    private void drawCanvas(GuiGraphics graphics, int mouseX, int mouseY) {
        if (canvas == null) {
            return;
        }
        graphics.fill(canvas.x() - 1, canvas.y() - 1,
                canvas.x() + canvas.width() + 1, canvas.y() + canvas.height() + 1, 0xFF000000);
        if (canvas.width() <= 0 || canvas.height() <= 0) {
            return;
        }
        graphics.enableScissor(canvas.x(), canvas.y(),
                canvas.x() + canvas.width(), canvas.y() + canvas.height());
        graphics.pose().pushPose();
        graphics.pose().translate((float) (canvas.x() + panX), (float) (canvas.y() + panY), 0.0F);
        graphics.pose().scale((float) zoom, (float) zoom, 1.0F);
        // 高亮连线分层后画：重合时不会被先画的细线盖住。
        drawEdges(graphics, EDGE_NORMAL);
        drawEdges(graphics, EDGE_REQUIRE);
        drawEdges(graphics, EDGE_UNLOCKS);
        for (TechNode node : pageNodes()) {
            drawNode(graphics, node, mouseX, mouseY);
        }
        graphics.pose().popPose();
        graphics.disableScissor();
    }

    private void drawEdges(GuiGraphics graphics, int pass) {
        // 线宽按缩放折算，保证屏幕上至少 1 像素：缩小后不会被抹成看不见的发丝线。
        int unit = Math.max(1, (int) Math.ceil(1.0 / zoom));
        for (TechNode node : pageNodes()) {
            for (String require : prereqIds(node)) {
                TechNode from = tree.node(require);
                if (from == null || !onPage(from) || !TechClientState.isVisible(from.id())) {
                    continue;
                }
                if (edgePass(node, require) != pass) {
                    continue;
                }
                int x1 = nodeX(from) + NODE_W;
                int y1 = nodeY(from) + NODE_H / 2;
                int x2 = nodeX(node);
                int y2 = nodeY(node) + NODE_H / 2;
                int mid = (x1 + x2) / 2;
                // 子节点在父节点左侧 = 反向连线（示意图坐标里常见的回流），用黄色区分。
                int color = pass == EDGE_REQUIRE ? HIGHLIGHT
                        : pass == EDGE_UNLOCKS ? UNLOCK_HIGHLIGHT
                        : x2 < x1 ? BACKWARD_COLOR
                        : TechClientState.isUnlocked(require) ? 0xFF6FBF5A : 0xFF4A4A4A;
                int thick = pass == EDGE_NORMAL ? unit : unit * 2;
                graphics.fill(Math.min(x1, mid), y1 - thick, Math.max(x1, mid), y1 + thick, color);
                graphics.fill(mid - thick, Math.min(y1, y2), mid + thick, Math.max(y1, y2), color);
                graphics.fill(Math.min(mid, x2), y2 - thick, Math.max(mid, x2), y2 + thick, color);
            }
        }
    }

    /** 连线归属：选中节点的解锁需求（蓝）/ 选中节点通向的可解锁条目（黄）/ 普通。 */
    private int edgePass(TechNode node, String require) {
        if (selected == null) {
            return EDGE_NORMAL;
        }
        if (selected == node && selectedParents.contains(require)) {
            return EDGE_REQUIRE;
        }
        if (selected.id().equals(require) && isUnlockChild(node)) {
            return EDGE_UNLOCKS;
        }
        return EDGE_NORMAL;
    }

    /** node 以选中节点为解锁需求、且当前条件已满足但尚未解锁：即「可解锁」条目。 */
    private boolean isUnlockChild(TechNode node) {
        return selected != null && selected != node
                && TechClientState.isMet(node.id())
                && !TechClientState.isUnlocked(node.id())
                && prereqIds(node).contains(selected.id());
    }

    private void drawNode(GuiGraphics graphics, TechNode node, int mouseX, int mouseY) {
        int x = nodeX(node);
        int y = nodeY(node);
        boolean unlocked = TechClientState.isUnlocked(node.id());
        boolean met = TechClientState.isMet(node.id());
        boolean parent = selectedParents.contains(node.id());
        boolean unlockChild = isUnlockChild(node);
        boolean selectedMet = selected == node && met && !unlocked;

        int fill = unlocked ? 0xFF27401F : met ? 0xFF43391C : 0xFF232323;
        int border = selected == node ? 0xFFFFFFFF
                : parent ? HIGHLIGHT
                : unlockChild ? UNLOCK_HIGHLIGHT
                : unlocked ? 0xFF6FBF5A : 0xFF555555;
        if (parent) {
            graphics.fill(x - 2, y - 2, x + NODE_W + 2, y + NODE_H + 2, HIGHLIGHT);
        } else if (unlockChild || selectedMet) {
            graphics.fill(x - 2, y - 2, x + NODE_W + 2, y + NODE_H + 2, UNLOCK_HIGHLIGHT);
        }
        graphics.fill(x, y, x + NODE_W, y + NODE_H, fill);
        graphics.fill(x, y, x + NODE_W, y + 1, border);
        graphics.fill(x, y + NODE_H - 1, x + NODE_W, y + NODE_H, border);
        graphics.fill(x, y, x + 1, y + NODE_H, border);
        graphics.fill(x + NODE_W - 1, y, x + NODE_W, y + NODE_H, border);

        ItemStack icon = TechItems.stack(node.icon(), node.iconCustomData());
        if (zoom < ICON_ONLY_ZOOM) {
            // 缩小到文字不可读时只留图标：卡片居中一个 16×16 的物品。
            if (!icon.isEmpty()) {
                graphics.renderItem(icon, x + (NODE_W - 16) / 2, y + (NODE_H - 16) / 2);
            }
            return;
        }
        if (!icon.isEmpty()) {
            graphics.renderItem(icon, x + 5, y + 6);
        }
        drawNodeTitle(graphics, node, x, y, mouseX, mouseY);

        String state = unlocked ? tr("tech_tree_pack.ui.unlocked")
                : met ? tr("tech_tree_pack.ui.available") : tr("tech_tree_pack.ui.locked");
        int stateColor = unlocked ? NODE_OK : met ? NODE_MET : NODE_DIM;
        graphics.drawString(font, font.plainSubstrByWidth(state, NODE_W - 10),
                x + 5, y + 26, stateColor, false);
        drawProgressBar(graphics, x + 5, y + NODE_H - 5, NODE_W - 10, 3,
                node, TechClientState.progress(node.id()), unlocked);
    }

    /** 标题超出卡片宽度时，悬停或选中后横向滚动（与可提交研究按钮同一套策略）。 */
    private void drawNodeTitle(GuiGraphics graphics, TechNode node, int x, int y, double mouseX, double mouseY) {
        int maxW = NODE_W - 28;
        String title = node.title();
        int textW = font.width(title);
        double wx = toContentX(mouseX);
        double wy = toContentY(mouseY);
        boolean hovered = wx >= x && wx < x + NODE_W && wy >= y && wy < y + NODE_H;
        if (textW <= maxW || (!hovered && !node.equals(selected))) {
            graphics.drawString(font, font.plainSubstrByWidth(title, maxW), x + 25, y + 7, NODE_TEXT, false);
            return;
        }
        int span = textW + 24;
        int phase = (int) ((System.currentTimeMillis() / 30L) % span);
        int offset = phase < 12 ? 0 : phase - 12;
        // 裁剪矩形是屏幕坐标，不随 pose 缩放。
        graphics.enableScissor(screenX(x + 25), screenY(y + 4), screenX(x + NODE_W - 3), screenY(y + 20));
        graphics.drawString(font, title, x + 25 - offset, y + 7, NODE_TEXT, false);
        graphics.disableScissor();
    }

    private void drawResearchPanel(GuiGraphics graphics) {
        UiRect panel = research;
        if (panel == null) {
            return;
        }
        fillPanel(graphics, panel);
        String heading = tr("tech_tree_pack.ui.research");
        graphics.drawString(font, heading, panel.x() + 4, panel.y() + 3, TEXT_DIM, false);

        List<TechTree.Research> entries = visibleResearch();
        if (entries.isEmpty()) {
            graphics.drawString(font, tr("tech_tree_pack.ui.no_research"),
                    panel.x() + 4, panel.y() + 24, TEXT_DIM, false);
            return;
        }
        graphics.enableScissor(panel.x(), panel.y(),
                panel.x() + panel.width(), panel.y() + panel.height());
        int x = panel.x() + 2;
        int cardY = panel.y() + RESEARCH_HEADER_H - 1;
        for (TechTree.Research entry : entries) {
            if (x + RESEARCH_CARD_W > panel.x() + panel.width() - 2) {
                break;
            }
            drawResearchCard(graphics, entry, x, cardY);
            x += RESEARCH_CARD_W + RESEARCH_CARD_GAP;
        }
        graphics.disableScissor();
    }

    private void drawResearchCard(GuiGraphics graphics, TechTree.Research entry, int x, int y) {
        TechSyncPayload.ResearchState state = TechClientState.researchState(entry.id());
        boolean ready = state == null || state.ready();
        long remaining = state == null || state.readyAtMillis() <= 0
                ? 0L : state.readyAtMillis() - System.currentTimeMillis();
        // 提交只从交付槽扣物品：可用性按槽里的数量算，和背包无关。
        boolean affordable = canAffordInDelivery(entry.costs());
        TechNode target = tree.node(TechClientState.activeNode());
        boolean hasTarget = target != null;
        boolean bonus = hasTarget && TechTiers.autoComplete(
                TechClientState.progress(target.id()).auto(), target.researchCost());
        boolean targetComplete = hasTarget && TechTiers.completed(
                TechClientState.progress(target.id()).auto(),
                TechClientState.progress(target.id()).manual(),
                target.researchCost());
        boolean enabled = ready && affordable && hasTarget && !targetComplete
                && TechClientState.boundPos() != null;

        fillPanel(graphics, new UiRect(x, y, RESEARCH_CARD_W, RESEARCH_CARD_H));

        Item icon = TechItems.resolve(entry.icon());
        if (icon != null) {
            graphics.renderItem(new ItemStack(icon), x + 4, y + 4);
        }
        graphics.drawString(font, font.plainSubstrByWidth(entry.title(), RESEARCH_CARD_W - 26),
                x + 23, y + 5, TEXT, false);
        String costText = entry.costs().isEmpty()
                ? tr("tech_tree_pack.ui.no_cost") : describeCosts(entry.costs());
        graphics.drawString(font, font.plainSubstrByWidth(costText, RESEARCH_CARD_W - 10),
                x + 5, y + 17, affordable ? OK_COLOR : BAD_COLOR, false);
        graphics.drawString(font, tr(bonus
                        ? "tech_tree_pack.ui.points_reward_bonus" : "tech_tree_pack.ui.points_reward",
                        entry.points()),
                x + 5, y + 26, MET_COLOR, false);

        int bx = x + 4;
        int by = y + RESEARCH_CARD_H - RESEARCH_BUTTON_H - 2;
        int bw = RESEARCH_CARD_W - 8;
        String label;
        int color;
        int textColor = 0xFFFFFFFF;
        if (!ready) {
            label = tr("tech_tree_pack.ui.cooldown", (remaining + 999) / 1000);
            color = BUTTON_DISABLED;
            textColor = TEXT;
        } else if (!affordable) {
            label = tr("tech_tree_pack.ui.insufficient");
            color = BUTTON_BAD;
        } else if (!hasTarget) {
            label = tr("tech_tree_pack.ui.select_research_first");
            color = BUTTON_DISABLED;
            textColor = TEXT;
        } else if (targetComplete) {
            label = tr("tech_tree_pack.ui.research_done");
            color = BUTTON_DONE;
        } else {
            label = tr("tech_tree_pack.ui.submit");
            color = enabled ? BUTTON_ENABLED : BUTTON_DISABLED;
            if (!enabled) {
                textColor = TEXT;
            }
        }
        drawButton(graphics, bx, by, bw, RESEARCH_BUTTON_H, color, label, textColor);
    }

    private TechTree.Research researchButtonAt(double mouseX, double mouseY) {
        UiRect panel = research;
        if (panel == null) {
            return null;
        }
        int x = panel.x() + 2;
        int cardY = panel.y() + RESEARCH_HEADER_H - 1;
        int by = cardY + RESEARCH_CARD_H - RESEARCH_BUTTON_H - 2;
        for (TechTree.Research entry : visibleResearch()) {
            if (x + RESEARCH_CARD_W > panel.x() + panel.width() - 2) {
                break;
            }
            if (mouseX >= x + 4 && mouseX < x + RESEARCH_CARD_W - 4
                    && mouseY >= by && mouseY < by + RESEARCH_BUTTON_H) {
                return entry;
            }
            x += RESEARCH_CARD_W + RESEARCH_CARD_GAP;
        }
        return null;
    }

    private void drawTargetPanel(GuiGraphics graphics) {
        UiRect panel = target;
        if (panel == null) {
            return;
        }
        fillPanel(graphics, panel);
        int ix = panel.x() + BUTTON_INSET;
        int innerW = Math.max(0, panel.width() - BUTTON_INSET * 2);
        TechNode activeNode = tree.node(TechClientState.activeNode());
        String targetTitle = activeNode == null
                ? tr("tech_tree_pack.ui.no_research_target") : activeNode.title();
        // 折叠按钮压在右列顶栏右上角，标题要给它让出宽度才不会被盖住。
        UiRect collapse = collapseButtonRect();
        int reserve = !collapsibleCollapsed && collapse != null
                && collapse.y() < panel.y() + panel.height()
                && collapse.x() + collapse.width() > panel.x() ? collapse.width() + 4 : 0;
        graphics.drawString(font, font.plainSubstrByWidth(
                        tr("tech_tree_pack.ui.research_target", targetTitle),
                        Math.max(24, innerW - reserve)),
                ix, panel.y() + 3, activeNode == null ? TEXT_DIM : MET_COLOR, false);

        if (targetButton != null) {
            drawTargetButton(graphics, targetButton);
        }
    }

    /** 研究目标按钮：无目标时用当前选中节点开始，有目标时停止（同一时间只研究一个节点）。 */
    private void drawTargetButton(GuiGraphics graphics, UiRect rect) {
        String active = TechClientState.activeNode();
        String label;
        int color;
        int textColor = 0xFFFFFFFF;
        boolean enabled = false;
        if (!active.isEmpty()) {
            label = tr("tech_tree_pack.ui.stop_research");
            enabled = TechClientState.boundPos() != null;
            color = enabled ? BUTTON_BAD : BUTTON_DISABLED;
        } else if (selected == null || TechClientState.isUnlocked(selected.id())) {
            label = tr("tech_tree_pack.ui.start_research");
            color = BUTTON_DISABLED;
        } else if (!TechClientState.isMet(selected.id())) {
            label = tr("tech_tree_pack.ui.research_unmet");
            color = BUTTON_DISABLED;
        } else {
            label = tr("tech_tree_pack.ui.start_research");
            enabled = TechClientState.boundPos() != null;
            color = enabled ? BUTTON_ENABLED : BUTTON_DISABLED;
        }
        if (!enabled) {
            textColor = TEXT;
        }
        drawButton(graphics, rect.x(), rect.y(), rect.width(), rect.height(), color, label, textColor);
    }

    private void drawProgressPanel(GuiGraphics graphics) {
        UiRect panel = progress;
        if (panel == null) {
            return;
        }
        fillPanel(graphics, panel);
        if (upgradeButton != null) {
            drawUpgradeButton(graphics, upgradeButton);
            int dividerY = Math.min(panel.y() + panel.height() - 1, panel.y() + progressTopInset() - 2);
            graphics.fill(panel.x() + 1, dividerY, panel.x() + panel.width() - 1, dividerY + 1, PANEL_DARK);
        }

        int contentTop = progressContentTop();
        int contentBottom = progressContentBottom();
        int viewH = Math.max(0, contentBottom - contentTop);
        int ix = panel.x() + BUTTON_INSET;
        int innerW = Math.max(0, panel.width() - BUTTON_INSET * 2);

        graphics.enableScissor(panel.x() + 1, contentTop,
                Math.max(panel.x() + 1, panel.x() + panel.width() - 1), contentBottom);
        int y = contentTop - panelScroll;
        int contentStart = y;

        TechTree.TableSpec.Upgrade upgrade = nextUpgrade();
        if (upgrade != null) {
            graphics.drawString(font, tr("tech_tree_pack.ui.upgrade_costs", roman(upgrade.to())),
                    ix, y, TEXT, false);
            y += 12;
            for (TechCost cost : upgrade.costs()) {
                y = drawCostRow(graphics, cost, ix, y, innerW);
            }
            y += 4;
        }

        if (selected == null) {
            graphics.drawString(font, tr("tech_tree_pack.ui.no_selection"),
                    ix, y, TEXT_DIM, false);
            y += 12;
        } else {
            graphics.drawString(font, font.plainSubstrByWidth(selected.title(), innerW),
                    ix, y, TEXT, false);
            y += 14;
            for (FormattedCharSequence line : font.split(Component.literal(selected.desc()), innerW)) {
                graphics.drawString(font, line, ix, y, TEXT_DIM, false);
                y += 10;
            }
            y += 4;

            if (!selected.requirements().isEmpty()) {
                graphics.drawString(font, tr("tech_tree_pack.ui.requirements"), ix, y, TEXT, false);
                y += 12;
                boolean met = TechClientState.isMet(selected.id());
                for (TechRequirement requirement : selected.requirements()) {
                    y = drawRequirementRow(graphics, requirement, met, ix, y, innerW);
                }
            }

            if (!selected.costs().isEmpty()) {
                y += 2;
                graphics.drawString(font, tr("tech_tree_pack.ui.costs"), ix, y, TEXT, false);
                y += 12;
                for (TechCost cost : selected.costs()) {
                    y = drawCostRow(graphics, cost, ix, y, innerW);
                }
            }

            y += 4;
            y = drawResearchProgress(graphics, selected, ix, y, innerW);
        }

        graphics.disableScissor();

        lastPanelContentHeight = y - contentStart;
        int maxScroll = Math.max(0, lastPanelContentHeight - viewH);
        if (panelScroll > maxScroll) {
            panelScroll = maxScroll;
        }
        drawScrollbar(graphics, contentTop, contentBottom, viewH);

        if (unlockButton != null) {
            drawUnlockButton(graphics, unlockButton);
        }
    }

    /** 顶栏只为升级按钮留位；升级关闭时不留空条。 */
    private int progressTopInset() {
        return upgradeButton != null ? 22 : 3;
    }

    private int progressContentTop() {
        return progress == null ? 0 : progress.y() + progressTopInset();
    }

    private int progressContentBottom() {
        if (progress == null) {
            return 0;
        }
        int bottom = progress.y() + progress.height() - 2;
        if (unlockButton != null) {
            bottom = Math.min(bottom, unlockButton.y() - 3);
        }
        return Math.max(progress.y() + progressTopInset(), bottom);
    }

    /** 研究台升级按钮：按 table.upgrades 逐级升级（无下一级时按钮整块不出现）。 */
    private void drawUpgradeButton(GuiGraphics graphics, UiRect rect) {
        TechTree.TableSpec.Upgrade upgrade = nextUpgrade();
        if (upgrade == null) {
            return;
        }
        boolean ok = canAfford(upgrade.costs());
        String label = tr("tech_tree_pack.ui.upgrade_table", roman(upgrade.to()));
        boolean enabled = ok && TechClientState.boundPos() != null;
        int color = enabled ? BUTTON_ENABLED : ok ? BUTTON_DISABLED : BUTTON_BAD;
        drawButton(graphics, rect.x(), rect.y(), rect.width(), rect.height(), color,
                label, enabled ? 0xFFFFFFFF : TEXT);
    }

    /** 两段式进度条：蓝色 = 自动研究（转换机），金色 = 手动（提交物品 / 任务）；已解锁整条变绿。 */
    private void drawProgressBar(GuiGraphics graphics, int x, int y, int w, int h,
                                 TechNode node, TechSyncPayload.ProgressState state, boolean unlocked) {
        graphics.fill(x, y, x + w, y + h, PROGRESS_TRACK);
        int cost = TechTiers.effectiveCost(node.researchCost(), state.auto());
        if (unlocked) {
            graphics.fill(x, y, x + w, y + h, BAR_OK);
            return;
        }
        if (cost <= 0) {
            return;
        }
        int autoPart = Math.max(0, Math.min(state.auto(), cost));
        int manualPart = Math.max(0, Math.min(state.manual(), cost - autoPart));
        int autoW = (int) Math.round((double) w * autoPart / cost);
        int manualW = (int) Math.round((double) w * manualPart / cost);
        if (autoW > 0) {
            graphics.fill(x, y, x + autoW, y + h, AUTO_COLOR);
        }
        if (manualW > 0) {
            graphics.fill(x + autoW, y, x + autoW + manualW, y + h, MANUAL_COLOR);
        }
    }

    private int drawResearchProgress(GuiGraphics graphics, TechNode node, int x, int y, int w) {
        TechSyncPayload.ProgressState state = TechClientState.progress(node.id());
        int rawCost = node.researchCost();
        int cost = TechTiers.effectiveCost(rawCost, state.auto());
        boolean unlocked = TechClientState.isUnlocked(node.id());

        graphics.drawString(font, tr("tech_tree_pack.ui.research_progress"), x, y, TEXT, false);
        y += 12;
        drawProgressBar(graphics, x, y, w, 4, node, state, unlocked);
        y += 8;

        int total = Math.min(state.total(), cost);
        int autoPct = cost <= 0 ? 0 : Math.min(state.auto(), cost) * 100 / cost;
        int manualPct = cost <= 0 ? 0 : Math.max(0, total * 100 / cost - autoPct);
        graphics.drawString(font, font.plainSubstrByWidth(
                        tr("tech_tree_pack.ui.progress_split", autoPct, manualPct), w),
                x, y, TEXT_DIM, false);
        y += 11;
        graphics.drawString(font, font.plainSubstrByWidth(
                        tr("tech_tree_pack.ui.progress_total", total, cost), w),
                x, y, unlocked || total >= cost ? OK_COLOR : TEXT_DIM, false);
        y += 11;
        if (!unlocked && rawCost > 0) {
            List<ResourceLocation> pool = tree.researchItemsFor(node);
            if (!pool.isEmpty()) {
                int value = Math.max(1, rawCost / 8);
                int totalItems = (rawCost + value - 1) / value;
                int needItems = (Math.max(0, cost - total) + value - 1) / value;
                Item coupon = TechItems.resolve(pool.get(0));
                if (coupon != null) {
                    graphics.renderItem(new ItemStack(coupon), x, y);
                }
                graphics.drawString(font, font.plainSubstrByWidth(
                                tr("tech_tree_pack.ui.research_items", needItems, totalItems),
                                Math.max(0, w - 18)),
                        x + 18, y + 4, needItems > 0 ? TEXT_DIM : OK_COLOR, false);
                y += 18;
            }
        }
        if (!unlocked && TechTiers.autoComplete(state.auto(), rawCost)) {
            graphics.drawString(font, font.plainSubstrByWidth(
                            tr("tech_tree_pack.ui.manual_bonus"), w),
                    x, y, MET_COLOR, false);
            y += 11;
        }
        return y;
    }

    /** 原版 button 结构：黑边一圈，内侧上亮下暗；板身颜色只表达状态。 */
    private void drawButton(GuiGraphics graphics, int x, int y, int w, int h,
                            int body, String label, int labelColor) {
        if (w <= 0 || h <= 0) {
            return;
        }
        graphics.fill(x, y, x + w, y + h, body);
        graphics.fill(x, y, x + w, y + 1, BUTTON_EDGE);
        graphics.fill(x, y + h - 1, x + w, y + h, BUTTON_EDGE);
        graphics.fill(x, y, x + 1, y + h, BUTTON_EDGE);
        graphics.fill(x + w - 1, y, x + w, y + h, BUTTON_EDGE);
        if (h > 3) {
            graphics.fill(x + 1, y + 1, x + w - 1, y + 2, BUTTON_LIGHT);
        }
        if (h > 4) {
            graphics.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, BUTTON_DARK);
        }
        drawButtonLabel(graphics, label, x + 2, y + (h - 8) / 2, w - 4, labelColor);
    }

    /** 按钮文字：放得下就居中，放不下就自动横向滚动（marquee）。 */
    private void drawButtonLabel(GuiGraphics graphics, String label, int x, int y, int w, int color) {
        if (w <= 0) {
            return;
        }
        graphics.enableScissor(x, y - 1, x + w, y + 10);
        int textW = font.width(label);
        if (textW <= w) {
            graphics.drawString(font, label, x + (w - textW) / 2, y, color, false);
        } else {
            int gap = 24;
            int span = textW + gap;
            int offset = (int) ((System.currentTimeMillis() / 40) % span);
            graphics.drawString(font, label, x - offset, y, color, false);
            graphics.drawString(font, label, x - offset + span, y, color, false);
        }
        graphics.disableScissor();
    }

    private int drawCostRow(GuiGraphics graphics, TechCost cost, int x, int y, int w) {
        boolean ok = canPay(cost);
        int color = ok ? OK_COLOR : BAD_COLOR;
        if (cost instanceof TechCost.ItemCost itemCost) {
            Item item = TechItems.resolve(itemCost.itemId());
            if (item != null) {
                ItemStack stack = new ItemStack(item);
                graphics.renderItem(stack, x, y);
                String name = stack.getHoverName().getString();
                graphics.drawString(font, font.plainSubstrByWidth(name, w - 48),
                        x + 18, y + 4, color, false);
                graphics.drawString(font, "×" + cost.amount(), x + w - 26, y + 4, color, false);
                return y + 18;
            }
        }
        String line = (ok ? "[OK] " : "[X] ") + cost.describePlain();
        graphics.drawString(font, font.plainSubstrByWidth(line, w), x, y + 3, color, false);
        return y + 12;
    }

    private int drawRequirementRow(GuiGraphics graphics, TechRequirement requirement,
                                   boolean met, int x, int y, int w) {
        int color = met ? OK_COLOR : BAD_COLOR;
        if ("item".equals(requirement.type())) {
            Item item = TechItems.resolve(ResourceLocation.tryParse(requirement.string("item", "")));
            if (item != null) {
                ItemStack stack = new ItemStack(item);
                graphics.renderItem(stack, x, y);
                String suffix = requirement.consumesItem()
                        ? " ×" + requirement.integer("count", 1) : "";
                String name = stack.getHoverName().getString() + suffix;
                graphics.drawString(font, font.plainSubstrByWidth(name, w - 18),
                        x + 18, y + 4, color, false);
                return y + 18;
            }
        }
        String line = (met ? "[OK] " : "[X] ")
                + describeMasked(requirement).getString();
        graphics.drawString(font, font.plainSubstrByWidth(line, w), x, y + 3, color, false);
        return y + 12;
    }

    /**
     * 条件说明里的前置节点名按「已研发才显示真名」处理：未研发的换成 ???，
     * 免得整棵树的名字从描述里提前漏出去。
     */
    private Component describeMasked(TechRequirement requirement) {
        String type = requirement.type() == null ? "" : requirement.type();
        return switch (type) {
            case "all", "any" -> {
                StringBuilder text = new StringBuilder();
                String sep = "any".equals(type) ? " / " : " + ";
                for (TechRequirement child : requirement.children()) {
                    if (text.length() > 0) {
                        text.append(sep);
                    }
                    text.append(describeMasked(child).getString());
                }
                yield Component.literal(text.toString());
            }
            case "tech" -> {
                List<String> labels = new ArrayList<>();
                for (String id : requirement.strings("nodes")) {
                    TechNode node = tree.node(id);
                    labels.add(TechClientState.isUnlocked(id)
                            ? (node != null ? node.title() : id) : "???");
                }
                yield Component.translatable("tech_tree_pack.req.tech", String.join(", ", labels));
            }
            default -> TechRequirementEngine.describe(requirement);
        };
    }

    private void drawScrollbar(GuiGraphics graphics, int top, int bottom, int viewH) {
        if (lastPanelContentHeight <= viewH || progress == null) {
            return;
        }
        int x = progress.x() + progress.width() - 4;
        graphics.fill(x, top, x + 2, bottom, PANEL_EDGE);
        int thumbH = Math.max(16, viewH * viewH / lastPanelContentHeight);
        int maxScroll = lastPanelContentHeight - viewH;
        int thumbY = top + (int) ((long) (viewH - thumbH) * panelScroll / maxScroll);
        graphics.fill(x, thumbY, x + 2, thumbY + thumbH, SLOT_BODY);
    }

    private void drawUnlockButton(GuiGraphics graphics, UiRect rect) {
        if (selected == null) {
            return;
        }
        boolean unlocked = TechClientState.isUnlocked(selected.id());
        boolean met = TechClientState.isMet(selected.id());
        TechSyncPayload.ProgressState selectedProgress = TechClientState.progress(selected.id());
        boolean researched = TechTiers.completed(selectedProgress.auto(), selectedProgress.manual(),
                selected.researchCost());
        boolean affordable = canAfford(selected);

        String label;
        int color;
        int textColor = 0xFFFFFFFF;
        if (unlocked) {
            label = tr("tech_tree_pack.ui.unlocked");
            color = BUTTON_DONE;
        } else if (!met) {
            label = tr("tech_tree_pack.ui.locked");
            color = BUTTON_DISABLED;
            textColor = TEXT;
        } else if (!researched) {
            label = tr("tech_tree_pack.ui.research_incomplete");
            color = BUTTON_BAD;
        } else if (!affordable) {
            label = tr("tech_tree_pack.ui.insufficient");
            color = BUTTON_BAD;
        } else {
            label = tr("tech_tree_pack.ui.unlock");
            color = BUTTON_ENABLED;
        }
        drawButton(graphics, rect.x(), rect.y(), rect.width(), rect.height(), color, label, textColor);
    }

    private void drawInventoryPanel(GuiGraphics graphics) {
        if (inventory == null) {
            return;
        }
        fillPanel(graphics, inventory);
        graphics.drawString(font, tr("tech_tree_pack.ui.inventory"),
                inventory.x() + BUTTON_INSET, inventory.y() + 2, TEXT_DIM, false);
    }

    private void drawDeliveryPanel(GuiGraphics graphics) {
        if (delivery == null) {
            return;
        }
        fillPanel(graphics, delivery);
        graphics.drawString(font, tr("tech_tree_pack.ui.delivery"),
                delivery.x() + BUTTON_INSET, delivery.y() + 2, TEXT_DIM, false);
        int tx = delivery.x() + BUTTON_INSET + SLOT_CELL + 6;
        int tw = delivery.x() + delivery.width() - tx - 4;
        graphics.drawString(font, font.plainSubstrByWidth(
                        tr("tech_tree_pack.ui.delivery_hint"), Math.max(0, tw)),
                tx, delivery.y() + 14, TEXT_DIM, false);
    }

    /** 所有可见槽的 18×18 底框：原版 renderSlot 只画物品，格底由屏自己补。 */
    private void drawSlotFrames(GuiGraphics graphics) {
        UiRect cell = deliveryCell();
        if (cell != null) {
            drawSlotFrame(graphics, cell);
        }
        for (int i = 0; i < visibleItemSlots(); i++) {
            UiRect itemRect = itemCell(i);
            if (itemRect != null) {
                drawSlotFrame(graphics, itemRect);
            }
        }
    }

    /** 原版 slot 精灵：槽底 #8B8B8B，上左暗棱 #373737、下右亮棱 #FFFFFF（凹槽观感）。 */
    private static void drawSlotFrame(GuiGraphics graphics, UiRect cell) {
        int x = cell.x();
        int y = cell.y();
        graphics.fill(x, y, x + SLOT_CELL, y + SLOT_CELL, SLOT_BODY);
        graphics.fill(x, y, x + SLOT_CELL, y + 1, SLOT_DARK);
        graphics.fill(x, y, x + 1, y + SLOT_CELL, SLOT_DARK);
        graphics.fill(x, y + SLOT_CELL - 1, x + SLOT_CELL, y + SLOT_CELL, SLOT_LIGHT);
        graphics.fill(x + SLOT_CELL - 1, y, x + SLOT_CELL, y + SLOT_CELL, SLOT_LIGHT);
    }

    /** 右列折叠后只剩一条窄条：底与边框；展开按钮由 {@link #drawCollapseButton} 统一画。 */
    private void drawCollapsedStrip(GuiGraphics graphics) {
        if (!collapsibleCollapsed) {
            return;
        }
        if (collapsibleRect == null) {
            return;
        }
        fillPanel(graphics, collapsibleRect);
    }

    /** 常态显示分栏线（可拖提示），悬停/拖动时加粗提亮。 */
    private void drawDividers(GuiGraphics graphics, int mouseX, int mouseY) {
        for (Divider divider : dividers) {
            UiRect hit = divider.hit();
            boolean hot = isActive(divider) || hit.contains(mouseX, mouseY);
            int color = hot ? HIGHLIGHT : DIVIDER;
            int thickness = hot ? 3 : 1;
            if (divider.row()) {
                int x = hit.x() + hit.width() / 2 - thickness / 2;
                graphics.fill(x, hit.y(), x + thickness, hit.y() + hit.height(), color);
            } else {
                int y = hit.y() + hit.height() / 2 - thickness / 2;
                graphics.fill(hit.x(), y, hit.x() + hit.width(), y + thickness, color);
            }
        }
    }

    /** 拖拽中每帧重解，{@link Divider} 记录会重建，所以按路径而不是引用认「同一条线」。 */
    private boolean isActive(Divider divider) {
        return activeDivider != null
                && activeDivider.index() == divider.index()
                && java.util.Arrays.equals(activeDivider.parentPath(), divider.parentPath());
    }

    /** 折叠/展开按钮：展开态在右列顶栏右上角，折叠态在窄条中央。 */
    private void drawCollapseButton(GuiGraphics graphics, int mouseX, int mouseY) {
        UiRect button = collapseButtonRect();
        if (button == null || button.width() <= 0 || button.height() <= 0) {
            return;
        }
        boolean hovered = button.contains(mouseX, mouseY);
        int w = button.width();
        int h = button.height();
        graphics.fill(button.x(), button.y(), button.x() + w, button.y() + h,
                hovered ? PANEL_BODY : SLOT_BODY);
        graphics.fill(button.x(), button.y(), button.x() + w, button.y() + 1, BUTTON_EDGE);
        graphics.fill(button.x(), button.y() + h - 1, button.x() + w, button.y() + h, BUTTON_EDGE);
        graphics.fill(button.x(), button.y(), button.x() + 1, button.y() + h, BUTTON_EDGE);
        graphics.fill(button.x() + w - 1, button.y(), button.x() + w, button.y() + h, BUTTON_EDGE);
        if (h > 3) {
            graphics.fill(button.x() + 1, button.y() + 1, button.x() + w - 1, button.y() + 2, PANEL_LIGHT);
        }
        String glyph = collapsibleCollapsed ? "»" : "«";
        graphics.drawString(font, glyph,
                button.x() + (w - font.width(glyph)) / 2,
                button.y() + (h - 8) / 2, TEXT, false);
    }

    // ==================== 交互 ====================

    /** 只认屏上真摆出来的槽：藏到 -9999 的槽不参与命中，否则点击会打到看不见的格。 */
    private Slot slotAt(double mouseX, double mouseY) {
        for (Slot slot : menu.slots) {
            if (slot.x <= HIDDEN_SLOT / 2 || slot.y <= HIDDEN_SLOT / 2) {
                continue;
            }
            if (mouseX >= slot.x && mouseX < slot.x + 16
                    && mouseY >= slot.y && mouseY < slot.y + 16) {
                return slot;
            }
        }
        return null;
    }

    private TechNode nodeAt(double mouseX, double mouseY) {
        double wx = toContentX(mouseX);
        double wy = toContentY(mouseY);
        for (TechNode node : pageNodes()) {
            int x = nodeX(node);
            int y = nodeY(node);
            if (wx >= x && wx < x + NODE_W && wy >= y && wy < y + NODE_H) {
                return node;
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (layoutEditing) {
            draggedPanel = button == 0 ? panelAt(mouseX, mouseY) : null;
            return true;
        }
        if (slotAt(mouseX, mouseY) != null) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        UiRect collapse = collapseButtonRect();
        if (collapse != null && collapse.contains(mouseX, mouseY)) {
            toggleCollapsed();
            return true;
        }
        TechTree.Page tab = tabAt(mouseX, mouseY);
        if (tab != null) {
            setPage(tab.id());
            return true;
        }
        if (targetButton != null && targetButton.contains(mouseX, mouseY)) {
            String active = TechClientState.activeNode();
            if (!active.isEmpty()) {
                PacketDistributor.sendToServer(new TechResearchTargetPayload(
                        "", TechClientState.boundPos()));
            } else if (canStartResearch()) {
                PacketDistributor.sendToServer(new TechResearchTargetPayload(
                        selected.id(), TechClientState.boundPos()));
            }
            return true;
        }
        if (upgradeButton != null && upgradeButton.contains(mouseX, mouseY)) {
            if (canUpgrade()) {
                PacketDistributor.sendToServer(new TechUpgradePayload(TechClientState.boundPos()));
            }
            return true;
        }
        TechTree.Research researchEntry = researchButtonAt(mouseX, mouseY);
        if (researchEntry != null) {
            if (canSubmit(researchEntry)) {
                PacketDistributor.sendToServer(new TechSubmitPayload(
                        researchEntry.id(), TechClientState.boundPos()));
            }
            return true;
        }
        if (selected != null && unlockButton != null && unlockButton.contains(mouseX, mouseY)) {
            if (canUnlock(selected)) {
                PacketDistributor.sendToServer(new TechUnlockPayload(
                        selected.id(), TechClientState.boundPos()));
            }
            return true;
        }
        Divider divider = dividerAt(mouseX, mouseY);
        if (divider != null) {
            // 只挂上，不立刻改树：auto 侧一旦被写就转 fixed，单纯点一下不该冻住它。
            activeDivider = divider;
            return true;
        }
        if (insideView(mouseX, mouseY)) {
            TechNode hit = nodeAt(mouseX, mouseY);
            if (hit != null) {
                select(hit);
            } else {
                dragging = true;
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button,
                                double dragX, double dragY) {
        if (layoutEditing) {
            return true;
        }
        if (activeDivider != null) {
            dragDivider(activeDivider, mouseX, mouseY);
            return true;
        }
        if (dragging) {
            panX += dragX;
            panY += dragY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (layoutEditing) {
            if (button == 0 && draggedPanel != null) {
                String dropped = panelAt(mouseX, mouseY);
                if (dropped != null && !dropped.equals(draggedPanel)) {
                    swapPanels(draggedPanel, dropped);
                }
            }
            draggedPanel = null;
            return true;
        }
        if (activeDivider != null) {
            activeDivider = null;
            persistOverride();
        }
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void onClose() {
        persistOverride();
        super.onClose();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (layoutEditing) {
            return true;
        }
        if (insideView(mouseX, mouseY)) {
            if (scrollY != 0) {
                zoomAt(mouseX, mouseY, scrollY > 0 ? ZOOM_STEP : 1.0 / ZOOM_STEP);
            }
            return true;
        }
        if (progress != null) {
            int top = progressContentTop();
            int bottom = progressContentBottom();
            if (mouseX >= progress.x() && mouseX < progress.x() + progress.width()
                    && mouseY >= top && mouseY < bottom) {
                int viewH = Math.max(0, bottom - top);
                int maxScroll = Math.max(0, lastPanelContentHeight - viewH);
                panelScroll = (int) Math.max(0, Math.min(maxScroll, panelScroll - scrollY * 16));
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** 以光标为锚点缩放：光标下的内容在缩放前后停在同一点。 */
    private void zoomAt(double mouseX, double mouseY, double factor) {
        double next = Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, zoom * factor));
        if (Math.abs(next - zoom) < 1.0E-6) {
            return;
        }
        double contentX = toContentX(mouseX);
        double contentY = toContentY(mouseY);
        zoom = next;
        panX = mouseX - viewLeft() - contentX * zoom;
        panY = mouseY - viewTop() - contentY * zoom;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ==================== 判定 ====================

    private boolean canUnlock(TechNode node) {
        TechSyncPayload.ProgressState progress = TechClientState.progress(node.id());
        return TechClientState.boundPos() != null
                && TechClientState.isMet(node.id())
                && TechTiers.completed(progress.auto(), progress.manual(), node.researchCost())
                && canAfford(node);
    }

    private boolean canStartResearch() {
        return selected != null
                && TechClientState.boundPos() != null
                && !TechClientState.isUnlocked(selected.id())
                && TechClientState.isMet(selected.id());
    }

    private boolean canSubmit(TechTree.Research entry) {
        TechNode target = tree.node(TechClientState.activeNode());
        if (TechClientState.boundPos() == null || target == null) {
            return false;
        }
        TechSyncPayload.ProgressState targetProgress = TechClientState.progress(target.id());
        if (TechTiers.completed(targetProgress.auto(), targetProgress.manual(),
                target.researchCost())) {
            return false;
        }
        TechSyncPayload.ResearchState state = TechClientState.researchState(entry.id());
        if (state != null && !state.ready()) {
            return false;
        }
        return canAffordInDelivery(entry.costs());
    }

    private boolean canAfford(TechNode node) {
        return canAfford(node.costs());
    }

    private static boolean canAfford(List<TechCost> costs) {
        for (TechCost cost : costs) {
            if (!canPay(cost)) {
                return false;
            }
        }
        return true;
    }

    /** 提交研究只看交付槽：物品按「同物品需求量累加」后与槽内数量比，与服务端 canPayAll 同口径。 */
    private boolean canAffordInDelivery(List<TechCost> costs) {
        Map<Item, Integer> demand = new LinkedHashMap<>();
        for (TechCost cost : costs) {
            if (cost instanceof TechCost.ItemCost itemCost) {
                Item item = TechItems.resolve(itemCost.itemId());
                if (item == null) {
                    return false;
                }
                demand.merge(item, itemCost.amount(), Integer::sum);
            } else if (!canPay(cost)) {
                return false;
            }
        }
        Container container = menu.deliveryContainer();
        for (Map.Entry<Item, Integer> entry : demand.entrySet()) {
            if (TechCost.count(container, entry.getKey()) < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    /** 科技点是同步下来的虚拟余额，不能像物品那样查客户端背包。 */
    private static boolean canPay(TechCost cost) {
        if (cost instanceof TechCost.TechPointCost techPoints) {
            return TechClientState.points() >= techPoints.amount();
        }
        LocalPlayer player = player();
        return player != null && cost.canPay(player, null);
    }

    private boolean canUpgrade() {
        TechTree.TableSpec.Upgrade upgrade = nextUpgrade();
        return upgrade != null
                && TechClientState.boundPos() != null
                && canAfford(upgrade.costs());
    }

    private TechTree.TableSpec.Upgrade nextUpgrade() {
        return tree.table().upgradeFrom(TechClientState.boundTier());
    }

    private static List<String> prereqIds(TechNode node) {
        List<String> out = new ArrayList<>();
        for (TechRequirement requirement : node.requirements()) {
            collectTechIds(requirement, out);
        }
        return out;
    }

    private static void collectTechIds(TechRequirement requirement, List<String> out) {
        if ("tech".equals(requirement.type())) {
            out.addAll(requirement.strings("nodes"));
        } else if ("all".equals(requirement.type()) || "any".equals(requirement.type())) {
            for (TechRequirement child : requirement.children()) {
                collectTechIds(child, out);
            }
        }
    }

    private static String describeCosts(List<TechCost> costs) {
        StringBuilder builder = new StringBuilder();
        for (TechCost cost : costs) {
            if (builder.length() > 0) {
                builder.append(" · ");
            }
            builder.append(cost.describePlain());
        }
        return builder.toString();
    }

    private static String roman(int tier) {
        return switch (tier) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            default -> String.valueOf(tier);
        };
    }

    private static LocalPlayer player() {
        return Minecraft.getInstance().player;
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
