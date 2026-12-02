package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.IRecipeBookGeometry;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.integration.InventoryProfilesNextCompat;
import example.contentpack.containeroverhaul.ui.CraftingBlockLayout;
import example.contentpack.containeroverhaul.ui.RecipeBookLayout;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.inventory.Slot;

/**
 * 生存玩家菜单屏的共用骨架：原版物品栏屏的整段行为（背景、玩家模型、效果列、配方书、
 * 点屏外判定）都在这里，具体菜单由子类给。
 *
 * <p>两个子类：
 * <ul>
 *   <li>{@link SurvivalMenuScreen} —— 服务端开的 {@code SurvivalMenu}，合成区按解锁状态
 *       原位显示 2×2 / 3×3；</li>
 *   <li>{@link SurvivalInventoryScreen} —— 服务端没装本包时的本地回退屏（仍是
 *       {@code player.inventoryMenu}，2×2）。</li>
 * </ul>
 * 与 {@code InventoryScreen} 的关键差别：面板位置不再随配方书平移（书由
 * {@link RecipeBookPanel} 的 F8 偏移决定，经 core 的几何注入塞回原版组件），
 * 配方书开关按钮挂到合成块右缘，跟着块走。
 */
public abstract class AbstractSurvivalScreen<T extends RecipeBookMenu<?, ?>>
        extends EffectRenderingInventoryScreen<T> implements RecipeUpdateListener {

    /** 整理按钮宽度（比配方书按钮宽一点，放得下「整理 / Sort」）。 */
    private static final int SORT_BUTTON_WIDTH = 30;

    private final RecipeBookComponent recipeBookComponent = new RecipeBookComponent();
    private float xMouse;
    private float yMouse;
    private boolean widthTooNarrow;
    private ImageButton bookButton;
    /** IPN 在场时的「整理」按钮；缺席为 null（R3：不装 = 无副作用）。 */
    private Button sortButton;
    /** 上一 tick 的版式：解锁状态可动态切换，变了要重筛配方书（配方按网格尺寸判可合成）。 */
    private boolean lastCrafting3x3;
    /** 上一次下发的配方书组件几何：变了要重排书内控件（原版只在 initVisuals 摆一次）。 */
    private int appliedBookWidth = Integer.MIN_VALUE;
    private int appliedBookHeight = Integer.MIN_VALUE;

    protected AbstractSurvivalScreen(T menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.titleLabelX = 97;
    }

    /** 合成区是不是 3×3（否则 2×2）。 */
    public abstract boolean crafting3x3();

    /** 合成块负责的菜单槽数：本地回退屏 5（结果 + 2×2），{@code SurvivalMenu} 恒为 10。 */
    public int craftingSlots() {
        return crafting3x3() ? CraftingBlockLayout.GRID_FIRST_SLOT + CraftingBlockLayout.GRID_SLOTS
                : CraftingBlockLayout.GRID_FIRST_SLOT + CraftingBlockLayout.LOCKED_GRID_SLOTS;
    }

    @Override
    public void containerTick() {
        boolean wide = crafting3x3();
        if (wide != this.lastCrafting3x3) {
            this.lastCrafting3x3 = wide;
            // updateCollections 每次都按当前 getGridWidth/Height 重筛，版式一变整套书都要重算。
            this.recipeBookComponent.recipesUpdated();
        }
        this.recipeBookComponent.tick();
    }

    @Override
    protected void init() {
        super.init();
        // 原版 InventoryScreen.init 会按配方书是否可见把 leftPos 右移 77px；本屏不让书推着面板走。
        this.leftPos = (this.width - this.imageWidth) / 2;
        this.widthTooNarrow = this.width < 379;
        this.recipeBookComponent.init(this.width, this.height, this.minecraft, this.widthTooNarrow, this.menu);
        this.lastCrafting3x3 = crafting3x3();
        applyRecipeBookGeometry();
        this.bookButton = addBookButton();
        this.sortButton = addSortButton();
        this.addWidget(this.recipeBookComponent);
    }

    /**
     * 配方书开关由本屏自己加：原版把它钉在 {@code leftPos + 104, height/2 - 22}，与物品栏浮板叠在
     * 一起，点击会被浮板吃掉。这里挂在合成块右缘、跟着块走；匿名子类不是精确 {@code ImageButton}，
     * hud-layout 的按钮锚定不会去挪它。
     */
    private ImageButton addBookButton() {
        UiRect block = CraftingBlockPanel.INSTANCE.currentBounds(this);
        UiRect bounds = CraftingBlockLayout.bookButtonBounds(block.x(), block.y(), crafting3x3());
        return this.addRenderableWidget(new ImageButton(
                bounds.x(), bounds.y(),
                CraftingBlockLayout.BOOK_BUTTON_WIDTH, CraftingBlockLayout.BOOK_BUTTON_HEIGHT,
                RecipeBookComponent.RECIPE_BUTTON_SPRITES, button -> toggleRecipeBook()) { });
    }

    /** 开合只切换可见性：面板位置由布局偏移决定，不再跟着书移位（原版会右移 77px）。 */
    private void toggleRecipeBook() {
        this.recipeBookComponent.toggleVisibility();
    }

    private void positionBookButton() {
        if (this.bookButton == null) {
            return;
        }
        UiRect block = CraftingBlockPanel.INSTANCE.currentBounds(this);
        UiRect bounds = CraftingBlockLayout.bookButtonBounds(block.x(), block.y(), crafting3x3());
        this.bookButton.setPosition(bounds.x(), bounds.y());
    }

    /**
     * 「整理」回退按钮：只有 IPN 没给这个屏建它自己的按钮时才加（IPN 在场时优先用它的
     * 整理 / 一键导入两个原生按钮）。
     *
     * <p>IPN 的按钮建在它自己的渲染管线上、由它自己摆在屏里；我们只负责别把它的绘制盖掉
     * （{@code ContainerUiRenderer} 在 Background 事件里用 HIGHEST 先画）。
     */
    private Button addSortButton() {
        if (!InventoryProfilesNextCompat.available() || InventoryProfilesNextCompat.hasNativeButtons()) {
            return null;
        }
        UiRect bounds = sortButtonBounds();
        return this.addRenderableWidget(Button.builder(
                        Component.translatable("container_overhaul.button.sort"),
                        button -> InventoryProfilesNextCompat.sort(this.menu))
                .bounds(bounds.x(), bounds.y(), bounds.width(), bounds.height())
                .tooltip(Tooltip.create(Component.translatable("container_overhaul.button.sort.tip")))
                .build());
    }

    private UiRect sortButtonBounds() {
        UiRect block = CraftingBlockPanel.INSTANCE.currentBounds(this);
        UiRect book = CraftingBlockLayout.bookButtonBounds(block.x(), block.y(), crafting3x3());
        return new UiRect(book.x() + CraftingBlockLayout.BOOK_BUTTON_WIDTH + 2, book.y(),
                SORT_BUTTON_WIDTH, CraftingBlockLayout.BOOK_BUTTON_HEIGHT);
    }

    private void positionSortButton() {
        if (this.sortButton == null) {
            return;
        }
        UiRect bounds = sortButtonBounds();
        this.sortButton.setPosition(bounds.x(), bounds.y());
    }

    /**
     * 把 {@link RecipeBookPanel} 的当前矩形反解成原版组件认的「屏幕尺寸」。
     *
     * <p>组件内部把位置写死成 {@code (width - 147) / 2 - xOffset}、{@code (height - 166) / 2}，
     * 所以设这两个字段等于把书的背景、命中区挪到目标左上角。
     * 但书内的搜索框 / 分页箭头 / 页按钮 / 标签只在 {@code initVisuals()} 里摆一次 ——
     * 背景每帧按新几何画、控件却留在旧位置，F8 一拖就成了「框在走、内容不动」。
     * 所以几何一变就重排一次（书关着不用，等原版 {@code setVisible(true)} 自己调）。
     */
    private void applyRecipeBookGeometry() {
        UiRect rect = RecipeBookPanel.INSTANCE.currentBounds(this);
        int componentWidth = RecipeBookLayout.componentWidth(rect.x(), this.width);
        int componentHeight = RecipeBookLayout.componentHeight(rect.y());
        ((IRecipeBookGeometry) this.recipeBookComponent).catoxides$setGeometry(componentWidth, componentHeight);
        if (componentWidth == this.appliedBookWidth && componentHeight == this.appliedBookHeight) {
            return;
        }
        this.appliedBookWidth = componentWidth;
        this.appliedBookHeight = componentHeight;
        if (this.recipeBookComponent.isVisible()) {
            this.recipeBookComponent.initVisuals();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        applyRecipeBookGeometry();
        positionBookButton();
        positionSortButton();
        if (this.recipeBookComponent.isVisible() && this.widthTooNarrow) {
            this.renderBackground(graphics, mouseX, mouseY, partialTick);
            this.recipeBookComponent.render(graphics, mouseX, mouseY, partialTick);
        } else {
            super.render(graphics, mouseX, mouseY, partialTick);
            this.recipeBookComponent.render(graphics, mouseX, mouseY, partialTick);
            this.recipeBookComponent.renderGhostRecipe(graphics, this.leftPos, this.topPos, false, partialTick);
        }
        this.renderTooltip(graphics, mouseX, mouseY);
        this.recipeBookComponent.renderTooltip(graphics, this.leftPos, this.topPos, mouseX, mouseY);
        this.xMouse = mouseX;
        this.yMouse = mouseY;
    }

    /** 原版物品栏底图 + 玩家模型。面板、外框、格底由 {@link ContainerUiRenderer} 画在上面。 */
    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;
        graphics.blit(INVENTORY_LOCATION, left, top, 0, 0, this.imageWidth, this.imageHeight);
        InventoryScreen.renderEntityInInventoryFollowsMouse(graphics,
                left + 26, top + 8, left + 75, top + 78,
                30, 0.0625F, this.xMouse, this.yMouse, this.minecraft.player);
    }

    /** 原版「Crafting」标题原来指着合成区，合成区是独立浮块，原位不再留字。 */
    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return this.recipeBookComponent.keyPressed(keyCode, scanCode, modifiers)
                || super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        return this.recipeBookComponent.charTyped(codePoint, modifiers)
                || super.charTyped(codePoint, modifiers);
    }

    @Override
    protected boolean isHovering(int x, int y, int width, int height, double mouseX, double mouseY) {
        return (!this.widthTooNarrow || !this.recipeBookComponent.isVisible())
                && super.isHovering(x, y, width, height, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.recipeBookComponent.mouseClicked(mouseX, mouseY, button)) {
            this.setFocused(this.recipeBookComponent);
            return true;
        }
        return this.widthTooNarrow && this.recipeBookComponent.isVisible()
                ? false
                : super.mouseClicked(mouseX, mouseY, button);
    }

    /** 合成块与它的按钮、Curios 功能区、配方书都算屏内：拿在手上的物品不该被丢出去。 */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop, int button) {
        UiRect block = CraftingBlockPanel.INSTANCE.currentBounds(this);
        if (CraftingBlockLayout.hitArea(block.x(), block.y(), crafting3x3()).contains(mouseX, mouseY)) {
            return false;
        }
        if (CuriosAreaPanel.INSTANCE.present(this)
                && CuriosAreaPanel.INSTANCE.currentBounds(this, CuriosAreaPanel.INSTANCE.count())
                        .contains(mouseX, mouseY)) {
            return false;
        }
        // 原版只认「书贴在面板左边」这一种位置；书被挪走后按它自己的矩形判。
        if (this.recipeBookComponent.isVisible()
                && RecipeBookPanel.INSTANCE.currentBounds(this).contains(mouseX, mouseY)) {
            return false;
        }
        // 整理按钮挂在配方书按钮右边、在合成块命中区之外：不排除的话点它会把手上的物品丢出去。
        if (this.sortButton != null && this.sortButton.isMouseOver(mouseX, mouseY)) {
            return false;
        }
        return super.hasClickedOutside(mouseX, mouseY, guiLeft, guiTop, button);
    }

    @Override
    protected void slotClicked(Slot slot, int slotId, int mouseButton, ClickType type) {
        super.slotClicked(slot, slotId, mouseButton, type);
        this.recipeBookComponent.slotClicked(slot);
    }

    @Override
    public void recipesUpdated() {
        this.recipeBookComponent.recipesUpdated();
    }

    @Override
    public RecipeBookComponent getRecipeBookComponent() {
        return this.recipeBookComponent;
    }
}