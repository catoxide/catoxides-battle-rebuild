package example.contentpack.devfeature;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import com.mojang.blaze3d.systems.RenderSystem;

import java.util.Map;

/**
 * 扫描高亮渲染器（客户端）：把 {@link HighlightStore} 里的每个坐标画成 1×1×1 线框。
 *
 * <p>绘制模式与 melee-combat-pack 的 SwordHitboxDebugRenderer 同源
 * （RenderLevelStageEvent AFTER_PARTICLES + renderBuffers().bufferSource()
 * + RenderType.lines()，结尾无参 endBatch()）。
 *
 * <p>绘制时尝试关闭深度测试（画完恢复）；实测线框仍可能被地形遮挡——
 * 这是渲染管线的默认行为，单批绘制不保证深度状态，定位主要靠 /lt goto 传送。
 */
public final class LootHighlightRenderer {

    private LootHighlightRenderer() {
    }

    public static void render(PoseStack poseStack, Vec3 camPos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Map<BlockPos, Integer> map = HighlightStore.get(mc.level.dimension());
        if (map == null || map.isEmpty()) {
            return;
        }

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
        RenderSystem.disableDepthTest();
        try {
            MultiBufferSource.BufferSource bs = mc.renderBuffers().bufferSource();
            VertexConsumer vc = bs.getBuffer(RenderType.lines());
            for (Map.Entry<BlockPos, Integer> entry : map.entrySet()) {
                BlockPos pos = entry.getKey();
                int argb = entry.getValue();
                float r = ((argb >> 16) & 0xFF) / 255.0F;
                float g = ((argb >> 8) & 0xFF) / 255.0F;
                float b = (argb & 0xFF) / 255.0F;
                float a = ((argb >> 24) & 0xFF) / 255.0F;
                LevelRenderer.renderLineBox(poseStack, vc,
                        pos.getX(), pos.getY(), pos.getZ(),
                        pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1,
                        r, g, b, a);
            }
            bs.endBatch();
        } finally {
            RenderSystem.enableDepthTest();
            poseStack.popPose();
        }
    }
}