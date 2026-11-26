package example.contentpack.containeroverhaul.client;

import example.contentpack.containeroverhaul.survival.SurvivalMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * 服务端开的生存菜单（{@link SurvivalMenu}）对应的屏。
 *
 * <p>合成区版式跟着菜单的解锁状态走：解锁后原位的 2×2 变 3×3（同屏同菜单，不另开屏），
 * 未解锁仍是 2×2。解锁状态由服务端判定、经菜单数据槽持续同步 —— 装上/卸下升级件时
 * 不用关屏重开，下一帧就换版式（见 {@link SurvivalMenu#setUnlocked}）。
 */
public final class SurvivalMenuScreen extends AbstractSurvivalScreen<SurvivalMenu> {

    public SurvivalMenuScreen(SurvivalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    public boolean crafting3x3() {
        return getMenu().unlocked();
    }

    /** 菜单里恒有 9 格网格：未解锁时后 5 格也要由合成块推到屏外。 */
    @Override
    public int craftingSlots() {
        return SurvivalMenu.GRID_FIRST_SLOT + SurvivalMenu.GRID_SLOTS;
    }
}