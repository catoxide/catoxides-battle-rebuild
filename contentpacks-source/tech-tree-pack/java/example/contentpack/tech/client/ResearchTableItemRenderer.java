package example.contentpack.tech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/**
 * 研究台物品渲染器（{@code builtin/entity} + IClientItemExtensions 的 BEWLR）。
 * <p>与方块共用 TaCZ 弹药台索引；未装 TaCZ 时退回原版制图台模型，避免物品图标消失。
 */
public class ResearchTableItemRenderer extends BlockEntityWithoutLevelRenderer {

    private static final BlockState FALLBACK = Blocks.CARTOGRAPHY_TABLE.defaultBlockState();

    private final boolean taczLoaded;

    public ResearchTableItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(),
                Minecraft.getInstance().getEntityModels());
        this.taczLoaded = ModList.get().isLoaded("tacz");
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                             MultiBufferSource buffer, int light, int overlay) {
        if (taczLoaded && TaczTableModel.renderItem(stack, context, pose, buffer, light, overlay)) {
            return;
        }
        pose.pushPose();
        pose.translate(0.5F, 0.5F, 0.5F);
        pose.scale(0.625F, 0.625F, 0.625F);
        pose.translate(-0.5F, -0.5F, -0.5F);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(FALLBACK, pose, buffer, light, overlay);
        pose.popPose();
    }
}
