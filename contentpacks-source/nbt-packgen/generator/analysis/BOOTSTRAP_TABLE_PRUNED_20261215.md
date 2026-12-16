# bootstrap 映射表裁剪（按 20261214 实例）

> 原表：`configs/chest_map-bootstrap-20260714.json`（158 条 table_class / 12 个命名空间主题）
> 裁剪依据：20261214\mods 共 91 个 jar；命名空间存活 = 有 jar 含 `data/<ns>/` 条目。
> 裁剪后：157 条 / 10 个命名空间。

## 剔除的命名空间（mod 已不在 20261214）

| 命名空间 | 20260714 来源 jar | 20261214 状态 | 被剔条目数 |
|---|---|---|---|
| biomeswevegone | Oh-The-Biomes-Weve-Gone-NeoForge-2.6.0.jar | 不存在 | 0 |
| eternalnether | EternalNether-v21.1.3-1.21.1-NeoForge.jar | 不存在 | 1 |

## 存活的命名空间

| 命名空间 | 20261214 来源 jar | 主题 | 保留条目数 |
|---|---|---|---|
| ati_structures | ATi Structures V1.4.6.jar | normal | 21 |
| dungeons_arise | DungeonsArise-1.21.1-2.1.68-release.jar | end | 6 |
| dungeons_arise_seven_seas | DungeonsAriseSevenSeas-1.21.x-1.0.4-neoforge.jar | sea | 10 |
| hollowmarch | hollowmarch-1.3.0-mc1.21.1-neoforge.jar | normal | 74 |
| idas | idas-1.13.7+1.21.1-neoforge.jar | normal | 8 |
| illagerstructures | illagerstructures-neoforge-1.21.1-0.0.1.jar | sea | 2 |
| integrated_stronghold | integrated_stronghold-1.1.4+1.21.1-neoforge.jar | normal | 1 |
| minecraft | <vanilla> | normal | 24 |
| mns | MoogsNetherStructures-1.21-3.0.0.jar | nether | 3 |
| nova_structures | dungeons-and-taverns-v4.4.4.jar | sand | 6 |
| supplementaries | [锦致装饰] supplementaries-neoforge-1.21.1-3.6.8.jar, idas-1.13.7+1.21.1-neoforge.jar, legendarysurvivaloverhaul-1.21.1-2.4.5.jar | normal | 2 |

## 裁剪后的完整表（table → class）

| 原表 id | class |
|---|---|
| ati_structures:chests/aqua | basic |
| ati_structures:chests/archer_chest | basic |
| ati_structures:chests/archer_chest2 | basic |
| ati_structures:chests/armory | treasure |
| ati_structures:chests/coal_storage | loot |
| ati_structures:chests/construction | basic |
| ati_structures:chests/copper_storage | loot |
| ati_structures:chests/crafting | basic |
| ati_structures:chests/food_storage | basic |
| ati_structures:chests/gold_storage | loot |
| ati_structures:chests/ingredients | basic |
| ati_structures:chests/iron_storage | loot |
| ati_structures:chests/library | loot |
| ati_structures:chests/mechanism_storage | loot |
| ati_structures:chests/minerals | basic |
| ati_structures:chests/potion_storage | loot |
| ati_structures:chests/resources | basic |
| ati_structures:chests/slime | basic |
| ati_structures:chests/stone_storage | loot |
| ati_structures:chests/vegetation | basic |
| ati_structures:chests/wood_storage | basic |
| dungeons_arise:chests/abandoned_temple/abandoned_temple_entrance | basic |
| dungeons_arise:chests/abandoned_temple/abandoned_temple_map | loot |
| dungeons_arise:chests/abandoned_temple/abandoned_temple_top | treasure |
| dungeons_arise:chests/aviary/aviary_barrels | basic |
| dungeons_arise:chests/aviary/aviary_normal | loot |
| dungeons_arise:chests/aviary/aviary_treasure | treasure |
| dungeons_arise_seven_seas:chests/corsair_corvette/corsair_corvette_barrels | basic |
| dungeons_arise_seven_seas:chests/corsair_corvette/corsair_corvette_normal | loot |
| dungeons_arise_seven_seas:chests/corsair_corvette/corsair_corvette_treasure | treasure |
| dungeons_arise_seven_seas:chests/pirate_junk/pirate_junk_barrels | basic |
| dungeons_arise_seven_seas:chests/pirate_junk/pirate_junk_normal | loot |
| dungeons_arise_seven_seas:chests/pirate_junk/pirate_junk_supply | loot |
| dungeons_arise_seven_seas:chests/pirate_junk/pirate_junk_treasure | treasure |
| dungeons_arise_seven_seas:chests/small_yacht/small_yacht_barrels | basic |
| dungeons_arise_seven_seas:chests/small_yacht/small_yacht_normal | loot |
| dungeons_arise_seven_seas:chests/small_yacht/small_yacht_treasure | treasure |
| hollowmarch:chests/attic_cache | basic |
| hollowmarch:chests/attic_cache_t1 | treasure |
| hollowmarch:chests/attic_cache_t2 | loot |
| hollowmarch:chests/cloudbreaker_create_warehouse_tier_1 | loot |
| hollowmarch:chests/cloudbreaker_create_warehouse_tier_2 | loot |
| hollowmarch:chests/cloudbreaker_engineering | loot |
| hollowmarch:chests/cloudbreaker_fireworks | loot |
| hollowmarch:chests/cloudbreaker_sphere_buffed | loot |
| hollowmarch:chests/cursed_mansion_entry_hall | basic |
| hollowmarch:chests/cursed_mansion_prison | basic |
| hollowmarch:chests/cursed_mansion_rich_bedroom | treasure |
| hollowmarch:chests/cursed_mansion_tower_storage_t1 | treasure |
| hollowmarch:chests/cursed_mansion_tower_storage_t2 | basic |
| hollowmarch:chests/desert_market_balloon_cache | basic |
| hollowmarch:chests/desert_market_church_offerings | basic |
| hollowmarch:chests/desert_market_honey_farm_barrels | basic |
| hollowmarch:chests/desert_market_main_hall_t1 | treasure |
| hollowmarch:chests/desert_market_main_hall_t2 | loot |
| hollowmarch:chests/desert_market_military_storage | basic |
| hollowmarch:chests/desert_market_outer_wall_barrels | basic |
| hollowmarch:chests/desert_market_top_wardrobe | basic |
| hollowmarch:chests/desert_market_uniform_armory | basic |
| hollowmarch:chests/desert_market_villager_trader_goods | basic |
| hollowmarch:chests/desert_market_warehouse_supplies | basic |
| hollowmarch:chests/desert_market_water_tower_barrels | basic |
| hollowmarch:chests/desert_market_water_tower_barrels.json | basic |
| hollowmarch:chests/desert_obelisk | loot |
| hollowmarch:chests/expensive_cache | treasure |
| hollowmarch:chests/farmer_good | basic |
| hollowmarch:chests/jungle_obelisk | treasure |
| hollowmarch:chests/kitchen_cache_t1 | treasure |
| hollowmarch:chests/kitchen_cache_t2 | loot |
| hollowmarch:chests/kitchen_cache_t3 | basic |
| hollowmarch:chests/library_cache_t1 | loot |
| hollowmarch:chests/library_cache_t2 | loot |
| hollowmarch:chests/library_cache_t3 | basic |
| hollowmarch:chests/lighthouse_fish_storage_rich | treasure |
| hollowmarch:chests/lighthouse_outer_barrels_light | basic |
| hollowmarch:chests/lighthouse_storage_default | loot |
| hollowmarch:chests/living_room_pillager | basic |
| hollowmarch:chests/living_room_pillager.json | basic |
| hollowmarch:chests/living_room_pillager_t1 | treasure |
| hollowmarch:chests/living_room_pillager_t2 | loot |
| hollowmarch:chests/living_room_pillager_t2.json | loot |
| hollowmarch:chests/living_room_t1 | loot |
| hollowmarch:chests/living_room_t1.json | treasure |
| hollowmarch:chests/living_room_t1_jungle | loot |
| hollowmarch:chests/living_room_t1_jungle.json | treasure |
| hollowmarch:chests/living_room_t1_winter | treasure |
| hollowmarch:chests/living_room_t2 | loot |
| hollowmarch:chests/living_room_t2.json | loot |
| hollowmarch:chests/living_room_t2_jungle | basic |
| hollowmarch:chests/living_room_t2_jungle.json | loot |
| hollowmarch:chests/living_room_t2_winter | loot |
| hollowmarch:chests/living_room_t3 | basic |
| hollowmarch:chests/living_room_t3.json | basic |
| hollowmarch:chests/living_room_t3_jungle | basic |
| hollowmarch:chests/living_room_t3_jungle.json | basic |
| hollowmarch:chests/living_room_t3_winter | basic |
| hollowmarch:chests/oasis_in | loot |
| hollowmarch:chests/oasis_out | basic |
| hollowmarch:chests/phantom_nest_in | loot |
| hollowmarch:chests/phantom_nest_out | basic |
| hollowmarch:chests/pirate_captain_cache | basic |
| hollowmarch:chests/pirate_ship_cache | basic |
| hollowmarch:chests/pirate_ship_cache_t2 | loot |
| hollowmarch:chests/raid_camp | basic |
| hollowmarch:chests/sea_obelisk | loot |
| hollowmarch:chests/shell_house | basic |
| hollowmarch:chests/stone_spire | basic |
| hollowmarch:chests/stone_spire_upgraded | treasure |
| hollowmarch:chests/traveler_obelisk | loot |
| hollowmarch:chests/winter_igloo_wardrobe | basic |
| hollowmarch:chests/witch_herbalist_cache | basic |
| idas:chests/abandonedhouse/abandonedhouse | treasure |
| idas:chests/abandonedhouse/abandonedhouse_create | treasure |
| idas:chests/abandonedhouse/abandonedhouse_library | treasure |
| idas:chests/idasbasic | basic |
| idas:chests/idaslibrary | basic |
| idas:chests/minescreate | basic |
| idas:chests/redhorn_guild/redhorn_guild | loot |
| idas:chests/redhorn_guild/redhorn_guild_tools | basic |
| illagerstructures:chest/pirate_chest | loot |
| illagerstructures:chest/soldier_chest | loot |
| integrated_stronghold:chests/dining_hall | loot |
| minecraft:chests/abandoned_mineshaft | basic |
| minecraft:chests/ancient_city | treasure |
| minecraft:chests/bastion_bridge | basic |
| minecraft:chests/bastion_hoglin_stable | basic |
| minecraft:chests/bastion_treasure | treasure |
| minecraft:chests/buried_treasure | basic |
| minecraft:chests/desert_pyramid | basic |
| minecraft:chests/end_city_treasure | treasure |
| minecraft:chests/igloo_chest | basic |
| minecraft:chests/jungle_temple | basic |
| minecraft:chests/pillager_outpost | loot |
| minecraft:chests/ruined_portal | basic |
| minecraft:chests/shipwreck_supply | loot |
| minecraft:chests/shipwreck_treasure | basic |
| minecraft:chests/simple_dungeon | basic |
| minecraft:chests/spawn_bonus_chest | basic |
| minecraft:chests/stronghold_crossing | basic |
| minecraft:chests/underwater_ruin_big | basic |
| minecraft:chests/village/village_butcher | basic |
| minecraft:chests/village/village_cartographer | basic |
| minecraft:chests/village/village_plains_house | basic |
| minecraft:chests/village/village_toolsmith | basic |
| minecraft:chests/village/village_weaponsmith | basic |
| minecraft:chests/woodland_mansion | basic |
| mns:chests/houses | basic |
| mns:chests/treasure | loot |
| mns:chests/uncommon | loot |
| nova_structures:chests/badland_miner_outpost_forge | loot |
| nova_structures:chests/badland_miner_outpost_towers | loot |
| nova_structures:chests/dungeon_2 | loot |
| nova_structures:chests/illager_hideout_meat | loot |
| nova_structures:chests/water_supply | loot |
| nova_structures:chests/witch_villa/potion_brewing | loot |
| supplementaries:loot/galleon/chest | basic |
| supplementaries:loot/galleon/key | basic |
