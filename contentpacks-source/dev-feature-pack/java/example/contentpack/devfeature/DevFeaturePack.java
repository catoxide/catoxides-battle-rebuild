package example.contentpack.devfeature;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPack;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPackContext;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.devfeature.command.LookTableCommand;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * dev-feature-pack —— 开发/调试功能集合包。
 *
 * <p>当前功能：
 * <ul>
 *   <li>{@code /lt} —— 准星对着容器（箱子/木桶/潜影盒）查看其 LootTable
 *       （{@link LookTableCommand}）。</li>
 * </ul>
 *
 * <p>包不能用 {@code @EventBusSubscriber}（FML 只扫主 mod jar），命令显式挂
 * {@link RegisterCommandsEvent}；不装包时 /lt 不存在（R3）。
 */
public final class DevFeaturePack implements ContentPack {

    private static final String TAG = "DevFeaturePack";

    @Override
    public String getId() {
        return "dev-feature-pack";
    }

    @Override
    public String getDisplayName() {
        return "Dev Feature";
    }

    @Override
    public String getVersion() {
        return "0.1.0";
    }

    @Override
    public void register(ContentPackContext context) {
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) ->
                LookTableCommand.register(event.getDispatcher()));

        // 客户端：/lt scan 的世界高亮（A7：包不能用 @EventBusSubscriber，显式挂监听器；
        // 绘制模式同 melee-combat-pack 的 SwordHitboxDebugRenderer）
        if (CatoxidesBattleRebuildConstants.CLIENT) {
            NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent e) -> {
                if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                    return;
                }
                LootHighlightRenderer.render(e.getPoseStack(), e.getCamera().getPosition());
            });
        }

        LogManager.serverInfo(TAG, "DevFeaturePack registered (/lt, /lt scan + world highlight)");
    }
}