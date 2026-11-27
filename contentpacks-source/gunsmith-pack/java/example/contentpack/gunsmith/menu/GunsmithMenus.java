package example.contentpack.gunsmith.menu;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 图纸菜单的类型登记（双端）：服务端开菜单，客户端按类型构造同形菜单并挂屏。
 *
 * <p>开屏数据只带一个模式字节（改装 / 组装）；枪 id、挂点、配件都在两端各自从
 * 主手枪栈现读，不走快照。
 */
public final class GunsmithMenus {

    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, CatoxidesBattleRebuildConstants.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<GunsmithMenu>> BLUEPRINT =
            MENUS.register("gunsmith_blueprint", () -> IMenuTypeExtension.create(
                    (containerId, inventory, data) -> {
                        int mode = 0;
                        int unlocked = GunsmithMenu.ITEM_SLOTS;
                        int gunSlot = GunsmithMenu.GUN_IN_HAND;
                        if (data != null && data.readableBytes() > 0) {
                            mode = data.readByte();
                            if (data.readableBytes() > 0) {
                                unlocked = data.readVarInt();
                            }
                            if (data.readableBytes() > 0) {
                                gunSlot = data.readVarInt();
                            }
                        }
                        return new GunsmithMenu(containerId, inventory, mode, unlocked, gunSlot);
                    }));

    private GunsmithMenus() {
    }

    public static void register(IEventBus modBus) {
        MENUS.register(modBus);
    }

    public static MenuType<GunsmithMenu> type() {
        return BLUEPRINT.get();
    }
}
