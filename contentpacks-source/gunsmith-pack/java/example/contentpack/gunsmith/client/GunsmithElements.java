package example.contentpack.gunsmith.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.IUiEditTarget;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiEditTargets;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.gunsmith.menu.GunsmithMenu;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;

/**
 * F8 布局元素：图纸屏里的背包块与退弹块可以像科技树屏那样单独拖动。
 *
 * <p>偏移由布局包（HUD 二期）下发并落盘到 {@code config/catoxidesbattlerebuild/ui-layout.json}
 * 的 {@code elements} 段；没有布局包时永远收不到 {@code setOffset}，两块停在默认位置（R3）。
 */
public final class GunsmithElements {

    private static final String MOD_ID = "gunsmith_pack";

    public static final Element BLUEPRINT = new Element(id("gunsmith_blueprint"), Kind.BLUEPRINT);
    public static final Element INVENTORY = new Element(id("gunsmith_inventory"), Kind.INVENTORY);
    public static final Element EJECT = new Element(id("gunsmith_eject"), Kind.EJECT);

    private GunsmithElements() {
    }

    public static void register() {
        UiEditTargets.register(BLUEPRINT);
        UiEditTargets.register(INVENTORY);
        UiEditTargets.register(EJECT);
    }

    private enum Kind {
        BLUEPRINT,
        INVENTORY,
        EJECT
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    public static final class Element implements IUiEditTarget {

        private final ResourceLocation id;
        private final Kind kind;
        private int offsetX;
        private int offsetY;

        private Element(ResourceLocation id, Kind kind) {
            this.id = id;
            this.kind = kind;
        }

        @Override
        public ResourceLocation id() {
            return id;
        }

        @Override
        public boolean present(AbstractContainerScreen<?> screen) {
            return screen instanceof GunsmithScreen;
        }

        @Override
        public UiRect baseBounds(AbstractContainerScreen<?> screen) {
            GunsmithScreen gunsmith = (GunsmithScreen) screen;
            return switch (kind) {
                case INVENTORY -> new UiRect(
                        gunsmith.getGuiLeft() + GunsmithMenu.INV_X,
                        gunsmith.getGuiTop() + GunsmithMenu.INV_Y,
                        GunsmithMenu.INV_COLS * GunsmithMenu.SLOT_CELL,
                        gunsmith.inventoryRows() * GunsmithMenu.SLOT_CELL);
                case EJECT -> new UiRect(
                        gunsmith.getGuiLeft() + GunsmithMenu.AMMO_X,
                        gunsmith.getGuiTop() + GunsmithMenu.AMMO_Y,
                        GunsmithMenu.SLOT_CELL, GunsmithMenu.SLOT_CELL);
                case BLUEPRINT -> new UiRect(
                        gunsmith.getGuiLeft() + GunsmithScreen.BLUEPRINT_X,
                        gunsmith.getGuiTop() + GunsmithScreen.BLUEPRINT_Y,
                        GunsmithScreen.BLUEPRINT_W, GunsmithScreen.BLUEPRINT_H);
            };
        }

        @Override
        public int offsetX() {
            return offsetX;
        }

        @Override
        public int offsetY() {
            return offsetY;
        }

        @Override
        public void setOffset(int x, int y) {
            this.offsetX = x;
            this.offsetY = y;
        }
    }
}