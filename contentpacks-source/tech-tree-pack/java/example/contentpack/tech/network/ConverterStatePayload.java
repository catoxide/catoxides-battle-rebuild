package example.contentpack.tech.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：转换器实时状态。
 *
 * <p>{@link Stats#totalPoints()} 是方块实体寿命内的累计自动产出（整数），客户端只拿两次快照的差值
 * 驱动「研究点从转换器流向研究台」的动画，不参与任何计算。
 * {@link Link} 携带输出面研究台当前的研究目标与进度（{@code nodeId} 为空 = 没有进行中的研究）。
 */
public record ConverterStatePayload(BlockPos pos, Stats stats, Link link) implements CustomPacketPayload {

    /** @param minRpm 当前研究目标 tier 对应的最低转速（无目标时为 0） */
    public record Stats(float rpm, float pointsPerSecond, boolean overstressed,
                        long totalPoints, int minRpm) {

        public static final StreamCodec<ByteBuf, Stats> CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Stats::rpm,
                ByteBufCodecs.FLOAT, Stats::pointsPerSecond,
                ByteBufCodecs.BOOL, Stats::overstressed,
                ByteBufCodecs.VAR_LONG, Stats::totalPoints,
                ByteBufCodecs.VAR_INT, Stats::minRpm,
                Stats::new);
    }

    /**
     * 输出面那一格的状态。
     *
     * @param linked 输出面是否对准研究台
     * @param nodeId 当前研究目标节点 id（空 = 没有进行中的研究）
     * @param tier   目标节点 tier（无目标时为 0）
     * @param auto   目标节点的自动研究进度
     * @param manual 目标节点的手动研究进度
     * @param cost   目标节点的解锁所需研究点
     */
    public record Link(boolean linked, String nodeId, int tier, int auto, int manual, int cost) {

        public static final StreamCodec<ByteBuf, Link> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Link::linked,
                ByteBufCodecs.STRING_UTF8, Link::nodeId,
                ByteBufCodecs.VAR_INT, Link::tier,
                ByteBufCodecs.VAR_INT, Link::auto,
                ByteBufCodecs.VAR_INT, Link::manual,
                ByteBufCodecs.VAR_INT, Link::cost,
                Link::new);

        public boolean hasTarget() {
            return linked && !nodeId.isEmpty();
        }

        public int total() {
            return auto + manual;
        }
    }

    public static final Type<ConverterStatePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(
                    CatoxidesBattleRebuildConstants.MODID, "converter_state"));

    public static final StreamCodec<ByteBuf, ConverterStatePayload> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ConverterStatePayload::pos,
            Stats.CODEC, ConverterStatePayload::stats,
            Link.CODEC, ConverterStatePayload::link,
            ConverterStatePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
