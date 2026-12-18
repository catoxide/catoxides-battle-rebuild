# 踩坑清单（v7 → v8.2）

每条都对应一个机械检查或阶段实现，避免只留下口头经验。

## 生成链本身

| 坑 | 证据 | 本链如何处理 |
|---|---|---|
| 数据包 zip 里反斜杠路径 → 游戏按资源加载失败 | `datapack-history` 提交 `9856b894` | `package` 只用 `as_posix()` |
| 106 个结构 NBT 以 RAW 落盘 → 试炼刷怪笼消失 | 提交 `933465bf` | `repair` 对所有 NBT 强制 gzip；`validate` 检查 magic |
| 修改后复用空 `TAG_List`（type=0）→ append 静默失败 | [fill_empty_spawners.py:77](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/fill_empty_spawners.py#L77) | [nbtio.py](nbtgen/nbtio.py) 统一新建 `TAG_List(type=TAG_Compound)` |
| 一次性补丁脚本反复覆盖前一步 | `temp/` 里 194 个 `.py` | 收敛为 7 个幂等阶段，可单跑/续跑 |
| 部分 mod 的 NBT 缺 gzip 尾部 | 5805 中 182 个（2026-08-29 实测） | `nbtio.decode` 宽松解码；不改未修改文件 |

## tier

| 坑 | 证据 | 本链如何处理 |
|---|---|---|
| 旧 CSV 合并条目 `heavenly_challenger/conqueror/rider` 匹配不到 sibling | [质检报告_v7.16.md:55](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/质检报告_v7.16.md#L55) | `TierTable.match` 取最长命中，支持 `heavenly_rider` 这类 `_comp` 后缀 |
| 读 `orig_tier` 列导致“无评级”降 T0 | [质检报告_v7.16.md:62](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/质检报告_v7.16.md#L62) | 只读 `normalized_tier`（第 3 列） |
| 无评级建筑默认 T0 | 提交 `1737dc10` | 显式 `无评级` 仍按 T0；**未标定**（CSV 未命中/空白/非法）→ `None`，不替换 |
| CSV 未命中被静默当 T0 → 未标定结构箱子/宝库改成 t0，报告无记录 | 2026-12-17 用户发现 `grim_kingdoms:structure/forest/gnome_tall_tower` | `TierTable.match` 返回 None；containers/chests/arm 跳过、保留原表；`chests.json`/`chest_rewrites.json`/`containers.json` 记录未标定清单；validate 对未标定结构的原样空 eject/vault 只计数不判错 |
| 结构级键 `ns:structure/...` 沿用旧组件匹配 → 同目录结构全被误判 tier（`forest/camp1` 的 `forest` 组件命中所有 `forest/*`） | 2026-12-17：`grim_kingdoms:structure/forest/gnome_tall_tower` 被 camp1 的 T1 误命中 | `TierTable` 对带 `structure/` / `structures/` 前缀的键做**严格全路径匹配**（去掉前缀后比对），旧 588 组键保留原组件匹配；`export_tier_from_excel.py` 保留 Excel 的 `ns:structure/...` 写法 |

## 刷怪笼 / 宝库

| 坑 | 证据 | 本链如何处理 |
|---|---|---|
| 武装脚本只认 `minecraft:spawner`，漏 `trial_spawner` | [Bug4:71](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/Bug4_根因确认_方块实体被武装.md#L71) | `arm` 覆盖普通笼 + trial 的 4 条实体路径 |
| idas `spawner_randomizing_processor` 放置时覆盖预置实体 | [Bug4:129](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/Bug4_根因确认_方块实体被武装.md#L129) | `repair` 覆盖 21 个 processor_list 去掉该 processor |
| 去掉随机化后空笼不刷怪 | 同上 §九 | `repair` 按 processor 文件名/父目录定位结构，补 SpawnData/SpawnPotentials |
| vault 被统一改成材料表，钥匙奖励链断 | [质检报告:119](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/质检报告_v7.16.md#L119) | `containers` 只改 `t{N}_loot/treasure`；非自制表保留并告警 |
| 原版钥匙条目丢失 chance | [bugfix2:44](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/bugfix2_工作记录.md#L44) | 新表第二池直接搬运原表钥匙条目 |
| 1.21 要求 `type/function` 带 `minecraft:` 前缀 | 提交 `4586aa76` / `fix_prefix_81.py` | 生成表统一带前缀；外部表由各自线负责 |
| 1.21 loot_table 条目 `name` → `value` | 提交 `75e4b095` | 本链只搬 item 钥匙条目（仍用 `name`），引用子表用 `value` |

## 发枪

| 坑 | 证据 | 本链如何处理 |
|---|---|---|
| 非生物（create:super_glue 等）被写枪 → 结构 place 失败 | [Bug4:36](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/Bug4_根因确认_方块实体被武装.md#L36) | `entities.can_arm`：原版白名单；mod 实体必须带 Health/Attributes |
| GunId 未注册（`ccrp:ak105` 等）→ 紫黑块 | [质检报告:78](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/质检报告_v7.16.md#L78) | 启动时用枪包 index 校验 `guns-*.json`，未注册直接失败 |
| 枪械 index 的 `data` 可指向别的数据（`ccrp:m110 → sr25_data`） | 2026-08-29 实测 | `GunRegistry` 按 index.data 解析弹匣 |
| **所有枪弹匣写死 30** | [equip_guns_v2.py:428](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/equip_guns_v2.py#L428) | `arm` 写 `ammo_amount`；重武器除外 |
| 只换主手、副手被清空 | [equip_guns_v2.py:441](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/equip_guns_v2.py#L441) | 保留 `HandItems[1]`，递归 `Passengers` |
| v8 白名单不含 vindicator / piglin_brute | 2026-08-29 实测（pirate_junk、foundry） | 默认保持 v8 行为；`extra_mobs` 可加 |
| `ccrp:g28` 未注册（实际 `ccrp:hk_g28`） | 2026-08-29 实测；v8.2 仍有 10 把 | 已修；启动校验会拦住同类 |
| 枪表 `guns.json` 落后于 sagittarius 科技树（旧 v8 64 把 T1..T5；新树 81 把 T0..T5，且多把改档） | 2026-12-17 用户：新枪已进科技树、现在有 T0 | 新增 `export_guns_from_tech_tree.py` 从 `techs/tree.json` 导出；`arm` 允许 T0 枪池、`min_structure_tier` 改 1（结构 T1→枪 T0，结构 T0/未标定仍不武装） |

## 部署

| 坑 | 证据 | 本链如何处理 |
|---|---|---|
| 世界 datapacks 里有 zip 但 `level.dat` 未启用 → 全部无效 | [质检报告:12](file:///D:/喵喵/PCL/.minecraft/versions/20260714/temp/质检报告_v7.16.md#L12) | `package` 只产出 zip；启用/部署手工或另写 |

## 打包 / 解析（2026-12-15 审计新增）

| 坑 | 证据 | 本链如何处理 |
|---|---|---|
| processor 补丁写到 `data/data/<ns>/...`（双前缀）→ 去随机化补丁不在游戏会读的位置 → idas 笼子随机化仍覆盖预置实体 | 11-29 zip 内 21 条 `data/data/idas/...`；`datapack-history` 里同病 | repair.py 写回前剥掉 jar 条目名的 `data/` 前缀（2026-12-15 修）；重跑后以 zip 路径校验 |
| NBT 字符串按 WTF-8 代理对存 emoji → nbt 库严格解码崩；游戏侧 Java CharsetDecoder 默认 REPLACE 容错所以能读 | `integrated_stronghold/.../grand_library_secret_lab.nbt`（`\xed\xa0\xb5\xed\xb9\xb9`） | nbtio 给 `TAG_String._parse_buffer` 打对齐 Java 的补丁：只放宽 decode、不动字节流。**缓冲区级等长/变长替换都会错位，已实测失败** |
| validate 的 loot 引用正则只扫 `lootcombo:*`，漏本链生成的 `combo108:spawner/*` eject 表；已知表集也不含输出包自身 | validate.py 旧 :88 | 正则并入 config 的 `spawner_table_ns`；已知表 = reference_pack ∪ 输出包 |
| 208 个非 idas 空笼（spawner 无实体定义）：mns 192 / nova 9 / hollowmarch 3 / bswg 2 / ati 1 / mes 1 | `analysis/audit_20261215_out/g5_empty_cages.json` | 暂不处理（无怪池来源，repair 只补 idas）；清单已出，待用户拍板 |
| tier CSV 覆盖度要机械对账，不能信「上次修过」 | 625 行 CSV vs 624 个有实体目录：0 无键；471 目录「无评级→T0」是设计行为 | `analysis/audit_20261215.py g4` 可复跑；新增结构先过它 |

## 箱子（后补）

| 坑 | 证据 | 本链如何处理 |
|---|---|---|
| v8 的箱子档位不是按方块/命名空间统一分配 | 2026-08-29 抽样 111 文件：`minecraft:barrel` 同时出现 basic(442)/loot(428)/treasure(46)；43 张原表出现多档 | 不猜规则，`chests` 只认外部映射；无映射时出清单+模板 |
| 原表需要从改写前读取，否则重跑会把自己的输出当原表 | 与 `containers` 同类问题 | `chests` 始终从 mod jar 原版读 `LootTable`，可重复运行 |
| 箱子和 vault 的旧表不能靠“表名含 tN”判断 | 原版 vault 表名是 `dungeons_arise:chests/...` | vault 除 `keep_tables` 外统一写 `tN_loot`；`key_item` 不动 |
| 目标表不存在 → 开箱空白 | v7.8 提交 `75e4b095`/`8722d67d` | `validate` 配了 `reference_pack` 时校验所有 `lootcombo:*` 引用 |

v8 的箱子重定向规则没有留在旧脚本里；`configs/chest_map-bootstrap-20260714.json` 是从 v8.2 抽样反推的 158/625 张表，仅作对照。新掉落表到位后按模板填写即可，不改代码。

## 内容包化 / 20261214 迁移（2026-12-16）

| 坑 | 证据 | 本链如何处理 |
|---|---|---|
| 生成输入曾指向 20260714 却部署到 20261214：`configs/20261215.json` 的 mods/tier/tacz/v8.2 全是 20260714 | 1214 两个存档的 `override_datapack_packgen_20261215.zip`（SHA256 `43211FB2…`）= `20260714/temp` 合并成品 | 活动配置改为 `configs/20261214.json`（mods、枪包、裁剪 tier 全指向 1214）；20260714/20261215 配置与 `analysis/` 仅作参考 |
| jvs `stonehenge.nbt` 的 gzip 尾部 CRC 错（`CRC check failed`），且 deflate 解压出的 159624 字节不是完整 NBT 根标签（`Partial File Parse: file possibly truncated`）；真实 1214 客户端 `ContentPackDataValidator` 报 `not a valid NBT tag tree` 并把整包隔离 | `jvs-neoforge-1.21.1-0.2.2.jar` 内 `data/jvs/structure/stonehenge.nbt` | `nbtio.decode` 跳过 gzip trailer 按 raw deflate 解（不校验 CRC，对齐 Minecraft 读完根标签即停）；`extract` 再用 `nbtio.validate_structure` 校验标签树完整性，不完整的记入 `unparseable_skipped` 并跳过（`deflate 流本身损坏` 的 `villager_balloon.nbt` 也在这里被跳过） |
| 宿主 `ContentPackDataValidator` 的 `NBT_QUOTA` 原为 16 MB/文件，会把合法大结构误判为坏包，整包 `quarantined at data`（1214 实测 7 data problems：6 个超配额 + 1 个 stonehenge 不完整） | `src/main/java/.../core/contentpack/ContentPackDataValidator.java:77`；1214 客户端日志：`keep_kayra_main_0`(44.8MB 解压)、`kisegi_sanctuary_main_0`(48.9MB)、`collectors_museum1/2`(99.7/126.3MB)、`tree_of_wisdom2`(55.1MB)、`space_station`(217.1MB) 均超 16MB；`nbtio.validate_structure` 按宿主口径统计共 10 个文件超 16MB（最大 `space_station` 132.3MB budget，解压 217.1MB） | 宿主 `NBT_QUOTA` 提到 **512 MB/文件**（流式跳过数组，不占堆）；`extract` 用 `validate_structure` 只校验结构、不设 16MB 上限，坏的才跳过 |
| ContentPack 的 jar 任务默认把包目录里除 java/构建文件外的一切都打进 jar → 生成器、文档、报告会被塞进游戏包 | `contentpacks-source/contentpack.gradle` 的 `from(projectDir)` 收集规则 | 本包 `build.gradle` 里 `tasks.named('contentpackJar')` 排除 `generator/**`、`README.md`、`pack.mcmeta`、`.gitignore`；报告外置到 `generator/reports/`（`reports_dir`） |
| validate 只在配了 `reference_pack` 时才查 loot 引用，且不含输出包自身 | 旧 `validate.py` G2（2026-12-15 审计） | `validate` 始终检查：known = 输出包自身 `data/` ∪ 可选 `reference_pack`；纯数据内容包自带 lootcombo 基线后自己就是检查对象 |
| lootcombo 内容表来自另一条线，内容包若只带本链输出会缺 179 张表 | 20261215 合并成品 6040 条 = 基底 5859 + lootcombo 179 + combo108 2 | 固化到 `inputs/loot_content/`（v8.2-preview2，参考内容），新增 `content` 阶段拷入 `data/`；已存在的同名 combo108 表优先 |
| 内容包加载器挂载 `data/` 不需要 `pack.mcmeta`；旧的「数据包 zip + level.dat 启用」路线每个世界都要手工做 | `ContentPackRepositorySource` 用 `FilePackResources` 直接构造 `Pack`（required=true / TOP）；`ContentPackManifest` 无 `Module-Entry` 即纯数据包 | 产物改为 ContentPack：`MANIFEST.MF`（`Module-Type: contentpack`、无 `Module-Entry`）+ `data/`，jar 放 `20261214/contentpacks/` 自动挂载；世界里的旧 zip 应摘掉 |
| 宿主 mixin 注入 `RandomizableContainerBlockEntity` 的 `unpackLootTable` 找不到目标 → 1214 启动前崩溃（`InvalidInjectionException: @Inject ... could not find any targets matching 'unpackLootTable'`） | 1214 真实客户端 `crash-2026-12-16_17.13.06-client.txt`；`javap` 确认 1.21.1 的 `unpackLootTable(Player)` 是 `net.minecraft.world.RandomizableContainer` 接口的 default 方法，`RandomizableContainerBlockEntity` 不声明它（只有 get/set LootTable/Seed） | `cc768fa` 新加的 notifyLootGenerated 钩子拆到 `RandomizableContainerLootNotifyMixin`（`@Mixin(RandomizableContainer.class)`，接口 mixin），原 `RandomizableContainerCanPlaceMixin` 只保留 `canPlaceItem`；新宿主 jar `332B98BDD2C7` 已部署 |
| lootcombo 的 v8.2 内容基线在 1214 有 43 张表 `LootDataType` 解析失败（Unknown registry key in item）：引用 1214 不存在的物品（kubejs:press_mold_* / unrepaired_*、upgrade_aquatic:thrasher_tooth、casualnessdelight:capsicum_seeds、ends_delight:purpur_knife 等）；另有 sagittarius 23 / idas 5 / hollowmarch 2 张 | 1214 客户端日志（devrun evidence `client.out` 2026-12-16 17:16:45-46）；共 73 条 | 已在宿主解决（2026-12-16）：`LootTableSanitizingPackResources` 包装所有 ContentPack 的 `ResourcesSupplier`，`LootTableItemSanitizer` 在 MC 解析前删掉未注册物品的掉落条目（其余保留），并由宿主按表打 `ContentPackLoot` ERROR；实测 contentpack 解析失败 73 → 0，剩 `idas` 5 / `hollowmarch` 2（mod 自带包，不在 ContentPack 包装范围）。本链 `validate` 仍只校验 loot 表 id 存在性（213 张已知表） |

## 通知钩子注入点（2026-12-17）

| 坑 | 证据 | 如何处理 |
|---|---|---|
| `RandomizableContainerLootNotifyMixin` 用 `@At("TAIL")` 注入 `unpackLootTable` → 1214「新的世界」进图即崩 `StackOverflowError: Ticking block entity`（漏斗 (120,73,56)）。1.21.1 的 `RandomizableContainerBlockEntity#getItem` **每次读取都无条件**调 `unpackLootTable(null)`（javap `client-1.21.1-...-srg.jar`：getItem 头两条字节码就是 invokevirtual unpackLootTable），接口默认方法在「已开箱（无表）」时立即 return，但 **TAIL 在每次调用都触发（含空转 return）**；container-overhaul 的 `tagLootContents` 又经 `getItem(i)` 读物品 → 「通知→读→再通知」无限递归 | 1214 `crash-reports\crash-2026-12-17_12.07.14-server.txt`（6 帧循环 ×约 350 圈）；12-16 17:45 验证场景未覆盖「漏斗对着容器读物品」路径所以当时 PASS | 注入点从 TAIL 改为 `INVOKE LootTable#fill(...) shift=AFTER`（只有真生成战利品的「已正确打开」路径才通知；空转调用不经过 fill，天然不触发）。新宿主 jar 717396 B / SHA256 `1600B19C7F68…` 已部署 `20261214/mods/catoxidesbattlerebuild-0.2.0-alpha.jar`，旧版备份 `.bak-20261217-soe`（`B0E22F901658`） |
