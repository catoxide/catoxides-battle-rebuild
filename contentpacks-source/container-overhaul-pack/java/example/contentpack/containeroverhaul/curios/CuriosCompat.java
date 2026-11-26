package example.contentpack.containeroverhaul.curios;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;

/**
 * Curios 缺席门禁：本包所有与 Curios 有关的入口都先过这里。
 *
 * <p>Curios 是外部 mod（NeoForge ≥21.1.60）。缺席时整块 Curios 功能区禁用，主块与合成屏照常
 * （Q10 已定）。本类<b>不 import 任何 Curios 类型</b>：它只查 {@code ModList}，真正碰 API 的
 * {@link CuriosAccess} 只有在 {@link #install} 判定存在之后才会被类加载 —— 缺席时不会因
 * {@code NoClassDefFoundError} 拖垮整个包。
 */
public final class CuriosCompat {

    public static final String MOD_ID = "curios";

    private CuriosCompat() {
    }

    public static boolean available() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(MOD_ID);
    }

    /** 存在才接线：网络包、绑定/死亡规则、自带屏门禁。 */
    public static void install(IEventBus modBus) {
        if (!available()) {
            LogManager.serverInfo(ContainerOverhaulPack.ID,
                    "Curios 未安装：Curios 功能区禁用，主块与合成屏照常");
            return;
        }
        CuriosAccess.install(modBus);
    }
}
