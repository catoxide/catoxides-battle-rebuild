package example.contentpack.tech.client;

import example.contentpack.tech.TechCost;
import example.contentpack.tech.TechItems;
import example.contentpack.tech.TechNode;
import example.contentpack.tech.TechRequirement;
import example.contentpack.tech.TechRequirementEngine;
import example.contentpack.tech.TechTiers;
import example.contentpack.tech.TechTree;
import example.contentpack.tech.TechTreeLoader;
import example.contentpack.tech.TechTreeMenu;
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
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * 科技树界面：任务书式的分页布局。
 *
 * <p>每页是独立的画布：节点位置取示意图坐标 x/z（缺省回落到网格 col/row），
 * 拖动画布平移、滚轮以光标为锚点缩放；页签在顶部，右侧是研究台/节点详情面板
 * （研究目标与研究台升级），底部是该页的可提交研究项。
 * 节点可见性与「条件是否满足」都由服务端快照判定，客户端只负责展示。
 */
public final class TechTreeScreen extends AbstractContainerScreen<TechTreeMenu> {

    private static final int PAD = 12;
    private static final int TAB_Y = 26;
    private static final int TAB_H = 22;
    private static final int CONTENT_TOP = TAB_Y + TAB_H + 6;
    private static final int NODE_W = 84;
    private static final int NODE_H = 40;
    private static final int COL_STRIDE = 128;
    private static final int ROW_STRIDE = 64;
    private static final int PANEL_W = 188;
    private static final int MARGIN = 8;
    private static final int RESEARCH_H = 62;
    private static final int FOOTER = 10;
    private static final int RESEARCH_CARD_W = 156;
    private static final int RESEARCH_CARD_H = 54;
    private static final int RESEARCH_CARD_GAP = 6;

    private static final int BACKGROUND = 0xF0121212;
    private static final int TEXT = 0xFFEDEDED;
    private static final int TEXT_DIM = 0xFFB0B0B0;
    private static final int OK_COLOR = 0xFF8FD07A;
    private static final int BAD_COLOR = 0xFFFF7070;
    private static final int MET_COLOR = 0xFFE0C060;
    private static final int PROGRESS_TRACK = 0xFF3A3A3A;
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
    /** 连线分三遍画：普通 → 蓝 → 黄，后画的不会被先画的细线盖住。 */
    private static final int EDGE_NORMAL = 0;
    private static final int EDGE_REQUIRE = 1;
    private static final int EDGE_UNLOCKS = 2;
    private static final int TARGET_BUTTON_Y = CONTENT_TOP + 22;
    private static final int UPGRADE_BUTTON_Y = CONTENT_TOP + 44;
    private static final int PANEL_INFO_DIVIDER_Y = CONTENT_TOP + 64;

    private static final double ZOOM_MIN = 0.25;
    private static final double ZOOM_MAX = 2.0;
    private static final double ZOOM_STEP = 1.15;
    /** 低于此缩放时卡片文字已不可读，只绘制图标。 */
    private static final double ICON_ONLY_ZOOM = 0.62;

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
    /** 右侧面板滚动偏移（像素）；内容高于可视区时出现滚动条。 */
    private int panelScroll;
    private int lastPanelContentHeight;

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
        resetView();
        selectDefault();
    }

    /** 界面层由 {@link #render} 自绘，容器底不画原版背景。 */
    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
    }

    /** 每秒向服务端要一次快照：背包变化、冷却结束、条件触发都能刷新。 */
    @Override
    protected void containerTick() {
        super.containerTick();
        if (++syncTicks >= 20) {
            syncTicks = 0;
            if (Minecraft.getInstance().getConnection() != null) {
                PacketDistributor.sendToServer(new TechStateRequestPayload());
            }
        }
    }

    // ==================== 布局 ====================

    private int panelX() {
        return width - PANEL_W - MARGIN;
    }

    private int panelInnerX() {
        return panelX() + 8;
    }

    private int panelInnerW() {
        return PANEL_W - 16;
    }

    private int viewLeft() {
        return PAD;
    }

    private int viewTop() {
        return CONTENT_TOP;
    }

    private int viewRight() {
        return panelX() - MARGIN;
    }

    private int researchTop() {
        return height - FOOTER - RESEARCH_H;
    }

    private int viewBottom() {
        return researchTop() - 6;
    }

    private int viewWidth() {
        return viewRight() - viewLeft();
    }

    private int viewHeight() {
        return viewBottom() - viewTop();
    }

    private int panelContentTop() {
        return PANEL_INFO_DIVIDER_Y + 5;
    }

    private int panelContentBottom() {
        return height - FOOTER - 28;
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
        if (TechClientState.synced() && !centeredAfterSync) {
            centeredAfterSync = true;
            resetView();
            selectDefault();
        }
        graphics.fill(0, 0, width, height, BACKGROUND);
        drawHeader(graphics);

        graphics.fill(viewLeft() - 1, viewTop() - 1, viewRight() + 1, viewBottom() + 1, 0xFF000000);
        graphics.enableScissor(viewLeft(), viewTop(), viewRight(), viewBottom());
        graphics.pose().pushPose();
        graphics.pose().translate((float) (viewLeft() + panX), (float) (viewTop() + panY), 0.0F);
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

        drawResearchStrip(graphics);
        drawPanel(graphics);
    }

    private void drawHeader(GuiGraphics graphics) {
        graphics.drawString(font, tree.title(), PAD, 8, TEXT, false);
        String hint = tr("tech_tree_pack.ui.hint");
        graphics.drawString(font, hint, viewRight() - font.width(hint), 8, TEXT_DIM, false);
        drawTabs(graphics);
    }

    private void drawTabs(GuiGraphics graphics) {
        int x = PAD;
        for (TechTree.Page page : tree.pages()) {
            int tabW = tabWidth(page);
            boolean active = page.id().equals(currentPage);
            int fill = active ? 0xFF3A3A3A : 0xFF1E1E1E;
            int border = active ? 0xFFD0D0D0 : 0xFF3F3F3F;
            graphics.fill(x, TAB_Y, x + tabW, TAB_Y + TAB_H, fill);
            graphics.fill(x, TAB_Y, x + tabW, TAB_Y + 1, border);
            graphics.fill(x, TAB_Y + TAB_H - 1, x + tabW, TAB_Y + TAB_H, border);
            graphics.fill(x, TAB_Y, x + 1, TAB_Y + TAB_H, border);
            graphics.fill(x + tabW - 1, TAB_Y, x + tabW, TAB_Y + TAB_H, border);
            Item icon = TechItems.resolve(page.icon());
            if (icon != null) {
                graphics.renderItem(new ItemStack(icon), x + 3, TAB_Y + 3);
            }
            int color = active ? TEXT : TEXT_DIM;
            graphics.drawString(font, font.plainSubstrByWidth(page.title(), tabW - 24),
                    x + 22, TAB_Y + 6, color, false);
            x += tabW + 4;
        }
    }

    private int tabWidth(TechTree.Page page) {
        return Math.max(54, 24 + font.width(page.title()) + 8);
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
        int stateColor = unlocked ? OK_COLOR : met ? MET_COLOR : 0xFF808080;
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
            graphics.drawString(font, font.plainSubstrByWidth(title, maxW), x + 25, y + 7, TEXT, false);
            return;
        }
        int span = textW + 24;
        int phase = (int) ((System.currentTimeMillis() / 30L) % span);
        int offset = phase < 12 ? 0 : phase - 12;
        // 裁剪矩形是屏幕坐标，不随 pose 缩放。
        graphics.enableScissor(screenX(x + 25), screenY(y + 4), screenX(x + NODE_W - 3), screenY(y + 20));
        graphics.drawString(font, title, x + 25 - offset, y + 7, TEXT, false);
        graphics.disableScissor();
    }

    private void drawResearchStrip(GuiGraphics graphics) {
        int y = researchTop();
        graphics.fill(viewLeft(), y, viewRight(), y + RESEARCH_H, 0xFF161616);
        graphics.fill(viewLeft(), y, viewRight(), y + 1, 0xFF3A3A3A);
        graphics.drawString(font, tr("tech_tree_pack.ui.research"), viewLeft() + 4, y + 3, TEXT_DIM, false);

        List<TechTree.Research> entries = visibleResearch();
        if (entries.isEmpty()) {
            graphics.drawString(font, tr("tech_tree_pack.ui.no_research"),
                    viewLeft() + 4, y + 24, TEXT_DIM, false);
            return;
        }
        int x = viewLeft();
        int cardY = y + 14;
        for (TechTree.Research entry : entries) {
            if (x + RESEARCH_CARD_W > viewRight()) {
                break;
            }
            drawResearchCard(graphics, entry, x, cardY);
            x += RESEARCH_CARD_W + RESEARCH_CARD_GAP;
        }
    }

    private void drawResearchCard(GuiGraphics graphics, TechTree.Research entry, int x, int y) {
        TechSyncPayload.ResearchState state = TechClientState.researchState(entry.id());
        boolean ready = state == null || state.ready();
        long remaining = state == null || state.readyAtMillis() <= 0
                ? 0L : state.readyAtMillis() - System.currentTimeMillis();
        boolean affordable = canAfford(entry.costs());
        TechNode target = tree.node(TechClientState.activeNode());
        boolean hasTarget = target != null;
        boolean bonus = hasTarget && TechTiers.autoComplete(
                TechClientState.progress(target.id()).auto(), target.researchCost());
        boolean targetComplete = hasTarget
                && TechClientState.progress(target.id()).total() >= target.researchCost();
        boolean enabled = ready && affordable && hasTarget && !targetComplete
                && TechClientState.boundPos() != null;

        graphics.fill(x, y, x + RESEARCH_CARD_W, y + RESEARCH_CARD_H, 0xFF1E1E1E);
        graphics.fill(x, y, x + RESEARCH_CARD_W, y + 1, 0xFF3F3F3F);
        graphics.fill(x, y + RESEARCH_CARD_H - 1, x + RESEARCH_CARD_W, y + RESEARCH_CARD_H, 0xFF3F3F3F);

        Item icon = TechItems.resolve(entry.icon());
        if (icon != null) {
            graphics.renderItem(new ItemStack(icon), x + 4, y + 5);
        }
        graphics.drawString(font, font.plainSubstrByWidth(entry.title(), RESEARCH_CARD_W - 26),
                x + 23, y + 6, TEXT, false);
        graphics.drawString(font, font.plainSubstrByWidth(describeCosts(entry.costs()), RESEARCH_CARD_W - 10),
                x + 5, y + 20, affordable ? OK_COLOR : BAD_COLOR, false);
        graphics.drawString(font, tr(bonus
                        ? "tech_tree_pack.ui.points_reward_bonus" : "tech_tree_pack.ui.points_reward",
                        entry.points()),
                x + 5, y + 30, MET_COLOR, false);

        int bx = x + 4;
        int by = y + RESEARCH_CARD_H - 20;
        int bw = RESEARCH_CARD_W - 8;
        String label;
        int color;
        if (!ready) {
            label = tr("tech_tree_pack.ui.cooldown", (remaining + 999) / 1000);
            color = 0xFF3A3220;
        } else if (!affordable) {
            label = tr("tech_tree_pack.ui.insufficient");
            color = 0xFF402222;
        } else if (!hasTarget) {
            label = tr("tech_tree_pack.ui.select_research_first");
            color = 0xFF2A2A2A;
        } else if (targetComplete) {
            label = tr("tech_tree_pack.ui.research_done");
            color = 0xFF2C3F26;
        } else {
            label = tr("tech_tree_pack.ui.submit");
            color = enabled ? 0xFF365322 : 0xFF2A2A2A;
        }
        graphics.fill(bx, by, bx + bw, by + 16, color);
        graphics.fill(bx, by, bx + bw, by + 1, 0xFF777777);
        drawButtonLabel(graphics, label, bx + 2, by + 4, bw - 4, 0xFFFFFFFF);
    }

    private void drawPanel(GuiGraphics graphics) {
        int px = panelX();
        int py = CONTENT_TOP;
        int ph = height - FOOTER - CONTENT_TOP;
        graphics.fill(px, py, px + PANEL_W, py + ph, 0xFF161616);
        graphics.fill(px, py, px, py + ph, 0xFF3A3A3A);

        int ix = panelInnerX();
        int innerW = panelInnerW();
        TechNode activeNode = tree.node(TechClientState.activeNode());
        String targetTitle = activeNode == null
                ? tr("tech_tree_pack.ui.no_research_target") : activeNode.title();
        String pointsLabel = tr("tech_tree_pack.ui.tech_points", TechClientState.points());
        int pointsW = font.width(pointsLabel);
        graphics.drawString(font, font.plainSubstrByWidth(
                        tr("tech_tree_pack.ui.research_target", targetTitle),
                        Math.max(40, innerW - pointsW - 6)),
                ix, CONTENT_TOP + 5, activeNode == null ? TEXT_DIM : MET_COLOR, false);
        graphics.drawString(font, pointsLabel, ix + innerW - pointsW, CONTENT_TOP + 5, TEXT_DIM, false);

        drawTargetButton(graphics, ix, TARGET_BUTTON_Y, innerW);
        drawUpgradeButton(graphics, ix, UPGRADE_BUTTON_Y, innerW);
        graphics.fill(ix, PANEL_INFO_DIVIDER_Y, ix + innerW, PANEL_INFO_DIVIDER_Y + 1, 0xFF3A3A3A);

        int contentTop = panelContentTop();
        int contentBottom = panelContentBottom();
        int viewH = contentBottom - contentTop;
        int y = contentTop - panelScroll;
        int contentStart = y;

        graphics.enableScissor(px + 1, contentTop, px + PANEL_W - 1, contentBottom);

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
        drawUnlockButton(graphics);
    }

    /** 研究目标按钮：无目标时用当前选中节点开始，有目标时停止（同一时间只研究一个节点）。 */
    private void drawTargetButton(GuiGraphics graphics, int x, int y, int w) {
        int bh = 18;
        String active = TechClientState.activeNode();
        String label;
        int color;
        boolean enabled = false;
        if (!active.isEmpty()) {
            label = tr("tech_tree_pack.ui.stop_research");
            color = 0xFF402222;
            enabled = TechClientState.boundPos() != null;
        } else if (selected == null || TechClientState.isUnlocked(selected.id())) {
            label = tr("tech_tree_pack.ui.start_research");
            color = 0xFF2A2A2A;
        } else if (!TechClientState.isMet(selected.id())) {
            label = tr("tech_tree_pack.ui.research_unmet");
            color = 0xFF2A2A2A;
        } else {
            label = tr("tech_tree_pack.ui.start_research");
            color = 0xFF365322;
            enabled = TechClientState.boundPos() != null;
        }
        graphics.fill(x, y, x + w, y + bh, color);
        graphics.fill(x, y, x + w, y + 1, 0xFF777777);
        graphics.fill(x, y + bh - 1, x + w, y + bh, 0xFF000000);
        drawButtonLabel(graphics, label, x + 2, y + 5, w - 4, enabled ? 0xFFFFFFFF : 0xFFB0B0B0);
    }

    /** 研究台升级按钮：按 table.upgrades 逐级升级，满级后置灰。 */
    private void drawUpgradeButton(GuiGraphics graphics, int x, int y, int w) {
        int bh = 16;
        TechTree.TableSpec.Upgrade upgrade = nextUpgrade();
        String label;
        int color;
        boolean enabled = false;
        if (upgrade == null) {
            label = tr("tech_tree_pack.ui.upgrade_max");
            color = 0xFF2A2A2A;
        } else {
            boolean ok = canAfford(upgrade.costs());
            label = tr("tech_tree_pack.ui.upgrade_table", roman(upgrade.to()));
            color = ok ? 0xFF365322 : 0xFF402222;
            enabled = ok && TechClientState.boundPos() != null;
        }
        graphics.fill(x, y, x + w, y + bh, color);
        graphics.fill(x, y, x + w, y + 1, 0xFF777777);
        graphics.fill(x, y + bh - 1, x + w, y + bh, 0xFF000000);
        drawButtonLabel(graphics, label, x + 2, y + 4, w - 4, enabled ? 0xFFFFFFFF : 0xFFB0B0B0);
    }

    /** 两段式进度条：蓝色 = 自动研究（转换机），金色 = 手动（提交物品 / 任务）；已解锁整条变绿。 */
    private void drawProgressBar(GuiGraphics graphics, int x, int y, int w, int h,
                                 TechNode node, TechSyncPayload.ProgressState state, boolean unlocked) {
        graphics.fill(x, y, x + w, y + h, PROGRESS_TRACK);
        int cost = node.researchCost();
        if (unlocked) {
            graphics.fill(x, y, x + w, y + h, OK_COLOR);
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
        int cost = node.researchCost();
        TechSyncPayload.ProgressState state = TechClientState.progress(node.id());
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
        if (!unlocked && TechTiers.autoComplete(state.auto(), cost)) {
            graphics.drawString(font, font.plainSubstrByWidth(
                            tr("tech_tree_pack.ui.manual_bonus"), w),
                    x, y, MET_COLOR, false);
            y += 11;
        }
        return y;
    }

    /** 按钮文字：放得下就居中，放不下就自动横向滚动（marquee）。 */
    private void drawButtonLabel(GuiGraphics graphics, String label, int x, int y, int w, int color) {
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
                + TechRequirementEngine.describe(requirement).getString();
        graphics.drawString(font, font.plainSubstrByWidth(line, w), x, y + 3, color, false);
        return y + 12;
    }

    private void drawScrollbar(GuiGraphics graphics, int top, int bottom, int viewH) {
        if (lastPanelContentHeight <= viewH) {
            return;
        }
        int x = panelX() + PANEL_W - 4;
        graphics.fill(x, top, x + 2, bottom, 0xFF2A2A2A);
        int thumbH = Math.max(16, viewH * viewH / lastPanelContentHeight);
        int maxScroll = lastPanelContentHeight - viewH;
        int thumbY = top + (int) ((long) (viewH - thumbH) * panelScroll / maxScroll);
        graphics.fill(x, thumbY, x + 2, thumbY + thumbH, 0xFF8A8A8A);
    }

    private void drawUnlockButton(GuiGraphics graphics) {
        if (selected == null) {
            return;
        }
        int bx = panelInnerX();
        int by = height - FOOTER - 24;
        int bw = panelInnerW();
        boolean unlocked = TechClientState.isUnlocked(selected.id());
        boolean met = TechClientState.isMet(selected.id());
        boolean researched = TechClientState.progress(selected.id()).total() >= selected.researchCost();
        boolean affordable = canAfford(selected);

        String label;
        int color;
        if (unlocked) {
            label = tr("tech_tree_pack.ui.unlocked");
            color = 0xFF2C3F26;
        } else if (!met) {
            label = tr("tech_tree_pack.ui.locked");
            color = 0xFF2A2A2A;
        } else if (!researched) {
            label = tr("tech_tree_pack.ui.research_incomplete");
            color = 0xFF402222;
        } else if (!affordable) {
            label = tr("tech_tree_pack.ui.insufficient");
            color = 0xFF402222;
        } else {
            label = tr("tech_tree_pack.ui.unlock");
            color = 0xFF365322;
        }
        graphics.fill(bx, by, bx + bw, by + 20, color);
        graphics.fill(bx, by, bx + bw, by + 1, 0xFF777777);
        graphics.fill(bx, by + 19, bx + bw, by + 20, 0xFF000000);
        drawButtonLabel(graphics, label, bx + 2, by + 6, bw - 4, 0xFFFFFFFF);
    }

    // ==================== 交互 ====================

    private boolean insideView(double mouseX, double mouseY) {
        return mouseX >= viewLeft() && mouseX < viewRight()
                && mouseY >= viewTop() && mouseY < viewBottom();
    }

    private TechTree.Page tabAt(double mouseX, double mouseY) {
        if (mouseY < TAB_Y || mouseY >= TAB_Y + TAB_H) {
            return null;
        }
        int x = PAD;
        for (TechTree.Page page : tree.pages()) {
            int tabW = tabWidth(page);
            if (mouseX >= x && mouseX < x + tabW) {
                return page;
            }
            x += tabW + 4;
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

    private TechTree.Research researchButtonAt(double mouseX, double mouseY) {
        int y = researchTop() + 14;
        int x = viewLeft();
        for (TechTree.Research entry : visibleResearch()) {
            if (x + RESEARCH_CARD_W > viewRight()) {
                break;
            }
            int by = y + RESEARCH_CARD_H - 20;
            if (mouseX >= x + 4 && mouseX < x + RESEARCH_CARD_W - 4
                    && mouseY >= by && mouseY < by + 16) {
                return entry;
            }
            x += RESEARCH_CARD_W + RESEARCH_CARD_GAP;
        }
        return null;
    }

    private boolean insideTargetButton(double mouseX, double mouseY) {
        return mouseX >= panelInnerX() && mouseX < panelInnerX() + panelInnerW()
                && mouseY >= TARGET_BUTTON_Y && mouseY < TARGET_BUTTON_Y + 18;
    }

    private boolean insideUpgradeButton(double mouseX, double mouseY) {
        return mouseX >= panelInnerX() && mouseX < panelInnerX() + panelInnerW()
                && mouseY >= UPGRADE_BUTTON_Y && mouseY < UPGRADE_BUTTON_Y + 16;
    }

    private boolean insideUnlockButton(double mouseX, double mouseY) {
        return mouseX >= panelInnerX() && mouseX < panelInnerX() + panelInnerW()
                && mouseY >= height - FOOTER - 24 && mouseY < height - FOOTER - 4;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        TechTree.Page tab = tabAt(mouseX, mouseY);
        if (tab != null) {
            setPage(tab.id());
            return true;
        }
        if (insideTargetButton(mouseX, mouseY)) {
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
        if (insideUpgradeButton(mouseX, mouseY)) {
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
        if (selected != null && insideUnlockButton(mouseX, mouseY)) {
            if (canUnlock(selected)) {
                PacketDistributor.sendToServer(new TechUnlockPayload(
                        selected.id(), TechClientState.boundPos()));
            }
            return true;
        }
        TechNode hit = nodeAt(mouseX, mouseY);
        if (hit != null) {
            select(hit);
            return true;
        }
        if (insideView(mouseX, mouseY)) {
            dragging = true;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button,
                                double dragX, double dragY) {
        if (dragging) {
            panX += dragX;
            panY += dragY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (insideView(mouseX, mouseY)) {
            if (scrollY != 0) {
                zoomAt(mouseX, mouseY, scrollY > 0 ? ZOOM_STEP : 1.0 / ZOOM_STEP);
            }
            return true;
        }
        if (mouseX >= panelX() && mouseX < panelX() + PANEL_W
                && mouseY >= panelContentTop() && mouseY < panelContentBottom()) {
            int viewH = panelContentBottom() - panelContentTop();
            int maxScroll = Math.max(0, lastPanelContentHeight - viewH);
            panelScroll = (int) Math.max(0, Math.min(maxScroll, panelScroll - scrollY * 16));
            return true;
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
        return TechClientState.boundPos() != null
                && TechClientState.isMet(node.id())
                && TechClientState.progress(node.id()).total() >= node.researchCost()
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
        if (TechClientState.boundPos() == null || target == null
                || TechClientState.progress(target.id()).total() >= target.researchCost()) {
            return false;
        }
        TechSyncPayload.ResearchState state = TechClientState.researchState(entry.id());
        if (state != null && !state.ready()) {
            return false;
        }
        return canAfford(entry.costs());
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
