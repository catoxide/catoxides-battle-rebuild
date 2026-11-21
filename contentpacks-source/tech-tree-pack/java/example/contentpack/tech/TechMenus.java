package example.contentpack.tech;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 研究界面的菜单类型登记。
 *
 * <p>开屏数据（台子坐标 + 层级 + 解锁物品格数）随菜单打开口令下发：{@code player.openMenu(..., buf -> ...)}
 * 写入，{@link IMenuTypeExtension#create} 的工厂在双端各读一次。这样菜单和屏不依赖全局静态变量，
 * 同屏多份菜单（理论上）也各带各的台子身份。
 */
public final class TechMenus {

    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, CatoxidesBattleRebuildConstants.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<TechTreeMenu>> TECH_TREE =
            MENUS.register("tech_tree", () -> IMenuTypeExtension.create(
                    (containerId, inventory, data) -> new TechTreeMenu(containerId, inventory,
                            data.readBlockPos(), data.readVarInt(), data.readVarInt())));

    private TechMenus() {
    }

    public static void register(IEventBus modBus) {
        MENUS.register(modBus);
    }

    public static MenuType<TechTreeMenu> type() {
        return TECH_TREE.get();
    }
}
