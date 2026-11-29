package example.contentpack.sagittarius;

import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPack;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPackContext;
import com.catoxide.catoxidesbattlerebuild.core.registry.BatchContentRegistrar;
import com.catoxide.catoxidesbattlerebuild.core.tech.TechDataCaps;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 当前版本数据包：注册部件物品（{@code items/*.json}），并通过
 * {@link TechDataCaps#TREE_DATA} 向科技树包提供 {@code techs/tree.json}。
 *
 * <p>本包不含机制代码；研究台、界面、网络与进度都在 tech-tree-pack。
 */
public class SagittariusPack implements ContentPack {

    private static final String TAG = "SagittariusPack";
    private static final String TREE_PATH = "techs/tree.json";

    @Override
    public String getId() {
        return "sagittarius";
    }

    @Override
    public String getDisplayName() {
        return "Sagittarius";
    }

    @Override
    public String getVersion() {
        return "0.1.0";
    }

    @Override
    public void register(ContentPackContext context) {
        BatchContentRegistrar.Result items = context.registerItemsAndBlocksFromJar();
        LogManager.serverInfo(TAG, "items/blocks registered: items={}, blocks={}",
                items.items(), items.blocks());
        if (!items.problems().isEmpty()) {
            LogManager.serverError(TAG, "item/block registration problems: {}", items.problems());
        }

        context.provide(TechDataCaps.TREE_DATA, SagittariusPack::readTreeJson);
    }

    private static String readTreeJson() {
        try (InputStream in = SagittariusPack.class.getClassLoader().getResourceAsStream(TREE_PATH)) {
            if (in == null) {
                LogManager.serverError(TAG, "缺少 %s（应位于包 jar 根目录）", TREE_PATH);
                return null;
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LogManager.serverError(TAG, "读取 %s 失败: %s", TREE_PATH, e.getMessage());
            return null;
        }
    }
}