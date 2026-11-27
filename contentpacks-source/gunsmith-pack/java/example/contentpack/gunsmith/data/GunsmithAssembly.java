package example.contentpack.gunsmith.data;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 部件组合表：枪身 + 枪管 + 枪机 三个物品决定成品是哪把枪（不是反过来按枪查部件）。
 *
 * <p>对应 {@code gunsmith/assemblies.json}。同一三元组可能对应多把枪（同平台不同型号，
 * 如 M16 系的 m16a3 / m16a1），界面让玩家选；表里列了但当前环境没装的枪由运行时的
 * TaCZ 枪索引过滤掉，这里不处理。
 */
public final class GunsmithAssembly {

    public record Triplet(ResourceLocation frame, ResourceLocation barrel, ResourceLocation bolt) {
    }

    private static final GunsmithAssembly EMPTY = new GunsmithAssembly(Map.of());

    private final Map<Triplet, List<ResourceLocation>> table;
    private final Map<ResourceLocation, Triplet> owners;
    private final Set<ResourceLocation> frames;
    private final Set<ResourceLocation> barrels;
    private final Set<ResourceLocation> bolts;

    GunsmithAssembly(Map<Triplet, List<ResourceLocation>> table) {
        this.table = Map.copyOf(table);
        Map<ResourceLocation, Triplet> byGun = new HashMap<>();
        table.forEach((triplet, guns) -> guns.forEach(gun -> byGun.put(gun, triplet)));
        this.owners = Map.copyOf(byGun);
        this.frames = Set.copyOf(table.keySet().stream().map(Triplet::frame).toList());
        this.barrels = Set.copyOf(table.keySet().stream().map(Triplet::barrel).toList());
        this.bolts = Set.copyOf(table.keySet().stream().map(Triplet::bolt).toList());
    }

    static GunsmithAssembly empty() {
        return EMPTY;
    }

    public int tripletCount() {
        return table.size();
    }

    public int gunCount() {
        return table.values().stream().mapToInt(List::size).sum();
    }

    public boolean isFrame(@Nullable ResourceLocation itemId) {
        return itemId != null && frames.contains(itemId);
    }

    public boolean isBarrel(@Nullable ResourceLocation itemId) {
        return itemId != null && barrels.contains(itemId);
    }

    public boolean isBolt(@Nullable ResourceLocation itemId) {
        return itemId != null && bolts.contains(itemId);
    }

    /** 三个部件齐全时返回成品候选（可能多于一把）；缺件或没有组合返回空表。 */
    public List<ResourceLocation> candidates(@Nullable ResourceLocation frame,
                                             @Nullable ResourceLocation barrel,
                                             @Nullable ResourceLocation bolt) {
        if (frame == null || barrel == null || bolt == null) {
            return List.of();
        }
        return table.getOrDefault(new Triplet(frame, barrel, bolt), List.of());
    }

    /** 全部三元组（只读）；界面拿它算「只差一件时能补什么 / 能出哪几把」。 */
    public Set<Triplet> triplets() {
        return table.keySet();
    }

    /** 指定三元组对应的枪（没登记返回空表）。 */
    public List<ResourceLocation> guns(Triplet triplet) {
        return table.getOrDefault(triplet, List.of());
    }

    /** 某把枪由哪三件组成；表里没有这把枪就返回空（没有部件来源，不能拆也不能换件）。 */
    public Optional<Triplet> tripletOf(ResourceLocation gunId) {
        return Optional.ofNullable(owners.get(gunId));
    }
}
