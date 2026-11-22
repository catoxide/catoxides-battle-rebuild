package example.contentpack.tech.compat;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import example.contentpack.tech.TechBlocks;
import example.contentpack.tech.TechService;
import example.contentpack.tech.TechTiers;
import example.contentpack.tech.network.ConverterStatePayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 转换机方块实体：把接入的转速折算成研究点，写入水平朝向（输出面）前方那张研究台。
 *
 * <p>研究目标由研究台界面指定（每张台子一个）。只有存在目标、转速达到该目标 tier 的最低转速、
 * 且自动研究还没吃满 40% 时才转化；其它情况应力占用为 0（没有研究不消耗应力）。
 * 应力占用 = 8 SU × 2^(tier-1)，通过 {@code KineticNetwork.updateStressFor} 动态刷新。
 *
 * <p>小数部分累积在 {@link #pendingPoints} 里并随方块实体存档；整数部分交给
 * {@link TechService#creditAutoPoints} 写入当前目标节点（封顶 40%，超出丢弃）。
 */
public class StressConverterBlockEntity extends KineticBlockEntity {

    /** 每 RPM·tick 产出的研究点（待实测调参）。 */
    private static final double POINTS_PER_RPM_TICK = 1.0 / 512.0;

    private double pendingPoints;
    /** 本机累计入账的整数研究点（界面据此播放数据传递动画，不参与结算）。 */
    private long totalPoints;
    /** 已经上报给动力学网络的应力值；-1 强制首次刷新。 */
    private float reportedStress = -1.0F;

    /** 诊断用：上次打印的 tick 与状态串（只在状态串变化时打一行）。 */
    private long lastDiagTick = Long.MIN_VALUE / 2;
    private String lastDiag = "";

    public StressConverterBlockEntity(BlockPos pos, BlockState state) {
        super(CreateStressCompat.BLOCK_ENTITY.get(), pos, state);
    }

    @Override
    public float calculateStressApplied() {
        if (!(level instanceof ServerLevel serverLevel)) {
            return 0.0F;
        }
        return desiredStress(serverLevel);
    }

    @Override
    public float calculateAddedStressCapacity() {
        return 0.0F;
    }

    @Override
    public float getGeneratedSpeed() {
        return 0.0F;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        float desired = desiredStress(serverLevel);
        diagnose(serverLevel, desired);
        if (hasNetwork() && Math.abs(desired - reportedStress) > 0.01F) {
            getOrCreateNetwork().updateStressFor(this, desired);
            reportedStress = desired;
        }
        if (desired <= 0.0F || isOverStressed()) {
            return;
        }
        float speed = Math.abs(getSpeed());
        if (speed <= 0.0F) {
            return;
        }

        pendingPoints += speed * POINTS_PER_RPM_TICK;
        int whole = (int) pendingPoints;
        if (whole <= 0) {
            return;
        }
        pendingPoints -= whole;
        int accepted = TechService.creditAutoPoints(serverLevel, outputTarget(), whole);
        if (accepted > 0) {
            totalPoints += accepted;
            setChanged();
        }
    }

    /** 当前应该占用的应力：有目标、达到最低转速且自动研究未满 40% 时按 tier 计算，否则 0。 */
    private float desiredStress(ServerLevel serverLevel) {
        if (!TechBlocks.isResearchTable(serverLevel.getBlockState(outputTarget()))) {
            return 0.0F;
        }
        TechService.ActiveResearch active = TechService.activeResearch(serverLevel, outputTarget());
        if (!active.hasTarget() || active.cost() <= 0 || active.autoComplete()) {
            return 0.0F;
        }
        int minRpm = TechTiers.minRpm(active.node().tier());
        // 用理论转速：过载时 getSpeed() 归零，但机器本身仍应计入应力，避免网络每秒抖动
        if (Math.abs(getTheoreticalSpeed()) < minRpm) {
            return 0.0F;
        }
        return TechTiers.stressImpact(active.node().tier());
    }

    /**
     * 诊断：每秒最多一次、只在状态串变化时打一行。
     *
     * <p>「重启后检测不到研究台」从存档看不出来（朝向、目标、研究进度都持久化），
     * 只能把判定链路的输入直接打出来：朝向 → 目标方块 → 目标研究 → 转速/网络。
     * 状态不变不打，挂机不刷屏；重载后第一 tick 状态串从空变化，必打一行。
     * 进度（auto x/y）不进状态串 —— 它每秒都在变，会把日志刷成流水账；界面里看得见。
     */
    private void diagnose(ServerLevel serverLevel, float desired) {
        long gameTime = serverLevel.getGameTime();
        if (gameTime - lastDiagTick < 20L) {
            return;
        }
        lastDiagTick = gameTime;
        BlockPos target = outputTarget();
        boolean linked = TechBlocks.isResearchTable(serverLevel.getBlockState(target));
        TechService.ActiveResearch active = linked
                ? TechService.activeResearch(serverLevel, target)
                : TechService.ActiveResearch.NONE;
        String diag = String.format(
                "facing=%s target=%s linked=%s node=%s auto_full=%s desired=%.1f reported=%.1f"
                        + " speed=%.1f theoretical=%.1f overstressed=%s network=%s source=%s",
                getBlockState().getValue(HorizontalKineticBlock.HORIZONTAL_FACING),
                target.toShortString(), linked, active.hasTarget() ? active.nodeId() : "-",
                active.hasTarget() && active.autoComplete(), desired, reportedStress,
                getSpeed(), getTheoreticalSpeed(), isOverStressed(), hasNetwork(),
                source == null ? "-" : source.toShortString());
        if (!diag.equals(lastDiag)) {
            lastDiag = diag;
            LogManager.serverInfo("StressConverter", "%s @ %s", worldPosition.toShortString(), diag);
        }
    }

    private BlockPos outputTarget() {
        return worldPosition.relative(getBlockState().getValue(HorizontalKineticBlock.HORIZONTAL_FACING));
    }

    /**
     * 界面快照：转速、研究点增量、应力门槛与输出面研究台的目标/进度。
     * <p>只在服务端调用；增量与转化条件与 {@link #tick()} 使用同一套判定。
     */
    public ConverterStatePayload createState() {
        if (!(level instanceof ServerLevel serverLevel)) {
            return null;
        }
        BlockPos target = outputTarget();
        boolean linked = TechBlocks.isResearchTable(serverLevel.getBlockState(target));
        TechService.ActiveResearch active = linked
                ? TechService.activeResearch(serverLevel, target)
                : TechService.ActiveResearch.NONE;
        float rpm = Math.abs(getTheoreticalSpeed());
        boolean overstressed = isOverStressed();
        int tier = active.hasTarget() ? active.node().tier() : 0;
        int minRpm = active.hasTarget() ? TechTiers.minRpm(tier) : 0;
        boolean converting = active.hasTarget() && active.cost() > 0 && !overstressed
                && !active.autoComplete() && rpm >= minRpm;
        float pointsPerSecond = converting ? (float) (rpm * POINTS_PER_RPM_TICK * 20.0) : 0.0F;
        return new ConverterStatePayload(worldPosition,
                new ConverterStatePayload.Stats(rpm, pointsPerSecond, overstressed, totalPoints, minRpm),
                new ConverterStatePayload.Link(linked, active.nodeId(), tier,
                        active.auto(), active.manual(), active.cost()));
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        tag.putDouble("PendingPoints", pendingPoints);
        tag.putLong("TotalPoints", totalPoints);
        super.write(tag, registries, clientPacket);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        pendingPoints = tag.getDouble("PendingPoints");
        totalPoints = tag.getLong("TotalPoints");
        reportedStress = -1.0F;
    }
}
