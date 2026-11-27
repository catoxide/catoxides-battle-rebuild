package example.contentpack.gunsmith;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPack;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPackContext;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.gunsmith.client.GunsmithClient;
import example.contentpack.gunsmith.data.GunsmithData;
import example.contentpack.gunsmith.menu.GunsmithMenus;
import example.contentpack.gunsmith.network.GunsmithNetwork;

/**
 * 枪械图纸拆装 UI。
 *
 * <p>两条链路共用一套数据：主手有枪 → 改装（挂点/配件从枪栈现读，部件可拖入替换，
 * 换件后的成品仍由 {@code gunsmith/assemblies.json} 的三元组决定）；
 * 主手无枪 → 组装（枪身 + 枪管 + 枪机 三件查表决定成品枪）。
 * 两条链路产出的枪都把三件物品 id 记进 {@code gunsmith_parts}，后续换件/拆解直接读。
 */
public final class GunsmithPack implements ContentPack {

    private static final String TAG = "GunsmithPack";

    @Override
    public String getId() {
        return "gunsmith_pack";
    }

    @Override
    public String getDisplayName() {
        return "Gunsmith Pack";
    }

    @Override
    public String getVersion() {
        return "0.1.0";
    }

    @Override
    public void register(ContentPackContext context) {
        GunsmithNetwork.register(context.getModEventBus());
        GunsmithMenus.register(context.getModEventBus());
        GunsmithData.loadIndex();

        if (!CatoxidesBattleRebuildConstants.CLIENT) {
            LogManager.serverInfo(TAG, "GunsmithPack registered (server)");
            return;
        }

        GunsmithClient.init(context.getModEventBus());
        LogManager.serverInfo(TAG, "GunsmithPack registered (client)");
    }
}
