# loot 替换完成度报告（2026-12-15）

> 产物 = `temp/packgen-out-20261215.zip`（合成进 `override_datapack_packgen_20261215.zip` 的那份）。
> 口径：**结构层**替换 = 覆盖包里的结构 NBT 是否全部来自新链；**战利品层**替换 = 结构里箱子的
> `LootTable` 引用有多少改成了 `lootcombo:*`。这两层要分开看——用户问的「多少 NBT 没被替换」
> 在结构层是 0，缺口全部在战利品层的引用改写。

## 1. 总览

| 层 | 总数 | 已替换 | 未替换 | 完成度 |
|---|---|---|---|---|
| 结构 NBT（文件） | 5805 | 5805（全部来自新链） | 0 | 100% |
| 箱子 LootTable 引用 | 8340 | 7818 | 522 | 93.7% |
| 原表（去重） | 625 | 574 已定档 | 51 | 91.8% |

## 2. 文件级（字节扫描，5805 个结构文件）

- 不含任何容器 LootTable 引用的文件：3998（纯建筑/装饰/试炼笼等，无箱子可换）
- 有引用且**全部**改成 lootcombo 或混合的文件：1445
- 有引用但**一处都没改**（全留在原表）的文件：362
  - 按命名空间：{'nova_structures': 260, 'cataclysm': 37, 'mes': 35, 'dungeons_arise': 10, 'idas': 7, 'joshie': 7, 'farmers_structures': 2, 'iceandfire': 2, 'integrated_stronghold': 2}

### ⚠ 260 个 nova 文件不是「映射漏了」，是**容器类型没被识别**

抽样解析证实：这 260 个文件里带 LootTable 的方块实体全是 `minecraft:decorated_pot`
（聊天里说的「nova 往罐子里面塞奖池」，表如 `nova_structures:pots/lone_citadel/c_pot`）。
chests 阶段的容器判定只认 id 含 `chest`/`barrel`/`shulker_box` 的方块实体，
**decorated_pot 完全在检测范围之外**——这批罐子（约 2300+ 处引用）从来没被改写过，
v8.2 同样没改。把容器判定扩到 decorated_pot + 给 pot 表定档，完成度会再上一截；
但这超出 v8.2 基线行为、且 pot 表定档需要内容判断，**未擅自执行**，等你拍板。

（字节窗口法全量枚举异形容器 id 噪声太大不可靠；已确认的只有 decorated_pot。
Supplementaries 的 sack/flower_box/item_shelf 等在扫描里出现过，但未经解析证实，
不排除还有少数异形容器。）

## 3. 未替换的 51 张原表（v8.2 自己就没改写的，按引用数排序）

| 原表 | 引用数 | 出现命名空间 |
|---|---|---|
| `mes:mega_ship_barrel` | 114 | mes |
| `mes:mega_ship_barrel_empty` | 39 | mes |
| `mes:mega_ship_crate` | 36 | mes |
| `mes:end_rare` | 30 | mes |
| `cataclysm:chests/acropolis_treasure` | 24 | cataclysm |
| `cataclysm:chests/abandoned` | 23 | cataclysm |
| `mes:end_uncommon` | 20 | mes |
| `iceandfire:chest/mausoleum_chest` | 17 | iceandfire |
| `idas:chests/dread_citadel/dread_citadel` | 17 | idas |
| `mes:mega_ship_treasure` | 16 | mes |
| `cataclysm:chests/frosted_prison_treasure` | 15 | cataclysm |
| `cataclysm:chests/abandoned_treasure` | 13 | cataclysm |
| `cataclysm:chests/cursed_pyramid/cursed_pyramid` | 11 | cataclysm |
| `cataclysm:chests/desert_treasure` | 11 | cataclysm |
| `cataclysm:chests/ancient_factory/ancient_factory` | 10 | cataclysm |
| `joshie:trial_chamber_chest` | 10 | joshie |
| `cataclysm:chests/cursed_pyramid/cursed_pyramid_treasure` | 9 | cataclysm |
| `cataclysm:chests/burning_arena/burning_arena` | 8 | cataclysm |
| `cataclysm:chests/sunken_city/sunken_city_library` | 8 | cataclysm |
| `idas:chests/dread_citadel/dread_citadel_library` | 8 | idas |
| `minecraft:chests/village/village_desert_house` | 7 | cataclysm |
| `dungeons_arise:chests/pillager_palace_treasure` | 6 | dungeons_arise |
| `idas:chests/dread_citadel/dread_citadel_throne` | 6 | idas |
| `orion_structures:chests/greenwood_towers/greenwood_towers_barrels` | 6 | dungeons_arise |
| `farmersdelight:chests/fd_village_snowy_house` | 5 | farmers_structures |
| `joshie:ocean_temple` | 5 | joshie |
| `mes:end_common` | 5 | mes |
| `cataclysm:chests/cursed_pyramid/cursed_pyramid_tomb` | 4 | cataclysm |
| `mes:mega_ship_barrel_empty_rare` | 4 | mes |
| `cataclysm:chests/cursed_pyramid/cursed_pyramid_library` | 3 | cataclysm |
| `dungeons_arise:chests/mushroom_house/mushroom_house_normal` | 3 | dungeons_arise |
| `cataclysm:chests/amethyst_nest_chest` | 2 | cataclysm |
| `cataclysm:chests/soul_black_smith/soul_black_smith` | 2 | cataclysm |
| `dungeons_arise:chests/giant_mushroom/twin_giant_mushroom` | 2 | dungeons_arise |
| `dungeons_arise:chests/house_tower_treasure` | 2 | dungeons_arise |
| `dungeons_arise:chests/mushroom_village/mushroom_village_normal` | 2 | dungeons_arise |
| `joshie:colosseum_top` | 2 | joshie |
| `joshie:forge` | 2 | joshie |
| `joshie:house_3` | 2 | joshie |
| `minecraft:chests/village_desert_house` | 2 | cataclysm |
| `deeperdarker:chests/ancient_temple_basement` | 1 | farmers_structures |
| `dungeons_arise:chests/giant_mushroom/red_giant_mushroom` | 1 | dungeons_arise |
| `dungeons_arise:chests/pillager_palace_supply` | 1 | dungeons_arise |
| `dungeons_arise_seven_seas:chests/small_yacht/small_yacht_treasure` | 1 | dungeons_arise_seven_seas |
| `iceandfire:chest/graveyard` | 1 | iceandfire |
| `joshie:colosseum_middle` | 1 | joshie |
| `joshie:house_1` | 1 | joshie |
| `joshie:house_2` | 1 | joshie |
| `minecraft:chests/stronghold_library` | 1 | dungeons_arise |
| `minecraft:house_1` | 1 | idas |
| `orion_structures:chests/greenwood_towers/greenwood_towers_treasure` | 1 | dungeons_arise |

命名空间汇总（未映射引用数 / 未映射表数）：

- mes：264 处 / 8 张表
- cataclysm：152 处 / 14 张表
- idas：32 处 / 3 张表
- dungeons_arise：25 处 / 7 张表
- joshie：24 处 / 8 张表
- iceandfire：18 处 / 2 张表
- farmers_structures：6 处 / 0 张表
- dungeons_arise_seven_seas：1 处 / 1 张表

## 4. 相关但不同层的缺口

- 空笼（spawner 无实体定义）：208 个（{'ati_structures': 1, 'biomeswevegone': 2, 'hollowmarch': 3, 'mes': 1, 'mns': 192, 'nova_structures': 9}）——repair 只补 idas，其余 ns 无怪池来源，未处理。
- vault/试炼笼 eject：containers 阶段 100%% 覆盖（114 笼 / 73 宝库，validate 0 缺失）。
- validate 引用闭环：产物内 75 个唯一 loot 引用全部能在（v8.2 ∪ 自身包）里找到，0 缺失。

## 5. 要不要补齐那 51 张表

这 51 张表 v8.2 也没改写（当年手工映射的漏网），所以「保持原样」= 与 v8.2 行为一致。
要补的话：给每张表定 basic/loot/treasure 档位，填进映射文件重跑 `--only chests` 即可；
表名语义可参考（`*_treasure` → treasure；storage/wood/coal 类 → basic/loot，照 bootstrap 先例）。
