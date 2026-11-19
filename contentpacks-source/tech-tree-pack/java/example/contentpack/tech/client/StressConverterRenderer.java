package example.contentpack.tech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import example.contentpack.tech.compat.StressConverterBlock;
import example.contentpack.tech.compat.StressConverterBlockEntity;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 压力转换器方块实体渲染器：渲染旋转轴（参考 Create 的 KineticBlockEntityRenderer + ShaftRenderer）。
 * <p>使用 {@link CachedBuffers#block} 拿已烘焙的轴模型，配合
 * {@link KineticBlockEntityRenderer#renderRotatingBuffer} 做标准旋转变换。
 * 轴的摆放方向由 {@code stress_converter_shaft} 的 {@code facing} 变体决定（与转换器同朝向，
 * 轴从输出面的背面接入）；转速为 0 时也照常渲染静止的轴。
 */
public class StressConverterRenderer implements BlockEntityRenderer<StressConverterBlockEntity> {

    public StressConverterRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(StressConverterBlockEntity blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        BlockState converterState = blockEntity.getBlockState();
        BlockState shaftState = StressConverterBlock.getShaftStateForRender(converterState);

        // 拿烘焙好的 SuperByteBuffer（含 UV、法线、光照信息）
        SuperByteBuffer shaftBuffer = CachedBuffers.block(
                KineticBlockEntityRenderer.KINETIC_BLOCK, shaftState);

        // 标准旋转变换：内部按 speed * renderTime 自动旋转
        // 传入 solid() 渲染类型（轴不透明）
        KineticBlockEntityRenderer.renderRotatingBuffer(
                blockEntity,
                shaftBuffer,
                poseStack,
                bufferSource.getBuffer(RenderType.solid()),
                packedLight
        );
    }

    @Override
    public boolean shouldRenderOffScreen(StressConverterBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 64; // 同 Create 默认视距
    }
}
