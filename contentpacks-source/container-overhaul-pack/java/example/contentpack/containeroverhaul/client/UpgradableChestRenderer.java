package example.contentpack.containeroverhaul.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import example.contentpack.containeroverhaul.chest.UpgradableChestBlock;
import example.contentpack.containeroverhaul.chest.UpgradableChestBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 把当前档位的升级材料渲染在箱子的朝向面（木桶的“盖子”那面），类似物品展示框，
 * 但不支持旋转、也不吃点击。
 *
 * <p>渲染的是箱子里单独的<b>展示槽</b>（{@link UpgradableChestBlockEntity#display()}），
 * 与升级档位无关；放什么显示什么，不消耗。
 */
public class UpgradableChestRenderer implements BlockEntityRenderer<UpgradableChestBlockEntity> {

    public UpgradableChestRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(UpgradableChestBlockEntity chest, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int light, int overlay) {
        ItemStack stack = chest.display();
        if (stack.isEmpty()) {
            return;
        }
        Direction facing = chest.getBlockState().getValue(UpgradableChestBlock.FACING);

        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        // 把本地 +Z 转到朝外的面法线：Direction.getRotation() 是 HUD 用的，不是面朝向
        switch (facing) {
            case SOUTH -> {
            }
            case NORTH -> pose.mulPose(Axis.YP.rotationDegrees(180.0F));
            case EAST -> pose.mulPose(Axis.YP.rotationDegrees(90.0F));
            case WEST -> pose.mulPose(Axis.YP.rotationDegrees(-90.0F));
            case UP -> pose.mulPose(Axis.XN.rotationDegrees(90.0F));
            case DOWN -> pose.mulPose(Axis.XP.rotationDegrees(90.0F));
        }
        // 方块类物品以面中心为基准（半进半出，像嵌在面上）；平板物品贴面
        float offset = stack.getItem() instanceof BlockItem ? 0.0F : 0.01F;
        pose.translate(0.0, 0.0, 0.5F + offset);
        pose.scale(0.5F, 0.5F, 0.5F);
        // 用面外那一格的 light；FIXED 是物品展示框的平光，这里改成 NONE 走方块/世界光照
        int faceLight = chest.getLevel() == null
                ? light
                : net.minecraft.client.renderer.LevelRenderer.getLightColor(
                        chest.getLevel(), chest.getBlockPos().relative(facing));
        net.minecraft.client.Minecraft.getInstance().getItemRenderer().renderStatic(
                stack, ItemDisplayContext.NONE, faceLight, overlay, pose, buffer, chest.getLevel(), 0);
        pose.popPose();
    }
}
