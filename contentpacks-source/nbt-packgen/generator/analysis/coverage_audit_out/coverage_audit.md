# nbt-packgen 整合统计（coverage_audit）

- 生成时间：2026-12-16T23:54:39
- 实例 mods：`D:\喵喵\PCL\.minecraft\versions\20261214\mods`（92 jar）
- 内容包：`D:\Software\MC develop pack\Neoforge\_worktrees\wt-ee7ff8\contentpacks-source\nbt-packgen`
- 运行时证据：D:\Software\MC develop pack\MCDevBridge-1.21.1\tmp\devrun-neoforge-20261214-nbtpackgen-20261216-174552\client.out

## 摘要

| 指标 | 数值 |
|---|---|
| 实例结构模板 / 包内结构模板 | 5828 / 5826 |
| A1 该改没改（缺失） | 2（已知不可解析 2 + 意外 0） |
| A2 sanitizer 清理表 | 66（nbt-packgen 43 / sagittarius 23） |
| A2 mod 自带表解析失败 | 7 |
| A3 箱子引用未改写 | 1817 |
| B 残留命名空间 / 残留文件 | 0 / 0 |

## A. 应该被修改而没有

### A1 结构模板未被包覆盖（2）

**已知不可解析（extract 记录在案，属预期跳过）**：2
- `jvs:structure/stonehenge.nbt`（源 jar：`jvs-neoforge-1.21.1-0.2.2.jar`）
- `jvs:structure/villager_balloon.nbt`（源 jar：`jvs-neoforge-1.21.1-0.2.2.jar`）

### A2 掉落表物品 error（运行时证据）

宿主 `LootTableItemSanitizer`（MC 解析前清洗）清理表 **66** 张：`nbt-packgen` 43、`sagittarius` 23

| 包 | 表 | 缺失物品数 | 预览（截断 6 项） |
|---|---|---|---|
| nbt-packgen | `lootcombo:blueprint/bolt/t1` | 11 | `kubejs:pin_12g_blueprint`, `kubejs:auto_545x39_blueprint`, `kubejs:auto_45_blueprint`, `kubejs:auto_9mm_blueprint`, `kubejs:auto_762x39_blueprint`, `kubejs:auto_556x45_blueprint` +(5) |
| sagittarius | `sagittarius:blueprint/bolt/t1` | 11 | `kubejs:pin_12g_blueprint`, `kubejs:auto_545x39_blueprint`, `kubejs:auto_45_blueprint`, `kubejs:auto_9mm_blueprint`, `kubejs:auto_762x39_blueprint`, `kubejs:auto_556x45_blueprint` +(5) |
| nbt-packgen | `lootcombo:blueprint/bolt/t2` | 5 | `kubejs:auto_45_precise_blueprint`, `kubejs:sa_12g_blueprint`, `kubejs:auto_58x42_precise_blueprint`, `kubejs:auto_9mm_precise_blueprint`, `kubejs:pistol_bolt_precise_blueprint` |
| sagittarius | `sagittarius:blueprint/bolt/t2` | 5 | `kubejs:auto_45_precise_blueprint`, `kubejs:sa_12g_blueprint`, `kubejs:auto_58x42_precise_blueprint`, `kubejs:auto_9mm_precise_blueprint`, `kubejs:pistol_bolt_precise_blueprint` |
| nbt-packgen | `lootcombo:blueprint/bolt/t3` | 7 | `kubejs:pin_40mm_blueprint`, `kubejs:auto_308_blueprint`, `kubejs:auto_545x39_precise_blueprint`, `kubejs:auto_9mm_adv_blueprint`, `kubejs:auto_762x39_precise_blueprint`, `kubejs:auto_556x45_precise_blueprint` +(1) |
| sagittarius | `sagittarius:blueprint/bolt/t3` | 7 | `kubejs:pin_40mm_blueprint`, `kubejs:auto_308_blueprint`, `kubejs:auto_545x39_precise_blueprint`, `kubejs:auto_9mm_adv_blueprint`, `kubejs:auto_762x39_precise_blueprint`, `kubejs:auto_556x45_precise_blueprint` +(1) |
| nbt-packgen | `lootcombo:blueprint/bolt/t4` | 4 | `kubejs:auto_12g_blueprint`, `kubejs:auto_57x28_precise_blueprint`, `kubejs:auto_308_precise_blueprint`, `kubejs:bolt_338_blueprint` |
| sagittarius | `sagittarius:blueprint/bolt/t4` | 4 | `kubejs:auto_12g_blueprint`, `kubejs:auto_57x28_precise_blueprint`, `kubejs:auto_308_precise_blueprint`, `kubejs:bolt_338_blueprint` |
| nbt-packgen | `lootcombo:blueprint/bolt/t5` | 12 | `kubejs:rpg7_trigger_blueprint`, `kubejs:revolver_308_blueprint`, `kubejs:auto_58x42_adv_blueprint`, `kubejs:auto_68x51_adv_blueprint`, `kubejs:auto_57x28_adv_blueprint`, `kubejs:auto_308_adv_blueprint` +(6) |
| sagittarius | `sagittarius:blueprint/bolt/t5` | 12 | `kubejs:rpg7_trigger_blueprint`, `kubejs:revolver_308_blueprint`, `kubejs:auto_58x42_adv_blueprint`, `kubejs:auto_68x51_adv_blueprint`, `kubejs:auto_57x28_adv_blueprint`, `kubejs:auto_308_adv_blueprint` +(6) |
| nbt-packgen | `lootcombo:blueprint/drill/t1` | 7 | `kubejs:barrel_12g_drill`, `kubejs:barrel_545mm_drill`, `kubejs:barrel_556mm_drill`, `kubejs:barrel_762mm_drill`, `kubejs:barrel_30_06_drill`, `kubejs:barrel_45_short_drill` +(1) |
| sagittarius | `sagittarius:blueprint/drill/t1` | 7 | `kubejs:barrel_12g_drill`, `kubejs:barrel_545mm_drill`, `kubejs:barrel_556mm_drill`, `kubejs:barrel_762mm_drill`, `kubejs:barrel_30_06_drill`, `kubejs:barrel_45_short_drill` +(1) |
| nbt-packgen | `lootcombo:blueprint/drill/t2` | 3 | `kubejs:barrel_45_long_drill`, `kubejs:barrel_58mm_drill`, `kubejs:barrel_9mm_long_drill` |
| sagittarius | `sagittarius:blueprint/drill/t2` | 3 | `kubejs:barrel_45_long_drill`, `kubejs:barrel_58mm_drill`, `kubejs:barrel_9mm_long_drill` |
| nbt-packgen | `lootcombo:blueprint/drill/t3` | 3 | `kubejs:barrel_40mm_drill`, `kubejs:barrel_12g_hp_drill`, `kubejs:barrel_50_short_drill` |
| sagittarius | `sagittarius:blueprint/drill/t3` | 3 | `kubejs:barrel_40mm_drill`, `kubejs:barrel_12g_hp_drill`, `kubejs:barrel_50_short_drill` |
| nbt-packgen | `lootcombo:blueprint/drill/t4` | 6 | `kubejs:barrel_357mag_drill`, `kubejs:barrel_57mm_short_drill`, `kubejs:barrel_545mm_hp_drill`, `kubejs:barrel_556mm_hp_drill`, `kubejs:barrel_762mm_hp_drill`, `kubejs:barrel_338_precise_drill` |
| sagittarius | `sagittarius:blueprint/drill/t4` | 6 | `kubejs:barrel_357mag_drill`, `kubejs:barrel_57mm_short_drill`, `kubejs:barrel_545mm_hp_drill`, `kubejs:barrel_556mm_hp_drill`, `kubejs:barrel_762mm_hp_drill`, `kubejs:barrel_338_precise_drill` |
| nbt-packgen | `lootcombo:blueprint/drill/t5` | 5 | `kubejs:barrel_rpg7_drill`, `kubejs:barrel_68mm_hp_drill`, `kubejs:barrel_58mm_hp_drill`, `kubejs:barrel_57mm_long_drill`, `kubejs:barrel_50_long_drill` |
| sagittarius | `sagittarius:blueprint/drill/t5` | 5 | `kubejs:barrel_rpg7_drill`, `kubejs:barrel_68mm_hp_drill`, `kubejs:barrel_58mm_hp_drill`, `kubejs:barrel_57mm_long_drill`, `kubejs:barrel_50_long_drill` |
| nbt-packgen | `lootcombo:blueprint/frame/t1` | 11 | `kubejs:frame_aks74u_blueprint`, `kubejs:frame_marlin1895_blueprint`, `kubejs:frame_ak74_blueprint`, `kubejs:frame_springfield1873_blueprint`, `kubejs:frame_ump45_blueprint`, `kubejs:frame_sks_blueprint` +(5) |
| sagittarius | `sagittarius:blueprint/frame/t1` | 11 | `kubejs:frame_aks74u_blueprint`, `kubejs:frame_marlin1895_blueprint`, `kubejs:frame_ak74_blueprint`, `kubejs:frame_springfield1873_blueprint`, `kubejs:frame_ump45_blueprint`, `kubejs:frame_sks_blueprint` +(5) |
| nbt-packgen | `lootcombo:blueprint/frame/t2` | 12 | `kubejs:frame_ak103_blueprint`, `kubejs:frame_ak74m_blueprint`, `kubejs:frame_m1014_blueprint`, `kubejs:frame_g36_blueprint`, `kubejs:frame_spr15_blueprint`, `kubejs:frame_m870_blueprint` +(6) |
| sagittarius | `sagittarius:blueprint/frame/t2` | 12 | `kubejs:frame_ak103_blueprint`, `kubejs:frame_ak74m_blueprint`, `kubejs:frame_m1014_blueprint`, `kubejs:frame_g36_blueprint`, `kubejs:frame_spr15_blueprint`, `kubejs:frame_m870_blueprint` +(6) |
| nbt-packgen | `lootcombo:blueprint/frame/t3` | 13 | `kubejs:frame_mpx_blueprint`, `kubejs:frame_aug_a3_blueprint`, `kubejs:frame_ak105_blueprint`, `kubejs:frame_g28_blueprint`, `kubejs:frame_spas12_blueprint`, `kubejs:frame_fnevolys_blueprint` +(7) |
| sagittarius | `sagittarius:blueprint/frame/t3` | 13 | `kubejs:frame_mpx_blueprint`, `kubejs:frame_aug_a3_blueprint`, `kubejs:frame_ak105_blueprint`, `kubejs:frame_g28_blueprint`, `kubejs:frame_spas12_blueprint`, `kubejs:frame_fnevolys_blueprint` +(7) |
| nbt-packgen | `lootcombo:blueprint/frame/t4` | 13 | `kubejs:frame_ak12_blueprint`, `kubejs:frame_m60_blueprint`, `kubejs:frame_sa58_blueprint`, `kubejs:frame_m4_sopmod2_blueprint`, `kubejs:frame_m110_blueprint`, `kubejs:frame_sr25_blueprint` +(7) |
| sagittarius | `sagittarius:blueprint/frame/t4` | 13 | `kubejs:frame_ak12_blueprint`, `kubejs:frame_m60_blueprint`, `kubejs:frame_sa58_blueprint`, `kubejs:frame_m4_sopmod2_blueprint`, `kubejs:frame_m110_blueprint`, `kubejs:frame_sr25_blueprint` +(7) |
| nbt-packgen | `lootcombo:blueprint/frame/t5` | 12 | `kubejs:frame_mk47_blueprint`, `kubejs:frame_mgl_blueprint`, `kubejs:frame_m7_blueprint`, `kubejs:frame_am17_blueprint`, `kubejs:frame_mk18_blueprint`, `kubejs:frame_ar57_blueprint` +(6) |
| sagittarius | `sagittarius:blueprint/frame/t5` | 12 | `kubejs:frame_mk47_blueprint`, `kubejs:frame_mgl_blueprint`, `kubejs:frame_m7_blueprint`, `kubejs:frame_am17_blueprint`, `kubejs:frame_mk18_blueprint`, `kubejs:frame_ar57_blueprint` +(6) |
| nbt-packgen | `lootcombo:blueprint/mold/t1` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| sagittarius | `sagittarius:blueprint/mold/t1` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| nbt-packgen | `lootcombo:blueprint/mold/t2` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| sagittarius | `sagittarius:blueprint/mold/t2` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| nbt-packgen | `lootcombo:blueprint/mold/t3` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| sagittarius | `sagittarius:blueprint/mold/t3` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| nbt-packgen | `lootcombo:blueprint/mold/t4` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| sagittarius | `sagittarius:blueprint/mold/t4` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| nbt-packgen | `lootcombo:blueprint/mold/t5` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| sagittarius | `sagittarius:blueprint/mold/t5` | 16 | `kubejs:press_mold_rpg_rocket`, `kubejs:press_mold_9mm`, `kubejs:press_mold_762x39`, `kubejs:press_mold_68x51fury`, `kubejs:press_mold_58x42`, `kubejs:press_mold_57x28` +(10) |
| nbt-packgen | `lootcombo:standard/template` | 1 | `kubejs:press_mold_blank` |
| nbt-packgen | `lootcombo:theme/end` | 5 | `ends_delight:purpur_knife`, `ends_delight:end_stone_knife`, `ends_delight:dried_chorus_flower`, `ends_delight:dragon_tooth`, `ends_delight:dragon_leg` |
| sagittarius | `sagittarius:theme/end` | 5 | `ends_delight:purpur_knife`, `ends_delight:end_stone_knife`, `ends_delight:dried_chorus_flower`, `ends_delight:dragon_tooth`, `ends_delight:dragon_leg` |
| nbt-packgen | `lootcombo:theme/nether` | 1 | `casualnessdelight:capsicum_seeds` |
| sagittarius | `sagittarius:theme/nether` | 1 | `casualnessdelight:capsicum_seeds` |
| nbt-packgen | `lootcombo:theme/sea` | 2 | `upgrade_aquatic:thrasher_tooth`, `upgrade_aquatic:disc_fragment_atlantis` |
| sagittarius | `sagittarius:theme/sea` | 2 | `upgrade_aquatic:thrasher_tooth`, `upgrade_aquatic:disc_fragment_atlantis` |
| nbt-packgen | `lootcombo:unique/cold_t3` | 8 | `kubejs:unrepaired_icewhisper`, `kubejs:unrepaired_frostfall`, `kubejs:unrepaired_soulpyre`, `kubejs:unrepaired_soulrender`, `kubejs:unrepaired_soulstealer`, `kubejs:unrepaired_soulkeeper` +(2) |
| nbt-packgen | `lootcombo:unique/cold_t4` | 8 | `kubejs:unrepaired_icewhisper`, `kubejs:unrepaired_frostfall`, `kubejs:unrepaired_soulpyre`, `kubejs:unrepaired_soulrender`, `kubejs:unrepaired_soulstealer`, `kubejs:unrepaired_soulkeeper` +(2) |
| nbt-packgen | `lootcombo:unique/cold_t5` | 8 | `kubejs:unrepaired_icewhisper`, `kubejs:unrepaired_frostfall`, `kubejs:unrepaired_soulpyre`, `kubejs:unrepaired_soulrender`, `kubejs:unrepaired_soulstealer`, `kubejs:unrepaired_soulkeeper` +(2) |
| nbt-packgen | `lootcombo:unique/end_t3` | 2 | `kubejs:unrepaired_caelestis`, `kubejs:unrepaired_stars_edge` |
| nbt-packgen | `lootcombo:unique/end_t4` | 2 | `kubejs:unrepaired_caelestis`, `kubejs:unrepaired_stars_edge` |
| nbt-packgen | `lootcombo:unique/end_t5` | 2 | `kubejs:unrepaired_caelestis`, `kubejs:unrepaired_stars_edge` |
| nbt-packgen | `lootcombo:unique/nether_t3` | 6 | `kubejs:unrepaired_flamewind`, `kubejs:unrepaired_emberlash`, `kubejs:unrepaired_molten_edge`, `kubejs:unrepaired_hearthflame`, `kubejs:unrepaired_emberblade`, `kubejs:unrepaired_brimstone_claymore` |
| nbt-packgen | `lootcombo:unique/nether_t4` | 6 | `kubejs:unrepaired_flamewind`, `kubejs:unrepaired_emberlash`, `kubejs:unrepaired_molten_edge`, `kubejs:unrepaired_hearthflame`, `kubejs:unrepaired_emberblade`, `kubejs:unrepaired_brimstone_claymore` |
| nbt-packgen | `lootcombo:unique/nether_t5` | 6 | `kubejs:unrepaired_flamewind`, `kubejs:unrepaired_emberlash`, `kubejs:unrepaired_molten_edge`, `kubejs:unrepaired_hearthflame`, `kubejs:unrepaired_emberblade`, `kubejs:unrepaired_brimstone_claymore` |
| nbt-packgen | `lootcombo:unique/normal_t3` | 8 | `kubejs:unrepaired_sword_on_a_stick`, `kubejs:unrepaired_wickpiercer`, `kubejs:unrepaired_hiveheart`, `kubejs:unrepaired_waxweaver`, `kubejs:unrepaired_arcanethyst`, `kubejs:unrepaired_twisted_blade` +(2) |
| nbt-packgen | `lootcombo:unique/normal_t4` | 8 | `kubejs:unrepaired_sword_on_a_stick`, `kubejs:unrepaired_wickpiercer`, `kubejs:unrepaired_hiveheart`, `kubejs:unrepaired_waxweaver`, `kubejs:unrepaired_arcanethyst`, `kubejs:unrepaired_twisted_blade` +(2) |
| nbt-packgen | `lootcombo:unique/normal_t5` | 8 | `kubejs:unrepaired_sword_on_a_stick`, `kubejs:unrepaired_wickpiercer`, `kubejs:unrepaired_hiveheart`, `kubejs:unrepaired_waxweaver`, `kubejs:unrepaired_arcanethyst`, `kubejs:unrepaired_twisted_blade` +(2) |
| nbt-packgen | `lootcombo:unique/sand_t3` | 5 | `kubejs:unrepaired_enigma`, `kubejs:unrepaired_ribboncleaver`, `kubejs:unrepaired_tempest`, `kubejs:unrepaired_whisperwind`, `kubejs:unrepaired_shadowsting` |
| nbt-packgen | `lootcombo:unique/sand_t4` | 5 | `kubejs:unrepaired_enigma`, `kubejs:unrepaired_ribboncleaver`, `kubejs:unrepaired_tempest`, `kubejs:unrepaired_whisperwind`, `kubejs:unrepaired_shadowsting` |
| nbt-packgen | `lootcombo:unique/sand_t5` | 5 | `kubejs:unrepaired_enigma`, `kubejs:unrepaired_ribboncleaver`, `kubejs:unrepaired_tempest`, `kubejs:unrepaired_whisperwind`, `kubejs:unrepaired_shadowsting` |
| nbt-packgen | `lootcombo:unique/sea_t3` | 5 | `kubejs:unrepaired_chompolotl`, `kubejs:unrepaired_mjolnir`, `kubejs:unrepaired_livyatan`, `kubejs:unrepaired_stormbringer`, `kubejs:unrepaired_storms_edge` |
| nbt-packgen | `lootcombo:unique/sea_t4` | 5 | `kubejs:unrepaired_chompolotl`, `kubejs:unrepaired_mjolnir`, `kubejs:unrepaired_livyatan`, `kubejs:unrepaired_stormbringer`, `kubejs:unrepaired_storms_edge` |
| nbt-packgen | `lootcombo:unique/sea_t5` | 5 | `kubejs:unrepaired_chompolotl`, `kubejs:unrepaired_mjolnir`, `kubejs:unrepaired_livyatan`, `kubejs:unrepaired_stormbringer`, `kubejs:unrepaired_storms_edge` |
| nbt-packgen | `lootcombo:unique/t6` | 34 | `kubejs:unrepaired_chompolotl`, `kubejs:unrepaired_mjolnir`, `kubejs:unrepaired_livyatan`, `kubejs:unrepaired_stormbringer`, `kubejs:unrepaired_storms_edge`, `kubejs:unrepaired_enigma` +(28) |

**mod 自带表解析失败（sanitizer 不覆盖，整表被 MC 丢弃）：7**
- `idas:chests/enchantingtower/enchantingtower_basic_ars`：缺物品 `ars_nouveau:magebloom_fiber`
- `hollowmarch:entities/reaver`：缺物品 无；条件类型失败 `minecraft:random_chance_with_looting`
- `idas:chests/archmages_tower/archmages_tower_treasure`：缺物品 `ars_nouveau:abjuration_essence`、`ars_nouveau:air_essence`、`ars_nouveau:apprentice_spell_book`、`ars_nouveau:conjuration_essence`、`ars_nouveau:dominion_wand`、`ars_nouveau:dowsing_rod`、`ars_nouveau:earth_essence`、`ars_nouveau:fire_essence`、`ars_nouveau:manipulation_essence`、`ars_nouveau:mundane_belt`、`ars_nouveau:ritual_animal_summon`、`ars_nouveau:ritual_awakening`、`ars_nouveau:ritual_binding`、`ars_nouveau:ritual_burrowing`、`ars_nouveau:ritual_challenge`、`ars_nouveau:ritual_cloudshaping`、`ars_nouveau:ritual_conjure_island_desert`、`ars_nouveau:ritual_conjure_island_plains`、`ars_nouveau:ritual_containment`、`ars_nouveau:ritual_disintegration`、`ars_nouveau:ritual_fertility`、`ars_nouveau:ritual_flight`、`ars_nouveau:ritual_flowering`、`ars_nouveau:ritual_forestation`、`ars_nouveau:ritual_gravity`、`ars_nouveau:ritual_harvest`、`ars_nouveau:ritual_moonfall`、`ars_nouveau:ritual_overgrowth`、`ars_nouveau:ritual_restoration`、`ars_nouveau:ritual_sanctuary`、`ars_nouveau:ritual_scrying`、`ars_nouveau:ritual_sunrise`、`ars_nouveau:shapers_focus`、`ars_nouveau:sorcerer_boots`、`ars_nouveau:sorcerer_hood`、`ars_nouveau:sorcerer_leggings`、`ars_nouveau:sorcerer_robes`、`ars_nouveau:source_berry_pie`、`ars_nouveau:source_berry_roll`、`ars_nouveau:source_gem`、`ars_nouveau:spell_bow`、`ars_nouveau:summon_focus`、`ars_nouveau:water_essence`
- `idas:chests/archmages_tower/archmages_tower_library`：缺物品 `ars_nouveau:blank_parchment`、`ars_nouveau:novice_spell_book`、`ars_nouveau:ritual_animal_summon`、`ars_nouveau:ritual_awakening`、`ars_nouveau:ritual_binding`、`ars_nouveau:ritual_burrowing`、`ars_nouveau:ritual_challenge`、`ars_nouveau:ritual_cloudshaping`、`ars_nouveau:ritual_conjure_island_desert`、`ars_nouveau:ritual_conjure_island_plains`、`ars_nouveau:ritual_containment`、`ars_nouveau:ritual_disintegration`、`ars_nouveau:ritual_fertility`、`ars_nouveau:ritual_flight`、`ars_nouveau:ritual_flowering`、`ars_nouveau:ritual_forestation`、`ars_nouveau:ritual_gravity`、`ars_nouveau:ritual_harvest`、`ars_nouveau:ritual_moonfall`、`ars_nouveau:ritual_overgrowth`、`ars_nouveau:ritual_restoration`、`ars_nouveau:ritual_sanctuary`、`ars_nouveau:ritual_scrying`、`ars_nouveau:ritual_sunrise`、`ars_nouveau:worn_notebook`
- `idas:chests/enchantingtower/enchantingtower_top_ars`：缺物品 `ars_nouveau:scryer_scroll`、`ars_nouveau:source_gem`
- `idas:chests/archmages_tower/archmages_tower`：缺物品 `ars_nouveau:experience_gem`、`ars_nouveau:magebloom_fiber`、`ars_nouveau:purple_archwood_log`、`ars_nouveau:source_berry_pie`、`ars_nouveau:wilden_horn`、`ars_nouveau:wilden_spike`、`ars_nouveau:wilden_wing`
- `hollowmarch:entities/corsair`：缺物品 无；条件类型失败 `minecraft:random_chance_with_looting`

缺失物品去重（来自日志预览，**天然不全**）：178 个 —— `ars_nouveau:abjuration_essence`、`ars_nouveau:air_essence`、`ars_nouveau:apprentice_spell_book`、`ars_nouveau:blank_parchment`、`ars_nouveau:conjuration_essence`、`ars_nouveau:dominion_wand`、`ars_nouveau:dowsing_rod`、`ars_nouveau:earth_essence`、`ars_nouveau:experience_gem`、`ars_nouveau:fire_essence`、`ars_nouveau:magebloom_fiber`、`ars_nouveau:manipulation_essence`、`ars_nouveau:mundane_belt`、`ars_nouveau:novice_spell_book`、`ars_nouveau:purple_archwood_log`、`ars_nouveau:ritual_animal_summon`、`ars_nouveau:ritual_awakening`、`ars_nouveau:ritual_binding`、`ars_nouveau:ritual_burrowing`、`ars_nouveau:ritual_challenge`、`ars_nouveau:ritual_cloudshaping`、`ars_nouveau:ritual_conjure_island_desert`、`ars_nouveau:ritual_conjure_island_plains`、`ars_nouveau:ritual_containment`、`ars_nouveau:ritual_disintegration`、`ars_nouveau:ritual_fertility`、`ars_nouveau:ritual_flight`、`ars_nouveau:ritual_flowering`、`ars_nouveau:ritual_forestation`、`ars_nouveau:ritual_gravity`

### A3 箱子引用未改写

chests.json：tables 10561 / rewritten 8744 / **unmapped 1817** / files 1506

## B. 不应该被修改而被修改了

无残留：包内结构模板与实例 mods 一一对应。

## 口径备注

- 结构模板口径与 extract 阶段一致（`data/<ns>/structure(s)/**/*.nbt`、排除 `minecraft`、structures→structure）。
- 「物品是否存在」的权威 = 运行时 `BuiltInRegistries.ITEM`；离线无 registry oracle，A2 以 sanitizer 自己的 ERROR 日志（client.out）为证据。
- 坏 jar（跳过）：无
