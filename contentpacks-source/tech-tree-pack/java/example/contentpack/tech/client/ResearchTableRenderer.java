package example.contentpack.tech.client;

import com.catoxide.catoxidesbattlerebuild.core.registry.GenericContentBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import example.contentpack.tech.TechBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/**
 * 研究台方块实体渲染器：外观来自 TaCZ 弹药工作台（见 {@link TaczTableModel}）。
 * <p>未装 TaCZ（或索引还没加载完）时退回原版制图台外观，避免方块整个隐形。
 */
public class ResearchTableRenderer implements BlockEntityRenderer<GenericContentBlockEntity> {

    private static final BlockState FALLBACK = Blocks.CARTOGRAPHY_TABLE.defaultBlockState();

    private final boolean taczLoaded;

    public ResearchTableRenderer(BlockEntityRendererProvider.Context context) {
        this.taczLoaded = ModList.get().isLoaded("tacz");
    }

    @Override
    public void render(GenericContentBlockEntity blockEntity, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int light, int overlay) {
        BlockState state = blockEntity.getBlockState();
        if (taczLoaded && TaczTableModel.renderWorld(pose, buffer, TechBlocks.facing(state), light, overlay)) {
            return;
        }
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(FALLBACK, pose, buffer, light, overlay);
    }
}
