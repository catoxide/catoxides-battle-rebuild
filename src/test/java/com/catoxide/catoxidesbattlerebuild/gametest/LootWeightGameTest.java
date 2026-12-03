package com.catoxide.catoxidesbattlerebuild.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Optional;

/**
 * 掉落表 weight 回归：
 * 0) 扫全包 loot_table：weight / quality 必须是 >=1 的整数（1.21.1 的 Codec.INT 会把小数
 *    静默截断成 0，weight=0 的条目永远抽不到——2026-12-02 的附魔书不掉就是这个原因）；
 * 1) weight 写小数 → 条目永远抽不到；
 * 2) weight 等比放大成整数后比例恢复；
 * 3) 直接读 sagittarius-pack 里真实的 book pool / blueprint/t3，替换掉不可用物品后原样 roll。
 */
@GameTestHolder("catoxidesbattlerebuild")
public class LootWeightGameTest {

    @GameTest(timeoutTicks = 600)
    public void lootWeightSemantics(GameTestHelper ctx) {
        ServerLevel level = ctx.getLevel();
        MinecraftServer server = level.getServer();
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                .create(LootContextParamSets.CHEST);

        // ---- 0. 全包扫描：不允许小数 weight ----
        var loot = server.getResourceManager().listResources("loot_table",
                id -> id.getNamespace().equals("sagittarius"));
        if (loot.isEmpty()) {
            ctx.fail("没有在数据包里找到 sagittarius 的 loot_table（内容包没挂上？）");
            return;
        }
        for (var entry : loot.entrySet()) {
            var bad = new ArrayList<String>();
            collectBadWeights(readJson(entry.getValue()), "pools", bad);
            if (!bad.isEmpty()) {
                ctx.fail(entry.getKey() + " 有非整数 weight: " + bad);
                return;
            }
        }

        // ---- 1. 原始写法：empty 1 / book 0.25 ----
        JsonObject frac = parse("""
                {"type":"minecraft:chest","pools":[{"rolls":1,"entries":[
                  {"type":"minecraft:empty"},
                  {"type":"minecraft:item","name":"minecraft:book","weight":0.25}]}]}
                """);
        int fracHits = countNonEmpty(ops, frac, params, 2000);

        // ---- 2. 等比放大：empty 4 / book 1 ----
        JsonObject ints = parse("""
                {"type":"minecraft:chest","pools":[{"rolls":1,"entries":[
                  {"type":"minecraft:empty","weight":4},
                  {"type":"minecraft:item","name":"minecraft:book","weight":1}]}]}
                """);
        int intHits = countNonEmpty(ops, ints, params, 2000);

        // ---- 3. 真实 t3_loot 的书池（物品替换成 book、去掉函数）----
        JsonObject t3 = readPackJson(server, "loot_table/material/t3_loot.json");
        JsonObject bookPool = lastPool(t3);
        paperize(bookPool, "minecraft:book");
        int realBookHits = countNonEmpty(ops, wrap(bookPool), params, 2000);

        // ---- 4. 真实 blueprint/t3（券，物品替换成 paper）----
        JsonObject bp = readPackJson(server, "loot_table/blueprint/t3.json");
        paperize(bp, "minecraft:paper");
        int couponHits = countNonEmpty(ops, bp, params, 20000);

        System.out.println("[LootWeightGameTest] scanned=" + loot.size()
                + " fractional(0.25)=" + fracHits
                + " integer(4:1)=" + intHits
                + " realBookPool=" + realBookHits
                + " realCouponT3=" + couponHits);

        if (fracHits != 0) {
            ctx.fail("小数 weight 0.25 竟然掉落了 " + fracHits + " 次（应为 0）");
            return;
        }
        if (intHits < 300 || intHits > 500) {
            ctx.fail("整数 4:1 应约 20%（2000 次里 400 次），实际 " + intHits);
            return;
        }
        if (realBookHits < 300 || realBookHits > 500) {
            ctx.fail("真实 t3_loot 书池应约 20.2%%（2000 次里 ~404 次），实际 " + realBookHits);
            return;
        }
        if (couponHits < 550 || couponHits > 1050) {
            ctx.fail("真实 blueprint/t3 券率应约 3.9%%（20000 次里 ~780 次），实际 " + couponHits);
            return;
        }
        ctx.succeed();
    }

    /**
     * endrem 覆盖探针：确认 contentpack/sagittarius 里的 data/endrem/* 盖过了 mod 自带的同名表。
     * 没装 endrem 时只打印资源提供者，不做断言。
     */
    @GameTest(timeoutTicks = 100)
    public void endremLootOverrideWins(GameTestHelper ctx) {
        var server = ctx.getLevel().getServer();
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                "endrem", "loot_table/minecraft/chests/desert_pyramid.json");
        var res = server.getResourceManager().getResource(id);
        if (res.isEmpty()) {
            ctx.fail("找不到 endrem 掉落表资源 " + id);
            return;
        }
        String provider = res.get().source().packId();
        boolean loaded = net.neoforged.fml.ModList.get().isLoaded("endrem");
        System.out.println("[endremProbe] modLoaded=" + loaded + " provider=" + provider);
        if (loaded && !provider.contains("sagittarius")) {
            ctx.fail("endrem 掉落表由 " + provider + " 提供，sagittarius 覆盖没有生效");
            return;
        }
        ctx.succeed();
    }

    private static JsonObject parse(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static JsonObject readPackJson(MinecraftServer server, String path) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("sagittarius", path);
        Optional<Resource> res = server.getResourceManager().getResource(id);
        if (res.isEmpty()) {
            throw new IllegalStateException("找不到内容包资源 " + id);
        }
        return readJson(res.get());
    }

    private static JsonObject readJson(Resource res) {
        try (var in = res.open(); var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (Exception e) {
            throw new IllegalStateException("读取掉落表失败: " + e, e);
        }
    }

    /** weight / quality 必须是 >=1 的整数；小数会被 Codec.INT 截断成 0。 */
    private static void collectBadWeights(JsonElement el, String path, ArrayList<String> bad) {
        if (el.isJsonObject()) {
            for (var e : el.getAsJsonObject().entrySet()) {
                String key = e.getKey();
                String childPath = path + "." + key;
                JsonElement v = e.getValue();
                if (("weight".equals(key) || "quality".equals(key)) && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
                    double d = v.getAsDouble();
                    if (d != Math.rint(d) || d < 1) {
                        bad.add(childPath + "=" + v.getAsString());
                    }
                } else {
                    collectBadWeights(v, childPath, bad);
                }
            }
        } else if (el.isJsonArray()) {
            JsonArray arr = el.getAsJsonArray();
            for (int i = 0; i < arr.size(); i++) {
                collectBadWeights(arr.get(i), path + "[" + i + "]", bad);
            }
        }
    }

    private static JsonObject lastPool(JsonObject table) {
        JsonArray pools = table.getAsJsonArray("pools");
        return pools.get(pools.size() - 1).getAsJsonObject();
    }

    private static JsonObject wrap(JsonObject pool) {
        JsonObject out = new JsonObject();
        out.addProperty("type", "minecraft:chest");
        JsonArray pools = new JsonArray();
        pools.add(pool);
        out.add("pools", pools);
        return out;
    }

    /** 把所有 item 的 name 换成可控物品，并删掉全部 functions（避免依赖未安装的 mod）。 */
    private static void paperize(JsonElement el, String itemId) {
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            if (o.has("type") && "minecraft:item".equals(o.get("type").getAsString())) {
                o.addProperty("name", itemId);
            }
            for (JsonElement child : new ArrayList<>(o.asMap().values())) {
                paperize(child, itemId);
            }
            o.remove("functions");
        } else if (el.isJsonArray()) {
            for (JsonElement child : el.getAsJsonArray()) {
                paperize(child, itemId);
            }
        }
    }

    private static int countNonEmpty(RegistryOps<JsonElement> ops, JsonObject json, LootParams params, int rolls) {
        LootTable table = LootTable.DIRECT_CODEC.parse(ops, json).getOrThrow();
        int hits = 0;
        for (int i = 0; i < rolls; i++) {
            for (ItemStack stack : table.getRandomItems(params)) {
                if (!stack.isEmpty()) {
                    hits++;
                    break;
                }
            }
        }
        return hits;
    }
}
