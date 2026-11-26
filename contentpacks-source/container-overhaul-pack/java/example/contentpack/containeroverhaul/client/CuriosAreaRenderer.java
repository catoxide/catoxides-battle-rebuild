package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.curios.CuriosAccess;
import example.contentpack.containeroverhaul.curios.CuriosCell;
import example.contentpack.containeroverhaul.curios.CuriosCompat;
import example.contentpack.containeroverhaul.curios.CuriosNetwork;
import example.contentpack.containeroverhaul.ui.CuriosAreaLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.List;

/**
 * Curios 功能区的前景与点击。
 *
 * <p>面板与格底已经交给面板管线（{@link CuriosAreaComponent}）：功能区与主外框并成同一块板，
 * 主框跟着它的尺寸走。这里只剩三件事：
 * <ul>
 *   <li>{@code ContainerScreenEvent.Render.Foreground} —— 物品 / 空槽图标 / 悬停高亮 / tooltip，
 *       在原版槽位之后。这个事件发在 Pose 已经平移到面板原点之后，画之前要先反向平移回绝对坐标；</li>
 *   <li>{@code ScreenEvent.MouseButtonPressed.Pre} —— 命中格底就发点击意图并吞掉事件。
 *       光标下有原版控件（配方书 / 3×3 按钮）时不动，控件优先；</li>
 *   <li>{@code ScreenEvent.MouseButtonReleased.Pre} —— 发出过点击意图的那次松手也要吞。</li>
 * </ul>
 *
 * <p>槽的值读的是客户端同步下来的 Curios 数据（登录后才到），所以屏打开时已经可用；
 * 点击只发意图，装备 / 卸下语义全在服务端（Q11）。
 */
public final class CuriosAreaRenderer {

    /** 这次按下是否落在某个格底上：只有它对应的那次松手要吞，别的拖拽照旧给原版。 */
    private static boolean pressedOnCell;

    /**
     * 悬停格的 tooltip。Foreground 的 Pose 已经平移到面板原点，在那里直接画会整块偏到
     * 面板右下；而反向平移又会画在手提物品之下。所以这里只记下悬停对象，
     * 等 {@link ScreenEvent.Render.Post}（绝对坐标、原版内容与手提物品之后）再画。
     */
    private static ItemStack hoverStack = ItemStack.EMPTY;
    private static Component hoverName;

    private CuriosAreaRenderer() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(CuriosAreaRenderer::onForeground);
        NeoForge.EVENT_BUS.addListener(CuriosAreaRenderer::onPostRender);
        NeoForge.EVENT_BUS.addListener(CuriosAreaRenderer::onMousePressed);
        NeoForge.EVENT_BUS.addListener(CuriosAreaRenderer::onMouseReleased);
    }

    private static void onForeground(ContainerScreenEvent.Render.Foreground event) {
        AbstractContainerScreen<?> screen = event.getContainerScreen();
        hoverStack = ItemStack.EMPTY;
        hoverName = null;
        List<CuriosCell> cells = snapshot(screen);
        if (cells.isEmpty()) {
            return;
        }
        GuiGraphics graphics = event.getGuiGraphics();
        UiRect rect = CuriosAreaPanel.INSTANCE.currentBounds(screen, cells.size());
        int mouseX = event.getMouseX();
        int mouseY = event.getMouseY();
        Minecraft minecraft = Minecraft.getInstance();

        // Foreground 是在 Pose 已经平移到面板原点之后发的：不归零就会把每格再平移一次
        // （图标飘到面板右下方一大截）。推一个反向平移，后面照旧用绝对坐标。
        CuriosCell hovered = null;
        graphics.pose().pushPose();
        graphics.pose().translate(-screen.getGuiLeft(), -screen.getGuiTop(), 0.0F);
        try {
            for (int i = 0; i < cells.size(); i++) {
                UiRect cell = CuriosAreaLayout.cellRect(rect, i);
                if (cell.contains(mouseX, mouseY)) {
                    graphics.fill(cell.x(), cell.y(), cell.x() + CuriosAreaLayout.SLOT,
                            cell.y() + CuriosAreaLayout.SLOT, 0x80FFFFFF);
                    hovered = cells.get(i);
                }
                ItemStack stack = cells.get(i).stack();
                if (stack.isEmpty()) {
                    graphics.blit(cell.x() + 1, cell.y() + 1, 0, 16, 16,
                            iconSprite(cells.get(i).identifier()));
                } else {
                    graphics.renderItem(stack, cell.x() + 1, cell.y() + 1);
                    graphics.renderItemDecorations(minecraft.font, stack, cell.x() + 1, cell.y() + 1);
                }
            }
        } finally {
            graphics.pose().popPose();
        }

        if (hovered == null) {
            return;
        }
        if (hovered.stack().isEmpty()) {
            hoverName = Component.translatable(CuriosAccess.nameKey(hovered.identifier()));
        } else {
            hoverStack = hovered.stack();
        }
    }

    private static void onPostRender(ScreenEvent.Render.Post event) {
        ItemStack stack = hoverStack;
        Component name = hoverName;
        hoverStack = ItemStack.EMPTY;
        hoverName = null;
        if (name == null && stack.isEmpty()) {
            return;
        }
        if (!(event.getScreen() instanceof AbstractSurvivalScreen<?>)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (name != null) {
            event.getGuiGraphics().renderTooltip(minecraft.font, name, event.getMouseX(), event.getMouseY());
        } else {
            event.getGuiGraphics().renderTooltip(minecraft.font, stack, event.getMouseX(), event.getMouseY());
        }
    }

    /**
     * 槽底图标。Curios 的槽图标不是独立贴图，而是方块图集里的精灵
     * （{@code curios:slot/empty_*_slot}，见它自己的 {@code CurioSlot#getNoItemIcon}）；
     * 当普通贴图 blit 会变成紫黑缺图块。
     */
    private static TextureAtlasSprite iconSprite(String identifier) {
        return Minecraft.getInstance()
                .getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(CuriosAccess.icon(identifier));
    }

    private static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        pressedOnCell = false;
        if (!(event.getScreen() instanceof AbstractSurvivalScreen<?> screen)) {
            return;
        }
        List<CuriosCell> cells = snapshot(screen);
        if (cells.isEmpty()) {
            return;
        }
        // 面板背景里的原版控件（配方书开关、3×3 入口）优先：面板并进主框后它们可能落在功能区上，
        // 先吞掉按下就等于把按钮废掉。
        if (screen.getChildAt(event.getMouseX(), event.getMouseY()).isPresent()) {
            return;
        }
        // 打开的小绿书同理：它是屏的子组件，但 isMouseOver 恒为 false，getChildAt 看不见它。
        if (screen.getRecipeBookComponent().isVisible()
                && RecipeBookPanel.INSTANCE.currentBounds(screen)
                        .contains(event.getMouseX(), event.getMouseY())) {
            return;
        }
        UiRect rect = CuriosAreaPanel.INSTANCE.currentBounds(screen, cells.size());
        for (int i = 0; i < cells.size(); i++) {
            if (CuriosAreaLayout.cellRect(rect, i).contains(event.getMouseX(), event.getMouseY())) {
                pressedOnCell = true;
                event.setCanceled(true);
                CuriosCell cell = cells.get(i);
                CuriosNetwork.sendClick(cell.identifier(), cell.index(), event.getButton());
                return;
            }
        }
    }

    private static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        boolean ours = pressedOnCell;
        pressedOnCell = false;
        if (ours && event.getScreen() instanceof AbstractSurvivalScreen<?>) {
            event.setCanceled(true);
        }
    }

    private static List<CuriosCell> snapshot(AbstractContainerScreen<?> screen) {
        if (!(screen instanceof AbstractSurvivalScreen<?>) || !CuriosCompat.available()) {
            return List.of();
        }
        return CuriosAccess.cells(Minecraft.getInstance().player);
    }
}

