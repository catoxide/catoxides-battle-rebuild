# 标定表与 1214 新包结构对齐（2026-12-16）

- 新包结构（`data/*/structure/**.nbt`）：**5826** 个 NBT，**761** 个建筑组。
- 旧 20260714 包：5805 个 NBT，624 个建筑组（来自 20260714/temp/packgen-out-20261215）；新/旧 NBT 差：新增 680（全是 9 个新命名空间），移除 659。
- 建筑评级：已标定 588 行；新增建筑组 173 个「尚未标定」（tier 留空）；旧表不在新包的 36 个建筑组标「Deprecated」（保留原 tier）。
- 箱子稀有度：基础 3440 行保留并保留原值与状态；其中不在新包的 315 行改「Deprecated」（{'revampedvillages': 313, 'jvs': 2}）；补回旧表被删建筑的箱子/空行 61 行（均「Deprecated」）。总行数 3501，其中 Deprecated 376 行。

## 新增建筑组（尚未标定，按命名空间）

| 命名空间 | 数量 |
|---|---|
| catoxidesbattlerebuild | 9 |
| grim_kingdoms | 5 |
| hostile_skies | 6 |
| jvs | 41 |
| legendary_monsters | 72 |
| let_it_walk | 1 |
| revampedvillages | 9 |
| shellbound_for_airship | 19 |
| terralith | 11 |

## Deprecated 旧建筑组（不在 1214 新包）

| 命名空间 | 数量 |
|---|---|
| biomeswevegone | 10 |
| eternalnether | 3 |
| irisveil | 1 |
| joshie | 16 |
| ohthetreesyoullgrow | 1 |
| touhou_little_maid | 5 |

## 说明
- 建筑组粒度 = `data/<ns>/structure/<first>`（扁平文件取去扩展名文件名）；新命名空间在 v2 中按 NBT 结构 id 粒度（`ns:path`，去 `structure/` 前缀）列在箱子稀有度。
- 20260714 与 1214 的 NBT 级差异：新增 680 = revampedvillages 217 / terralith 173 / grim_kingdoms 142 / legendary_monsters 72 / jvs 41 / shellbound_for_airship 19 / catoxidesbattlerebuild 9 / hostile_skies 6 / let_it_walk 1；移除 659（biomeswevegone 576 / eternalnether 30 / joshie 30 / dungeons_arise_seven_seas 11 / ohthetreesyoullgrow 6 / touhou_little_maid 5 / irisveil 1）。
- 本脚本只改标定 Excel（`BUILDING_CALIBRATION_20261215_v2.xlsx`）；生成器的 `inputs/building_tier.csv` 未动（新建筑组 tier 待标定后再生效）。
