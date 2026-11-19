package example.contentpack.tech.client;

import example.contentpack.tech.TechBlocks;
import example.contentpack.tech.TechNode;
import example.contentpack.tech.TechTiers;
import example.contentpack.tech.TechTreeLoader;
import example.contentpack.tech.compat.CreateStressCompat;
import example.contentpack.tech.compat.StressConverterBlockEntity;
import example.contentpack.tech.network.ConverterStatePayload;
import example.contentpack.tech.network.ConverterStateRequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 应力转换器状态界面。
 *
 * <p>上方黑色粒子腔里是卢瑟福原子模型：电子角速度跟随当前转速（过载时停转）；
 * 中间一行是「转换器 → 研究台」的数据传递动画，金色光点只在服务端真的记入整数研究点时出现；
 * 底部居中显示当前转速与研究点增量，末行是输出面研究台的对准/余额状态。
 *
 * <p>数值以服务端快照为准（每 {@value #REQUEST_INTERVAL} tick 请求一次），客户端只做插值平滑。
 */
public final class StressConverterScreen extends Screen {

    private static final int PANEL_W = 224;
    private static final int PANEL_H = 244;
    private static final int REQUEST_INTERVAL = 4;
    /** 每 RPM 的角速度（弧度/秒）：256 RPM ≈ 0.73 圈/秒。 */
    private static final float SPIN_PER_RPM = 0.018F;
    private static final long PIP_TRAVEL_MS = 1100L;
    private static final int MAX_PIPS = 16;
    private static final double REACH_SQR = 8.0 * 8.0;

    private static final int PANEL = 0xFF151A1F;
    private static final int BORDER = 0xFF3A4650;
    private static final int CHAMBER = 0xFF04070B;
    private static final int CHAMBER_BORDER = 0xFF2B3844;
    private static final int LINK_BG = 0xFF0E1318;
    private static final int STATS_BG = 0xFF111820;
    private static final int TEXT = 0xFFEDEDED;
    private static final int TEXT_DIM = 0xFFB0B0B0;
    private static final int OK_COLOR = 0xFF8FD07A;
    private static final int BAD_COLOR = 0xFFFF7070;
    private static final int MET_COLOR = 0xFFE0C060;
    private static final int ORBIT_COLOR = 0x5533A8D8;
    private static final int ELECTRON_COLOR = 0xFF7FE9FF;
    private static final int ELECTRON_TRAIL = 0x337FE9FF;
    private static final int NUCLEUS_COLOR = 0xFFFF8A4C;
    private static final int TRACK_COLOR = 0xFF2A4E60;

    private static final float[] ORBIT_TILT = {0.0F, (float) (Math.PI / 3.0), (float) (2.0 * Math.PI / 3.0)};
    private static final float[] ORBIT_SPEED = {1.0F, 0.78F, 1.22F};
    private static final float[] ORBIT_PHASE = {0.0F, 2.1F, 4.2F};

    private final BlockPos pos;
    private final List<Pip> pips = new ArrayList<>();

    private boolean synced;
    private boolean linked;
    private boolean overstressed;
    private float targetRpm;
    private float displayRpm;
    private float targetRate;
    private float displayRate;
    private long lastTotalPoints;
    private String targetNodeId = "";
    private int targetTier;
    private int autoPoints;
    private int manualPoints;
    private int researchCost;
    private int minRpm;
    private int requestTicks;
    private long lastFrameMillis;
    private float spinAngle;

    public StressConverterScreen(BlockPos pos) {
        super(Component.translatable("tech_tree_pack.converter.title"));
        this.pos = pos.immutable();
    }

    public static void open(BlockPos pos) {
        Minecraft.getInstance().setScreen(new StressConverterScreen(pos));
    }

    /** 包可能属于别的界面/已关闭：只把快照交给仍然开着的同名界面。 */
    public static void receive(ConverterStatePayload payload) {
        if (Minecraft.getInstance().screen instanceof StressConverterScreen screen
                && screen.pos.equals(payload.pos())) {
            screen.accept(payload);
        }
    }

    @Override
    protected void init() {
        requestTicks = 0;
        requestState();
    }

    /** 界面开着时持续向服务端要快照；方块没了或走太远就自动关闭。 */
    @Override
    public void tick() {
        super.tick();
        LocalPlayer player = minecraft == null ? null : minecraft.player;
        if (player == null || minecraft.level == null
                || !(minecraft.level.getBlockEntity(pos) instanceof StressConverterBlockEntity)
                || player.distanceToSqr(Vec3.atCenterOf(pos)) > REACH_SQR) {
            onClose();
            return;
        }
        if (++requestTicks >= REQUEST_INTERVAL) {
            requestTicks = 0;
            requestState();
        }
    }

    private void requestState() {
        if (minecraft != null && minecraft.getConnection() != null) {
            PacketDistributor.sendToServer(new ConverterStateRequestPayload(pos));
        }
    }

    private void accept(ConverterStatePayload payload) {
        ConverterStatePayload.Stats stats = payload.stats();
        ConverterStatePayload.Link link = payload.link();
        targetRpm = stats.rpm();
        targetRate = stats.pointsPerSecond();
        overstressed = stats.overstressed();
        minRpm = stats.minRpm();
        linked = link.linked();
        targetNodeId = link.nodeId();
        targetTier = link.tier();
        autoPoints = link.auto();
        manualPoints = link.manual();
        researchCost = link.cost();
        if (!synced) {
            synced = true;
            lastTotalPoints = stats.totalPoints();
        } else {
            long delta = stats.totalPoints() - lastTotalPoints;
            lastTotalPoints = stats.totalPoints();
            if (linked && delta > 0) {
                spawnPips((int) Math.min(delta, 10));
            }
        }
        if (!linked) {
            pips.clear();
        }
    }

    private void spawnPips(int count) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < count && pips.size() < MAX_PIPS; i++) {
            pips.add(new Pip(now + i * 45L));
        }
    }

    // ==================== 渲染 ====================

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        float dt = lastFrameMillis == 0L ? 0.0F
                : Math.min(0.1F, (now - lastFrameMillis) / 1000.0F);
        lastFrameMillis = now;
        displayRpm += (targetRpm - displayRpm) * Math.min(1.0F, dt * 8.0F);
        displayRate += (targetRate - displayRate) * Math.min(1.0F, dt * 8.0F);
        spinAngle += dt * (overstressed ? 0.0F : displayRpm) * SPIN_PER_RPM;
        if (spinAngle > (float) (Math.PI * 200.0)) {
            spinAngle -= (float) (Math.PI * 200.0);
        }

        int px = (width - PANEL_W) / 2;
        int py = (height - PANEL_H) / 2;

        graphics.fill(0, 0, width, height, 0xB4000000);
        graphics.fill(px, py, px + PANEL_W, py + PANEL_H, PANEL);
        graphics.fill(px, py, px + PANEL_W, py + 1, BORDER);
        graphics.fill(px, py + PANEL_H - 1, px + PANEL_W, py + PANEL_H, BORDER);
        graphics.fill(px, py, px + 1, py + PANEL_H, BORDER);
        graphics.fill(px + PANEL_W - 1, py, px + PANEL_W, py + PANEL_H, BORDER);

        graphics.drawString(font, title.getString(), px + 8, py + 8, TEXT, false);
        String hint = tr("tech_tree_pack.converter.hint");
        graphics.drawString(font, hint, px + PANEL_W - 8 - font.width(hint), py + 8, TEXT_DIM, false);

        drawChamber(graphics, px + 8, py + 22, PANEL_W - 16, 104);
        drawLink(graphics, px + 8, py + 132, PANEL_W - 16, 36, now);
        drawStats(graphics, px + 8, py + 174, PANEL_W - 16, 52);
    }

    private void drawChamber(GuiGraphics graphics, int x, int y, int w, int h) {
        graphics.fill(x, y, x + w, y + h, CHAMBER);
        graphics.fill(x, y, x + w, y + 1, CHAMBER_BORDER);
        graphics.fill(x, y + h - 1, x + w, y + h, CHAMBER_BORDER);
        graphics.fill(x, y, x + 1, y + h, CHAMBER_BORDER);
        graphics.fill(x + w - 1, y, x + w, y + h, CHAMBER_BORDER);

        int cx = x + w / 2;
        int cy = y + h / 2;
        for (float tilt : ORBIT_TILT) {
            drawOrbitPath(graphics, cx, cy, tilt);
        }
        drawNucleus(graphics, cx, cy);
        for (int i = 0; i < ORBIT_TILT.length; i++) {
            drawElectron(graphics, cx, cy, ORBIT_TILT[i], i);
        }
    }

    /** 倾斜椭圆轨道：a=62、b=18，用逐点小方块画线。 */
    private void drawOrbitPath(GuiGraphics graphics, int cx, int cy, float tilt) {
        double cos = Math.cos(tilt);
        double sin = Math.sin(tilt);
        int steps = 220;
        for (int i = 0; i < steps; i++) {
            double t = Math.PI * 2.0 * i / steps;
            double ex = Math.cos(t) * 62.0;
            double ey = Math.sin(t) * 18.0;
            int x = (int) Math.round(cx + ex * cos - ey * sin);
            int y = (int) Math.round(cy + ex * sin + ey * cos);
            graphics.fill(x, y, x + 1, y + 1, ORBIT_COLOR);
        }
    }

    private void drawElectron(GuiGraphics graphics, int cx, int cy, float tilt, int index) {
        double cos = Math.cos(tilt);
        double sin = Math.sin(tilt);
        float angle = spinAngle * ORBIT_SPEED[index] + ORBIT_PHASE[index];
        for (int trail = 4; trail >= 0; trail--) {
            double t = angle - trail * 0.05;
            double ex = Math.cos(t) * 62.0;
            double ey = Math.sin(t) * 18.0;
            int x = (int) Math.round(cx + ex * cos - ey * sin);
            int y = (int) Math.round(cy + ex * sin + ey * cos);
            if (trail == 0) {
                graphics.fill(x - 1, y - 1, x + 2, y + 2, ELECTRON_COLOR);
            } else {
                graphics.fill(x, y, x + 1, y + 1, ELECTRON_TRAIL);
            }
        }
    }

    private void drawNucleus(GuiGraphics graphics, int cx, int cy) {
        int[][] protons = {{0, 0}, {3, 1}, {-3, 1}, {1, -3}, {-1, 3}, {4, -2}, {-4, -2}};
        for (int[] proton : protons) {
            int x = cx + proton[0];
            int y = cy + proton[1];
            graphics.fill(x - 1, y - 1, x + 2, y + 2, NUCLEUS_COLOR);
        }
    }

    private void drawLink(GuiGraphics graphics, int x, int y, int w, int h, long now) {
        graphics.fill(x, y, x + w, y + h, LINK_BG);
        graphics.fill(x, y, x + w, y + 1, CHAMBER_BORDER);
        graphics.fill(x, y + h - 1, x + w, y + h, CHAMBER_BORDER);

        Item converterItem = CreateStressCompat.ITEM == null ? null : CreateStressCompat.ITEM.get();
        if (converterItem != null) {
            graphics.renderItem(new ItemStack(converterItem), x + 8, y + 10);
        }
        Block table = TechBlocks.researchTable();
        if (table != null) {
            graphics.renderItem(new ItemStack(table), x + w - 24, y + 10);
        }

        int lineY = y + 18;
        int lineStart = x + 28;
        int lineEnd = x + w - 28;
        graphics.fill(lineStart, lineY, lineEnd, lineY + 1, linked ? TRACK_COLOR : 0xFF232B31);
        if (linked) {
            graphics.fill(lineEnd - 4, lineY - 2, lineEnd - 1, lineY + 2, TRACK_COLOR);
            graphics.fill(lineEnd - 2, lineY - 3, lineEnd, lineY + 3, TRACK_COLOR);
            pips.removeIf(pip -> now - pip.startMillis > PIP_TRAVEL_MS);
            for (Pip pip : pips) {
                long elapsed = now - pip.startMillis;
                if (elapsed < 0L) {
                    continue;
                }
                float t = elapsed / (float) PIP_TRAVEL_MS;
                int pipX = Math.round(lineStart + (lineEnd - lineStart) * t);
                graphics.fill(pipX - 1, lineY - 1, pipX + 2, lineY + 2, MET_COLOR);
            }
        }
    }

    private void drawStats(GuiGraphics graphics, int x, int y, int w, int h) {
        graphics.fill(x, y, x + w, y + h, STATS_BG);
        graphics.fill(x, y, x + w, y + 1, CHAMBER_BORDER);
        int centerX = x + w / 2;

        String rpmValue = synced ? String.format(Locale.ROOT, "%.1f", displayRpm) : "--";
        String speedLine = minRpm > 0
                ? tr("tech_tree_pack.converter.speed_min", rpmValue, minRpm)
                : tr("tech_tree_pack.converter.speed", rpmValue);
        graphics.drawCenteredString(font, font.plainSubstrByWidth(speedLine, w - 8),
                centerX, y + 4, overstressed ? BAD_COLOR : TEXT);

        String rateValue = synced ? String.format(Locale.ROOT, "%.1f", displayRate) : "--";
        graphics.drawCenteredString(font, tr("tech_tree_pack.converter.rate", rateValue),
                centerX, y + 16, displayRate > 0.0F ? MET_COLOR : TEXT_DIM);

        String targetLine;
        int targetColor;
        if (!synced) {
            targetLine = "...";
            targetColor = TEXT_DIM;
        } else if (!linked) {
            targetLine = tr("tech_tree_pack.converter.unlinked");
            targetColor = BAD_COLOR;
        } else if (targetNodeId.isEmpty()) {
            targetLine = tr("tech_tree_pack.converter.no_research");
            targetColor = TEXT_DIM;
        } else {
            targetLine = tr("tech_tree_pack.converter.research", targetTitle(), targetTier);
            targetColor = TEXT;
        }
        graphics.drawCenteredString(font, font.plainSubstrByWidth(targetLine, w - 8),
                centerX, y + 28, targetColor);

        String statusLine = "";
        int statusColor = TEXT_DIM;
        if (synced && !targetNodeId.isEmpty()) {
            if (overstressed) {
                statusLine = tr("tech_tree_pack.converter.overstressed");
                statusColor = BAD_COLOR;
            } else if (TechTiers.autoComplete(autoPoints, researchCost)) {
                statusLine = tr("tech_tree_pack.converter.auto_done");
                statusColor = MET_COLOR;
            } else if (targetRpm < minRpm) {
                statusLine = tr("tech_tree_pack.converter.too_slow", minRpm);
                statusColor = TEXT_DIM;
            } else {
                statusLine = tr("tech_tree_pack.converter.progress",
                        autoPoints, manualPoints, researchCost);
                statusColor = OK_COLOR;
            }
        }
        graphics.drawCenteredString(font, font.plainSubstrByWidth(statusLine, w - 8),
                centerX, y + 40, statusColor);
    }

    private String targetTitle() {
        TechNode node = TechTreeLoader.load().node(targetNodeId);
        return node == null ? targetNodeId : node.title();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private record Pip(long startMillis) {
    }
}
