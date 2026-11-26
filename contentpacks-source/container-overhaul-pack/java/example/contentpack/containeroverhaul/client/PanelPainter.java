package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.ui.PanelCover;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * 运行时面板：{@code panel_skin.png} 是一张 16×16 的九宫格原面板（角 4px、边 1px、心 1px），
 * 按目标尺寸现切现拉，板子多大就画多大，不再为每种规格烘一张整板贴图。
 *
 * <p>每块面板按 {@link PanelCover} 给的覆盖矩形画一圈九宫格：先板身（内缩一个角宽、挖掉
 * 留白洞），再四条边的拉伸条，最后四角 1:1。角块画在板身之上，所以角上的透明倒角就是
 * 最终效果；合并组里被盖掉的旧边框落在板身区，先填板身后画框，顺序天然正确。
 *
 * <p>色板全部取原版：边框 {@code #000000}、亮棱 {@code #FFFFFF}、暗棱 {@code #555555}、
 * 板身 {@code #C6C6C6}。悬浮板和外框共用同一张 skin。
 *
 * <p>格底另画：原版 {@code renderSlot} 在 1.21 只画物品和悬停高亮，格底是容器贴图的一部分，
 * 面板现画之后要由 {@link #paintSlot} 补。物品叠在格底上。
 */
final class PanelPainter {

    private static final ResourceLocation SKIN = ResourceLocation.fromNamespaceAndPath(
            ContainerOverhaulPack.ID, "textures/gui/panel_skin.png");
    private static final ResourceLocation SLOT = ResourceLocation.fromNamespaceAndPath(
            ContainerOverhaulPack.ID, "textures/gui/slot.png");
    /** 九宫格角边长（也是外框厚度），与元素库 {@code panel.cornerSize} 一致。 */
    static final int CORNER = 4;
    private static final int TEXTURE = 16;
    /** 格子贴图边长，与元素库 {@code slot.size} 一致。 */
    static final int SLOT_SIZE = 18;

    private PanelPainter() {}

    static void paint(GuiGraphics graphics, PanelCover.Cover cover) {
        UiRect rect = cover.rect();
        int x = rect.x();
        int y = rect.y();
        int width = rect.width();
        int height = rect.height();
        int right = x + width - CORNER;
        int bottom = y + height - CORNER;

        for (UiRect fill : PanelCover.filled(rect, CORNER, cover.holes())) {
            blit(graphics, fill.x(), fill.y(), fill.width(), fill.height(),
                    CORNER, CORNER, 1, 1);
        }

        if (height > CORNER * 2) {
            blit(graphics, x, y + CORNER, CORNER, height - CORNER * 2, 0, CORNER, CORNER, 1);
            blit(graphics, right, y + CORNER, CORNER, height - CORNER * 2,
                    TEXTURE - CORNER, CORNER, CORNER, 1);
        }
        if (width > CORNER * 2) {
            blit(graphics, x + CORNER, y, width - CORNER * 2, CORNER, CORNER, 0, 1, CORNER);
            blit(graphics, x + CORNER, bottom, width - CORNER * 2, CORNER,
                    CORNER, TEXTURE - CORNER, 1, CORNER);
        }
        blit(graphics, x, y, CORNER, CORNER, 0, 0, CORNER, CORNER);
        blit(graphics, right, y, CORNER, CORNER, TEXTURE - CORNER, 0, CORNER, CORNER);
        blit(graphics, x, bottom, CORNER, CORNER, 0, TEXTURE - CORNER, CORNER, CORNER);
        blit(graphics, right, bottom, CORNER, CORNER,
                TEXTURE - CORNER, TEXTURE - CORNER, CORNER, CORNER);
    }

    /** 板身色铺一块矩形（不画边）：擦原版残渣、给外框内部打底都用它。 */
    static void paintBody(GuiGraphics graphics, UiRect rect) {
        blit(graphics, rect.x(), rect.y(), rect.width(), rect.height(), CORNER, CORNER, 1, 1);
    }

    /** 格底：18×18 原版 slot 精灵 1:1 画在格点上（格点 = 槽位位置左上各 1px）。 */
    static void paintSlot(GuiGraphics graphics, int x, int y) {
        graphics.blit(SLOT, x, y, 0.0F, 0.0F, SLOT_SIZE, SLOT_SIZE, SLOT_SIZE, SLOT_SIZE);
    }

    private static void blit(GuiGraphics graphics,
                             int x, int y, int width, int height,
                             int u, int v, int uWidth, int vHeight) {
        graphics.blit(SKIN, x, y, width, height, (float) u, (float) v,
                uWidth, vHeight, TEXTURE, TEXTURE);
    }
}
