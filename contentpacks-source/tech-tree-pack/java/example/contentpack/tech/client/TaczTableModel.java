package example.contentpack.tech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.resource.index.ClientBlockIndex;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 研究台外观：直接复用 TaCZ 弹药工作台（{@code tacz:ammo_workbench}）的
 * {@link ClientBlockIndex}（BedrockModel + 贴图 + 物品 transforms），
 * 变换链与 TaCZ 的 {@code GunSmithTableRenderer} / {@code GunSmithTableItemRenderer} 逐项一致。
 *
 * <p>本类是包里唯一接触 TaCZ 类的地方，只在 {@code ModList.isLoaded("tacz")} 为真时被调用，
 * TaCZ 缺席时这些类不会被加载。
 */
final class TaczTableModel {

    /** TaCZ 内置默认枪包里的弹药台索引（文件 {@code data/tacz/index/blocks/ammo_workbench.json}）。 */
    private static final ResourceLocation INDEX_ID =
            ResourceLocation.fromNamespaceAndPath("tacz", "ammo_workbench");

    private TaczTableModel() {
    }

    /** 世界内渲染；索引尚未加载（资源重载中）或模型缺失时返回 false，由调用方走兜底。 */
    static boolean renderWorld(PoseStack pose, MultiBufferSource buffer, Direction facing,
                               int light, int overlay) {
        ClientBlockIndex index = index();
        if (index == null || index.getModel() == null) {
            return false;
        }
        pose.pushPose();
        pose.translate(0.5, 1.5, 0.5);
        pose.mulPose(Axis.ZN.rotationDegrees(180.0F));
        // TaCZ 的 parseRotation：90*(3-2D值) - 90，绕 -Y 轴。
        // 弹药台模型的工作面方向与其方块 facing 差 90°（实测整体顺时针偏转），
        // 取 facing 的顺时针邻居再套公式，等价于该角再减 90°。
        pose.mulPose(Axis.YN.rotationDegrees(270.0F - 90.0F * facing.getClockWise().get2DDataValue()));
        index.getModel().render(pose, ItemDisplayContext.NONE,
                RenderType.entityCutout(index.getTexture()), light, overlay);
        pose.popPose();
        return true;
    }

    /** 物品形态（GUI/手持/掉落）渲染；display transforms 取自 TaCZ 的弹药台 display 文件。 */
    static boolean renderItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                              MultiBufferSource buffer, int light, int overlay) {
        ClientBlockIndex index = index();
        if (index == null || index.getModel() == null) {
            return false;
        }
        pose.pushPose();
        pose.translate(0.5F, 0.5F, 0.5F);
        index.getTransforms().getTransform(context).apply(false, pose);
        pose.translate(-0.5F, -0.5F, -0.5F);
        pose.translate(0.5, 1.5, 0.5);
        pose.mulPose(Axis.ZN.rotationDegrees(180.0F));
        index.getModel().render(pose, ItemDisplayContext.NONE,
                RenderType.entityTranslucent(index.getTexture()), light, overlay);
        pose.popPose();
        return true;
    }

    private static ClientBlockIndex index() {
        return TimelessAPI.getClientBlockIndex(INDEX_ID).orElse(null);
    }
}
