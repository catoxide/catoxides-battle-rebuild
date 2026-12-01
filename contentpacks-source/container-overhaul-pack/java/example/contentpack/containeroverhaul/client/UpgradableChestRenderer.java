package example.contentpack.containeroverhaul.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import example.contentpack.containeroverhaul.chest.ChestTier;
import example.contentpack.containeroverhaul.chest.UpgradableChestBlock;
import example.contentpack.containeroverhaul.chest.UpgradableChestBlockEntity;
import example.contentpack.containeroverhaul.chest.UpgradableChests;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 把当前档位的升级材料渲染在箱子的朝向面（木桶的“盖子”那面），类似物品展示框，
 * 但不支持旋转、也不吃点击。
 *
 * <p>只在有档位时渲染；材料是 {@link UpgradableChests#materialFor(ChestTier)}（消耗掉的
 * 那份材料的展示副本），不读玩家的升级槽。
 */
public class UpgradableChestRenderer implements BlockEntityRenderer<UpgradableChestBlockEntity> {

    public UpgradableChestRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(UpgradableChestBlockEntity chest, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int light, int overlay) {
        ChestTier tier = chest.tier();
        if (tier == ChestTier.EMPTY) {
            return;
        }
        ItemStack stack = UpgradableChests.materialFor(tier);
        if (stack.isEmpty()) {
            return;
        }
        Direction facing = chest.getBlockState().getValue(UpgradableChestBlock.FACING);

        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(facing.getRotation());
        // 面中心往外 1/16，避免和桶盖贴图打架；0.5 格面 → 0.4375 是框的经典偏移
        pose.translate(0.0, 0.0, 0.4375);
        pose.mulPose(Axis.YP.rotationDegrees(180)); // 让物品正面朝外
        pose.scale(0.5F, 0.5F, 0.5F);
        net.minecraft.client.Minecraft.getInstance().getItemRenderer().renderStatic(
                stack, ItemDisplayContext.FIXED, light, overlay, pose, buffer, chest.getLevel(), 0);
        pose.popPose();
    }
}
