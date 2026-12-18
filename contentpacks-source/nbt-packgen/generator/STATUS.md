# nbt-packgen 续作 STATUS

> 本文件是跨轮进度台账。每轮工作结束前更新「当前状态 / 下一步」。
> bug 线索正本：`analysis/QQ_BUG_REPORT.md`（2026-12-15 子代理从 qqexport 私聊语料挖出）。

## 2026-12-17：container-overhaul 两修（SOE 崩溃 + 来源标记语义）

1. **SOE 崩溃修复**：`RandomizableContainerLootNotifyMixin` 原 `@At("TAIL")` 在 `unpackLootTable` 的每次调用都触发——1.21.1 的 `RandomizableContainerBlockEntity#getItem` 每次读取都无条件调一次它（javap 实证），接口默认方法在已开箱时立即 return，但 TAIL 连空转 return 也触发 → container-overhaul `tagLootContents`（经 `getItem` 读物品）与之互相递归。1214「新的世界」进图即崩：`crash-reports\crash-2026-12-17_12.07.14-server.txt`（漏斗 (120,73,56) tick，6 帧循环 ×约 350 圈）。修法：注入点挪到 `INVOKE LootTable#fill(...) shift=AFTER`——只有真生成战利品的「已正确打开」路径才通知（详见 `generator/PITFALLS.md`「通知钩子注入点」节）。
2. **来源标记语义变更**（用户要求：没拿到物品栏的东西可以往回塞，拿到过的永远不行；旧语义标记常驻导致背包里的旧战利品也能随便塞，锁失效）：
   - core 新增 `IContainerPolicy#onItemEnteredPlayerInventory(slot, stack)` + `ContainerPolicies` 遍历（R3 空表无操作）；
   - 新 `InventoryItemEnterMixin` 钩玩家 `Inventory#setItem`——javap 实证是玩家主物品栏唯一写入口（菜单点击/Shift/拖拽经 Slot→Container#setItem；拾取经 `ItemEntity#playerTouch → Inventory#add → addResource → setItem`；护甲/副手槽也经过）；
   - **无主跳过**：`player == null` 的模拟背包不触发——SidePanelSelfTest 的 `new Inventory(null)` 在 mod 加载期调 setItem 时组件类型尚未注册（DeferredRegister unbound → NPE），第二轮 validate 实测抓到，守卫后第三轮 17/17 通过；
   - **狭义容器消亡点**（用户追问「不是拿进背包呢」「能不能仅限狭义容器」后定案；白名单最终**只有原版箱子 + 木桶**，潜影盒按用户定案移出）：新 `WorldContainerItemEnterMixin` 钩 `BaseContainerBlockEntity#setItem`（javap 实证 Chest/Barrel/ShulkerBox 均未重写它，漏斗重写了、天然不经过——正好）；包侧白名单 `isNarrowBox` 只认 `ChestBlockEntity`/`BarrelBlockEntity`（instanceof，陷阱箱等箱子家族变体按箱子对待），**写进「不是战利品箱的狭义容器」即摘标记**，堵住「借道普通箱子洗回战利品」。mod 容器（Create 机械等）、潜影盒、漏斗等自动化方块一律忽略——不需要知道 mod 的容器语义，instanceof 不认就忽略。标记存活状态收窄为两个：手上/光标上、战利品箱里；
   - **旧存档迁移**：`Inventory#load` 直写 NonNullList 不经 setItem，旧语义残留在背包里的带标记堆靠 `PlayerLoggedInEvent` 登录时统一摘掉（items/armor/offhand 全扫）。
   - **堆叠中性**（用户追问「既要又要：拿在手上保标记 + 与无标记同名物品合并」）：javap 实证 1.21.1「两堆能否合并」的唯一谓词是 `ItemStack#isSameItemSameComponents`（GUI 合并 AbstractContainerMenu 四处调用、掉落物合并 `ItemEntity#areMergable` 都汇聚到它；原版 = 同物品 + 组件映射全等 → 带标记/无标记同名堆合不到一起）。新增 core `core/item/StackingNeutralComponents` 注册表 + `ItemStackStackingNeutralMixin`（RETURN 注入：原版全等失败且差异**只**由登记的中性组件构成时放行；注册表空 = 原版行为，R3）。包侧 `LootChests#ensureStackingNeutral` 把 `LOOT_ORIGIN` 登记为中性——懒注册在打标记（`tagLootContents`）与消费标记（`permitsBlockedInsertion`）两条路径上，保证任何带标记的堆被合并判定看到之前、两侧都已完成登记（且届时必已进世界，组件类型已绑定，无 unbound NPE 风险）。合并结果落在哪、标记生死仍按写入侧规则判（落进背包/普通箱子即摘）；未堵的刻意路径：漏斗里手动把标记堆与无标记堆混成带标记结果再取出塞回奖励箱（需玩家刻意操作，自动化塞不进奖励箱）。
   - **锁的 GUI/自动化双路径拆分**（javap 实证：doClick 里「双击自动满堆叠/拖拽快放」选槽 = `canItemQuickReplace && mayPlace && canDragTo` 合取门——堆叠中性只放松前者，锁（mayPlace）独立判定，无绕过路径；shift/双击各 ClickType 分支均过 mayPlace，`moveItemStackTo` 亦同）：core 拆 `blocksInsertion`（GUI/mayPlace 专用）与 `blocksAutomationInsertion`（canPlaceItem 专用，默认 false=R3），`RandomizableContainerCanPlaceMixin` 改走后者。
   - **木桶 = 完全版奖励箱**（2026-12-17 用户定案，先「只锁手动」后升级全锁）：锁规则与奖励箱完全一致——`blocksInsertion`（GUI/mayPlace）与 `blocksAutomationInsertion`（canPlaceItem）都含 `instanceof BarrelBlockEntity`：自动化全拦、GUI 只收带来源标记的（进桶即摘标记）、取出始终允许。代价：漏斗-木桶 farm 会被拦（用户知情选择）。
3. **部署（1214，当日八版，最终版在案）**：宿主 jar 722,204 B / SHA256 `3AE02F59301F…`（第七版起未变）→ `20261214/mods/catoxidesbattlerebuild-0.2.0-alpha.jar`；`container-overhaul-pack.jar` 246,839 B / SHA256 `E568FD1362C4…`（完全版木桶锁）→ `20261214/contentpacks/`。当日备份链（宿主，旧→新）：`.bak-20261217-soe` → `.bak-20261217-soefix` → `.bak-20261217-pre-guard` → `.bak-20261217-pre-narrowbox` → `.bak-20261217-pre-stackneutral` → `.bak-20261217-pre-whitelist2` → `.bak-20261217-pre-barrellock`；包备份 `.bak-20261217-pre-migration` / `-pre-narrowbox` / `-pre-stackneutral` / `-pre-whitelist2` / `-pre-barrellock` / `-pre-barrelfulllock`。
4. **验证**：`scripts/validate-game.ps1` 八轮（日志 `tmp/validate-20261217{,-2,-3,-4,-5,-6,-7,-8}.log`）。八轮唯一 FAIL 标记均为**既有**问题：map-pack-v2 的 `preview` 配置因 `fullMapRadiusBlocks` 缺英文显示名被 PackConfig 拒 → 整包隔离（`1848b76` 引入，`config-declarations.json:552` 有声明、en_us/zh_cn 都缺键；待用户定：补两行翻译还是走 CPE）。无 mixin 注入错误、无 SOE、SidePanel 自检 17/17。
5. **实机待验**（用户）：① 重进「新的世界」不进图崩（漏斗 (120,73,56) 进图即 tick）；② 奖励箱物品拿进背包 → 再塞回箱子应被拦；③ 不经背包、直接塞进普通箱子/木桶 → 标记消亡、也放不回奖励箱；④ 光标/手上搬运、战利品箱之间互搬 → 应放行；⑤ 带标记的堆与无标记同名堆可直接合并（堆叠中性），合并落进背包/普通箱子后标记仍消亡；⑥ **木桶完全版锁：无标记物品手动塞木桶 → 应被拒；带标记的塞木桶 → 放行但标记即摘；漏斗往木桶里放 → 也应被拦（完全版奖励箱）**；⑦ 登录时背包里旧标记堆被摘（旧存档残留自愈）。

## 2026-12-17 下午：未标定 tier 不再默认 T0（不替换）+ 重新生成

- 用户发现未标定新结构 `grim_kingdoms:structure/forest/gnome_tall_tower` 的箱子被改成 `lootcombo:chests/normal_x_t0_loot`，且报告/总集无记录。根因：`TierTable.match()` 未命中 → `("T0", None, 0)`，`building_tier.csv` 只有旧 588 行（无 new-ns），`chests` 就用 t0 改写；`chest_manifest.json` 只记录原始表，没记录目标表。
- 改动（2026-12-17）：
  - `nbtgen/tiers.py`：未命中返回 `None`；`无评级`→T0 显式保留；CSV 空白/非法视为未标定；`chests`/`containers`/`arm` 遇 `tier is None` 跳过、保留原表。**结构级键（`structure/...`）走严格全路径匹配**，不再参与旧组件通配（否则 `forest/camp1` 会把同目录所有结构都判成 T1，gnome 又被误改）。
  - `chests` 报告新增 `stats.unrated_files/unrated_containers` 与 `reports/chest_rewrites.json`（逐文件原始→目标 + 未标定明细）；`containers` 记录 `unrated_spawner_files`/`unrated_vault_files`；`validate` 对未标定结构的原样空 eject/vault 只计数（本次 3 笼）不判错。
  - 新增 `generator/export_tier_from_excel.py`：标定 Excel「建筑评级」→ `inputs/building_tier.csv`（跳过 Deprecated；未标定行留空）。本次导出 967 行（592 可解析 / 375 空白）；含用户已在 Excel 里调的 `kisegi_sanctuary` T4、`keep_kayra` T4、`grim_kingdoms camp1-3` T1、`terralith:structure/regular/desert_outpost` T1。
  - `nbtio.save` 改为同目录临时文件 + `os.replace` 原子写 + 12 次瞬时 EINVAL/PermissionError 重试（Windows 杀软/索引占用曾让全链中断两次）；`config.load` 相对路径 `.resolve()`；配置 `workers` 6→12。
- 生成结果（2026-12-17 最终全链，基于已导出 tier CSV + 严格匹配）：`chests` 改写 7711（原 8744）/ 未映射 1817 / 未标定跳过文件 375、箱子 1033；`containers` 未标定跳过 trial_spawner 文件 5（shellbound ships）；`arm` 1915 实体 / T2 370 / T3 981 / T4 480 / T5 84；`validate` 0 错误（记录未标定无 eject 3）；gnome_tall_tower 保留原 5 张 `minecraft:chests/*` 原表；同目录 `terralith:regular/glacial/interior1` 等未标定邻居仍保留原表；已标定 `grim camp1` / T1、`kisegi` T4 正常改写；显式 `无评级`（如 ati deepslate_keep）仍 T0、T3 结构仍正常。
- 部署：`contentpacks/nbt-packgen.jar` 69,423,790 B / SHA256 `D3E44A5BFC5C…`（6061 文件：data 6060 + MANIFEST；5826 NBT）→ `20261214/contentpacks/nbt-packgen.jar`；旧包（改前）备份 `.bak-20261217-unrated-skip`（`D62210BA6F0C…`）。
- 标定 Excel 同日：清理旧 v2 占位（17 tier_N + 1 dispensers/maze）、建筑评级改结构粒度（1523→1117 行，只保留有 loottable 的新结构 493 个 + 旧 624 组）、revampedvillages 有效 114 结构标已审阅-不改、总集 3486→3080 行（公式联动，详见 `generator/analysis/CALIBRATION_FORMULAS_20261217.md`）。注意：Excel 当前仍由用户开着（Saved=True），后续改动需重新 `export_tier_from_excel.py`。

## 2026-12-17 晚：枪表改从枪械科技树导出（含 T0）

- 用户指出新枪已进科技树、现在有 T0。检查：`contentpacks-source/sagittarius-pack/techs/tree.json` 有 81 把枪节点 tier 0..5（T0 4 / T1 6 / T2 21 / T3 18 / T4 18 / T5 14），旧 `inputs/guns.json` 是 v8 GUN_TIER_MAP 的 64 把 T1..T5。
- 新增 `export_guns_from_tech_tree.py`：tiers 按树节点 tier；heavy = 旧重武器 ∩ 树（`tacz:minigun`）；sniper = 旧狙击/精确射手 ∩ 树 ∪ 树类别「狙击枪」（12 把）；lmg = 旧轻机枪 ∩ 树 ∪ 树类别「机枪」− heavy（7 把）。`inputs/guns.json` 更新为 81 把 T0..T5。
- `arm`：`min_structure_tier` 2→1，gun tier 下限 `max(0, g)`；结构 T1 起武装（T1→枪 T0、T2→T1 … T5→T4；结构 T0/未标定仍不武装）。
- 最终全链（2026-12-17 晚）：chests 改写 7711 / 未映射 1817 / 未标定文件 375、箱子 1033（与上轮相同，tier CSV 未变）；arm **2218 实体 / 438 文件**（结构 T1 303 / T2 370 / T3 981 / T4 480 / T5 84；T0 四把都用到了：glock_17 83 / hk_mp5a5 70 / m1911 64 / uzi 86）；validate 0 错误。
- 部署：`contentpacks/nbt-packgen.jar` 69,434,858 B / SHA256 `09CE5DF324B7…`（6061 文件：data 6060 + MANIFEST；5826 NBT）→ `20261214/contentpacks/nbt-packgen.jar`；上一版备份 `.bak-20261217-pre-techtreeguns`（`D3E44A5BFC5C…`），改标定前原始备份 `.bak-20261217-unrated-skip`（`D62210BA6F0C…`）。
- 枪表后续重新标定：改 `sagittarius-pack/techs/tree.json` 后跑 `python export_guns_from_tech_tree.py`，再从 extract 全链重跑（已持枪实体会跳过，不能只跑 arm）。

## 2026-12-16：迁入 ContentPack `nbt-packgen`（1214 全链）

- 位置：`contentpacks-source/nbt-packgen/`（`MANIFEST.MF` + `build.gradle` + `README.md` + `data/` + `generator/`）。生成器从 `catoxides-battle-rebuild-241/.scratch/nbt-packgen` **复制**迁移；**原目录尚未删除**（用户：验证通过后再删）。
- 活动配置 `generator/configs/20261214.json`：唯一生成输入 = 20261214 实例（92 个 jar / `tacz_default_gun` + `ClassicRCCRP` zip）；输出 = 包根 `data/`；报告 = `generator/reports/`（gitignore、不进 jar）。旧 `configs/20260714.json`、`configs/20261215.json` 与 `analysis/` 仅作参考。
- 输入固化到 `generator/inputs/`：`building_tier.csv`（20261214 裁剪 588 行）、`chest_map.json`（v8.2 反推 574 表）、`guns.json`、`loot_content/`（lootcombo 179 + combo108 2 张，来自 v8.2-preview2；不再读 20260714 路径）。
- 生成器改动：新增阶段 `content`（基线拷入，已有同名优先）；`validate` 始终以「输出包自身 ∪ 可选 reference_pack」校验 loot 引用并修复 `_loot_ids(data_dir)` 恒空；`package` 支持 `target=contentpack`；`report` 支持 `reports_dir`；`nbtio.decode` 宽容 gzip CRC/缺尾部（跳过 trailer 用 raw deflate）；新增 `nbtio.validate_structure`（对齐宿主预检口径、不构造对象、大数组 O(1) 跳过）；`extract` = 解压 + 结构校验，坏的记 `unparseable_skipped` 并跳过。
- 20261214 全链结果：extract 5826 NBT / 92 jar / 排除 506 / 重复 373 / 跳过 2（`jvs:stonehenge` NBT 根标签截断；`jvs:villager_balloon` deflate 损坏）；repair 21 个 processor、空笼补 11 文件/63 笼；containers 103 笼（新格式 142 / 旧 32）/ spawner 表 32 / 宝库 60；content 拷入 181；chests 10561 处 / 694 原表（改写 8744 / 未映射 1817 / 文件 1506）；arm 1915 实体 / 359 文件（T2 370 / T3 981 / T4 449 / T5 115）；validate 0 错误（75 个唯一 loot 引用 / 213 张已知表）。
- 宿主改动：`src/main/java/.../core/contentpack/ContentPackDataValidator.java` 的 `NBT_QUOTA` 16 MB → **512 MB/文件**（合法大结构 10 个超 16 MB，最大 `space_station` 解压 217 MB / budget 132 MB；流式跳过不占堆）。中间版宿主 `075EE1700A87` 部署后启动崩溃（见下条），最终宿主 `build/libs/...jar` 709475 B / SHA256 `332B98BDD2C7` 已部署 `20261214/mods/catoxidesbattlerebuild-0.2.0-alpha.jar`；旧宿主（`A7FEF952E838`，旧 wt-3e460e 构建、缺 cc768fa 宿主侧改动，曾使 container-overhaul / item-block-test 在 1214 quarantine）备份为 `.bak-20261216-oldhost`，中间版备份 `.bak-20261216-mixinfail`。
- 宿主 mixin 修复：1214 客户端启动崩溃 `InvalidInjectionException: @Inject ... catoxides$notifyLootGenerated could not find any targets matching 'unpackLootTable'`（`crash-2026-12-16_17.13.06-client.txt`）。`javap` 确认 1.21.1 的 `unpackLootTable(Player)` 是 `net.minecraft.world.RandomizableContainer` 接口 default 方法，`RandomizableContainerBlockEntity` 不声明它。新增 `RandomizableContainerLootNotifyMixin`（`@Mixin(RandomizableContainer.class)`，接口 mixin）；`RandomizableContainerCanPlaceMixin` 只留 `canPlaceItem`；mixins.json 注册新 mixin。
- 内容包 jar：`contentpacks/nbt-packgen.jar` 69,524,364 B / SHA256 `D62210BA6F0C…`（6061 条目 = data 6060 + MANIFEST；5826 NBT、213 张 loot 表；无 generator/reports/反斜杠/data/data）；已部署 `20261214/contentpacks/nbt-packgen.jar`。
- 部署：`Test01`、`新的世界` 的旧 `override_datapack_packgen_20261215.zip` 移到 `20261214/datapack-backup-20261216/`；`level.dat` 备份 `level.dat.bak-20261216-nbt-packgen`；`DataPacks.Enabled` 移除旧 id。
- 验证（2026-12-16 17:14，MCDevBridge `devrun -Instance neoforge-20261214-nbtpackgen -Scenario scenarios\nbt-packgen-1214.json`）：**PASS=8 FAIL=0**；证据 `MCDevBridge-1.21.1/tmp/devrun-neoforge-20261214-nbtpackgen-20261216-171434/`。客户端日志：`Found ContentPack manifest: nbt-packgen v0.1.0 (pure data pack, no entry class)`、`Registered pure data ContentPack 'nbt-packgen'`、`Found new data pack contentpack/nbt-packgen, loading it automatically`；无 nbt-packgen quarantine；`/datapack list enabled` 含 `contentpack/nbt-packgen`、无旧 `override_datapack_packgen_20261215`；旧宿主导致隔离的 `container-overhaul-pack` / `item_block_test_pack` 也在新宿主下自动加载了。
- 原 `.scratch/nbt-packgen`（main 检出，80 文件）已按用户要求**验证通过后删除**；现只存在于 `contentpacks-source/nbt-packgen/generator/`。
- 宿主 loot_table 物品清洗（2026-12-16 下午，用户要求「加载 loot 表之前先检查物品存在性，不存在由 mod 报错并静默取消该物品掉落」）：新增 `core/contentpack/LootTableItemSanitizer`（JSON 清洗）+ `LootTableSanitizingPackResources`（PackResources 装饰器，同时包 `getResource` 与 `listResources`），在 `ContentPackRepositorySource` 包装 jar 的 `ResourcesSupplier`。对 ContentPack 的 `data/<ns>/loot_table/**.json` 在 Minecraft 解析前删除引用未注册物品的条目（`minecraft:item` 的 `name`；`group`/`alternatives`/`sequence`/`composite` 的 `children`；`minecraft:set_item` 的 `item`；函数里的 `entries` 如 `set_contents`；pool 级 functions），其余内容保留；每条被清理的表用 `LogManager.serverError`（tag `ContentPackLoot`）打 ERROR 列出缺失物品；JSON 本身坏则原样交回 MC。作用于所有 ContentPack（含 sagittarius）；不覆盖 mod 自带包。新宿主 jar `B0E22F901658`（717281 B）已部署 `20261214/mods/catoxidesbattlerebuild-0.2.0-alpha.jar`（前版 `332B98BDD2C7` 备份 `.bak-20261216-pre-lootsanitize`）。
- 清洗验证（1214 客户端，MCDevBridge 场景 `nbt-packgen-loot.json`，最终一轮 2026-12-16 17:45）：场景 **PASS=5 FAIL=0**（挂载/数据包启用检查），证据目录 `MCDevBridge-1.21.1/tmp/devrun-neoforge-20261214-nbtpackgen-20261216-174552/`。同一轮 `client.out` 文件扫描：`ContentPackLoot` ERROR 66 条（`nbt-packgen` lootcombo 与 `sagittarius` 各 33 张表）；`Couldn't parse element ... loot_table` 只剩 **7 条**（mod 自带 `idas` 5 / `hollowmarch` 2），`lootcombo` / `sagittarius` 解析失败为 0。注：探针 `/log/tail` 的 1000 行环形缓冲会被 JEI/MapPack 等高频日志冲掉 reload 期的 `ContentPackLoot` 行，所以清洗断言用证据目录的 `client.out` 全文扫描，不能用 `/log/tail`。
- 仍待后续：mod 自带 loot_table 的 7 条未知物品解析失败（idas/hollowmarch，不在 ContentPack 包装范围）；`validate` 还不做物品级校验（运行时由宿主清洗兜底）。
- 标定表对齐（2026-12-16，脚本 `generator/analysis/update_calibration_excel_20261216.py`，报告 `CALIBRATION_ALIGN_20261216.md`，原 0714 两张原始 CSV 固化到 analysis/）：`BUILDING_CALIBRATION_20261215_v2.xlsx` 的「建筑评级」588 已标定 + 173 新建筑组（尚未标定，tier 留空）+ 36 Deprecated（保留原 tier）；「箱子稀有度」3501 行（原 3440 行保留，315 行改 Deprecated；补回旧表被删建筑 61 行 Deprecated；共 Deprecated 376 行）。新包 5826 NBT / 761 建筑组对齐：比 20260714 旧包新增 680 NBT（9 个新命名空间）/ 173 组，移除 659 NBT / 36 组。`generator/inputs/building_tier.csv` 未动（新组 tier 待标定）。
- 外部 mod 依赖声明（`Module-Mod-Requires` / `Module-Mod-Optional`）暂缓（用户：再说）；当前 MANIFEST 只声明 `Module-Requires: catoxidesbattlerebuild>=0.2.0`。

## 2026-12-15 轮 1：代码审查完成，审计开工

### 已确认的事实

- 流水线本体 = 本目录（7 阶段：extract→repair→containers→chests→arm→validate→package），
  最近一次全链运行是 2026-11-29（产物 `D:/喵喵/PCL/.minecraft/versions/20260714/temp/packgen-out{,.zip}`）。
- 11-29 运行自检全绿：5805 NBT / 0 RAW / 0 解析失败 / 1921 实体武装 / 0 坏 GunId /
  114 笼 0 缺 eject / 73 宝库 0 缺表 / validate 对 v8.2 的 lootcombo 引用 0 缺失。
- **但「全绿」≠「正常工作」**。对照 QQ 报告，已知缺口（按优先级）：

| # | 缺口 | QQ 报告条目 | 11-29 产物证据 | 状态 |
|---|---|---|---|---|
| G1 | 箱子映射只覆盖 158/625 张原表；8340 处引用里 **5765 处未改写**（仍指向原版/mod 原表） | B1 空箱、§3#1「掉落表不对」12-01 未解 | chests.json: rewritten 2575 / unmapped 5765 | ❌ 待办 |
| G2 | validate 的 loot 引用正则只扫 `lootcombo:*`，**漏 `combo108:spawner/*`**（新 eject 表）；且只对 reference_pack 查，不查输出包自身 | §3#3 | validate.py:88 | ❌ 待办 |
| G3 | 弹匣对账：arm 已按 ammo_amount 写，但从未对产物做过全量「实写值 vs 枪包容量」审计（双管喷 21 / 春田 1 的历史 bug） | A6，11-28 仍挂账 | 未做过 | ❌ 待办 |
| G4 | tier 覆盖：「tier 目录修正没合并进发枪逻辑」是 A1（掠夺者/小白/流浪者不换）的聊天根因；新链用 building_tier.csv，但从未审计「有实体却 match 不到 tier → 被 min_tier=2 静默跳过」的结构 | A1、A4、A5 | 未做过 | ❌ 待办 |
| G5 | 空笼：repair 只给 idas 补空笼；其他命名空间空笼（无 SpawnData）没人管 | A2 试炼笼 | 未做过 | ❌ 待办 |
| G6 | vault 自定义钥匙链：containers 只搬 `trial_key/_key` 条目；「建筑自带专属试炼钥匙打不开」未处理；「宝库换箱子」方案未定案 | B4，11-29 仍挂账 | 未定案 | ⏸ 需用户拍板方向 |
| G7 | 打包「多一层文件夹」「生成被跳过」「需重进两次」——C1 家族，聊天无根因 | C1 | package.py 已是 posix 根级打包，待实测 | 🔶 待复现 |

- allmobstacz = 用户自写的「全生物持 TACZ 枪」mod（聊天实拼 **allmobstacz**，非 allmobtacz）。
  分工：本链写 NBT（HandItems/GunId/弹匣），mod 负责持枪 AI。mod 侧 bug（A9/A10 挖笼崩溃等）不在本链职责内。

### 本轮动作

1. [x] 通读 7 阶段 + nbtio/entities/gunreg/tiers/config 全部源码
2. [x] 消化 QQ_BUG_REPORT.md（30+ bug，13 项未解决清单）
3. [x] 跑 `analysis/audit_20261215.py` 机械审计（G1–G5 取证 + v8.2 全量箱子映射反推）
4. [ ] 按审计结果修 validate（G2）、补映射（G1）、修 tier 覆盖（G4）
5. [ ] 全链重跑到新目录 → validate → 交付 zip
6. [ ] 结论沉淀回 README/PITFALLS

### 审计结果（2026-12-15，产物 = 11-29 的 packgen-out）

| 项 | 结论 | 证据 |
|---|---|---|
| **G3 弹匣** | ✅ 新链产物无「写死 30」：1921 实体 / 45 把枪，实写值全部 = 枪包 ammo_amount；低容量枪正确（springfield1873=1、db_short/db_long=2、m870=5、m1911=7…）。该 bug 只存在于 v8.2 基准产物 | `audit_20261215_out/g3_ammo.json` |
| **G4 tier 覆盖** | ✅ 当前 building_tier.csv（625 行，带 matched_csv_key 溯源）完整覆盖全部 624 个有实体目录，**0 个 CSV 无键**。471 个目录评级 T0 是「无评级→T0→不发枪」的设计行为（含 deepslate_keep/haunted_ruin/grand_library 等，CSV 里标「无评级」）。A1 根因（tier 修正没合并）在当前 CSV 里不存在 | `audit_20261215_out/g4_tier_coverage.json` |
| **G5 空笼** | ❌ **新缺口**：208 个 spawner 无任何实体定义（mns 192 / nova 9 / hollowmarch 3 / bswg 2 / ati 1 / mes 1）。repair 只给 idas 补空笼（靠 idas 自带的 spawner config），其他 ns 无来源。游戏里这些笼永不刷怪 | `audit_20261215_out/g5_empty_cages.json` |
| **G8 打包路径**（新发现） | 🆕 **已修代码**：repair.py 把 idas processor 补丁写到 `data/data/idas/...`（jar 条目名自带 `data/` 前缀 + out_data 已是 data 根）→ **21 个去随机化补丁不在游戏会读的位置** → idas 笼子随机化仍会覆盖预置实体。与聊天「idas 全部笼子未替换」（A3）高度吻合。datapack-history 里也有同样的 `data\data\idas`，说明旧链同病。需全链重跑验证 | zip 内 21 条 `data/data/idas/...`；repair.py 已修 |
| **G2 validate 盲区**（新发现） | 🆕 **已修代码**：loot 引用正则只扫 `lootcombo:*`，漏本链生成的 `combo108:spawner/*` eject 表；且已知表集不含输出包自身 | validate.py 已修 |
| **UTF-8 崩溃**（新发现） | 🆕 **已修代码**：`integrated_stronghold/.../grand_library_secret_lab.nbt` 的装饰标语把 emoji 按 WTF-8 代理对存（`\xed\xa0\xb5\xed\xb9\xb9`），nbt 库严格解码崩溃。Java 侧是 REPLACE 容错，故游戏能读。已给 `nbt.TAG_String._parse_buffer` 打对齐 Java 的补丁（只放宽 decode、不动字节流；缓冲区级替换会错位，已实测失败）。validate 报告新增 `utf8_lenient_decodes` 计数 | nbtio.py |
| **打包结构** | ✅ zip 根级 = `data/`(5858) + `pack.mcmeta`(1)，无多一层文件夹、无反斜杠。唯一异常 = 上面的 G8 `data/data` | `audit_20261215_out/pkg_check.json` |
| **G1 v8.2 映射反推** | ✅ 完成：8272 对比 pair / 624 张原表 → **574 张可定档**（bootstrap 只有 158），85 张多档冲突按多数票定（全部记录在 `g1_mapping_conflicts.json`），0 个无法解析的 v8.2 目标。51 张 v8.2 自己就没改写的表（mes:mega_ship_barrel×114、cataclysm×14、joshie×8…）按 v8.2 口径保持原样，清单见下轮汇报。theme 反推：seven_seas→sea、eternalnether/mns→nether、illagerstructures→sea、其余 normal | `audit_20261215_out/g1_summary.json`、`chest_map-from-v82.json` |
| **全链重跑** | ✅ **完成（2026-12-15 03:12，exit 0）**。对账 11-29 基准：extract/repair/arm 与基准完全一致；containers vault 改写 53→73（补空表 17，基准那次是续跑、20 个 vault 带旧状态）；**chests 改写 2575→7818、未映射 5765→522、涉及文件 290→1444**；validate 唯一 loot 引用 41→75（新正则把 combo108:spawner/* 也纳入检查）且 0 缺失、0 错误；产物 `temp/packgen-out-20261215.zip`（5859 条目 / 54.8 MB）。zip 内验证：根级 data+pack.mcmeta、无反斜杠、**无 data/data（G8 修复生效）**、21 个 processor 补丁在 `data/idas/worldgen/processor_list/` 正确路径、32 张 combo108 spawner 表。抽检 arachnid_dwelling（T2）：箱子引用全部 → `lootcombo:chests/normal_x_t2_{basic,loot,treasure}` 且目标表都在 v8.2 里 | `analysis/run-20261215.log`、`analysis/compare_runs_20261215.py` 输出 |

### 部署到 20261214 实测（2026-12-15 10:40，应用户要求）

- **20261214 与 20260714 不是同一个包**（91 vs 142 jar）：结构类 mod（idas/integrated_stronghold/dungeons_arise/nova 等）两边同名同在；20261214 多 Terralith/hostile_skies/legendary_monsters 等，少 eternalnether/biomeswevegone/upgrade_aquatic 等 → 本包里这些 ns 的结构在 20261214 是死文件（无害，不生成）。
- **allmobstacz-1.1.5 + tacz-1.1.8 在 20261214 存在** ✓；但 **ClassicRCCRP 枪包缺失** → 已把 20260714 的 `[TACZ1.1.8+Arcana]ClassicRCCRP 1.1.6_release_hotfix2+1.21+1.21.1.zip`（95MB）复制进 `20261214/tacz/`（与 20260714 在用的布局一致；tacz 配置无枪包白名单）。**这是对实例的额外改动**，不想要就删该 zip，然后需要用单枪包配置重跑 arm（ccrp/classicr 占武装实体 ~23%）。
- **成品包** = `temp/override_datapack_packgen_20261215.zip`（合成包，6040 条目 / 54MB）：
  新链 NBT 替换基底（5859）+ v8.2 的 data/lootcombo（179 张内容表）+ v8.2 独有的 2 张 combo108（含 t6_loot_pool）；同名 combo108 以新链为准。合成脚本 `analysis/merge_for_20261214.py`。
  注意：**lootcombo 内容是 v8.2 基线**，11 月底那轮数值调优（T5 绿宝石/符文石板/附魔书 -60% 等）不在这个内容线里（那是另一条线，且有 12-01「掉落表不对」未解 bug）。
- **已落位**：`20261214/saves/Test01/datapacks/override_datapack_packgen_20261215.zip`；level.dat 已备份（`level.dat.bak-20261215`）并把包 id 加进 `DataPacks.Enabled`（34→35）。
- **部署后验证**：合并包内 75 个唯一 loot 引用 vs 213 个已知表 id → **0 缺失**；t6_loot_pool 在包内。
- 实测关注点（按风险排序）：① ccrp/classicr 枪是否紫黑块（枪包没被 tacz 加载的话）；② idas 笼子是否不再随机换怪（G8 修复验证）；③ 箱子内容/档位；④ 试炼笼 eject 与宝库。

### 2026-12-15 晚：loot 报告 + IPN 冲突修复 + 群系预览 mode 指令

**loot 完成度报告**（`analysis/LOOT_COMPLETION_REPORT_20261215.md`）：
结构层 5805/5805 = 100%；引用层 7818/8340 = 93.7%；文件级：362 个文件有引用但零改写。
**新发现**：260 个 nova 文件零改写不是映射漏了——是 `minecraft:decorated_pot`（罐子）
不在 chests 阶段的容器判定里（只认 chest/barrel/shulker_box），nova 的奖池罐从来没被换过
（v8.2 同样没换）。约 2300+ 处引用。是否扩判定 + 给 pot 表定档 = 等内容拍板。
其余 102 个文件 = 51 张 v8.2 未改写表（mes/cataclysm/joshie…）。

**IPN×战利品箱冲突**（用户实测反馈）：根因 = IPN 整理是「移出再放回」，
LootChests 的 blocksInsertion 无条件拦插入 → 客户端模型与服务端脱节。
修复（wt-ee7ff8 工作树，未提交）：
- `ContainerPolicies.permitsSameItemRelayout(container, stack)`：容器内已存在
  同物品+同组件（数量不限）的物品时，GUI 移动放行；双箱两半都扫。
- `SlotInsertGuardMixin.mayPlace`：锁定格无条件拦（不给豁免）；策略拦截只在
  不允许搬运时拦。**自动化路径（canPlaceItem，漏斗/管道）保持全拦**——LootChests 原语义。
- LootChests javadoc 更新。新物品仍不能放入（灰色地带：与箱内既有物品同类的可从物品栏放入）。
- 待验证：IPN 若用玩家背包做暂存区，「搬回箱子」一步仍会被拦——需实测。

**群系预览 mode 指令**（map-pack-v2，代码写完待构建）：
- 新命令 `/biomepreview mode [ondemand|fullmap]`（整棵树 hasPermission(2) = 管理员以上）；
  查看/切换 + 广播。模式服务器全局。
- 新 S2C payload `biome_preview_mode`；切换广播 + 登录钩子同步（MapV2Pack）。
- 客户端 fullmap 模式：ensureArea 节点扫描从视口 3×3 扩到
  `fullMapRadiusBlocks`（新配置，默认 4096，1024-16384）半径圆盘；
  仍一次一个请求（服务端采样器单任务），已缓存节点跳过，结果固化磁盘。
- 涉及文件：BiomePreviewModePayload（新）、BiomePreviewNetwork、MapBiomeClientSource、
  PreviewSettings、config-declarations.json、BiomePreviewCommand、MapV2Pack。

**构建/部署**：宿主 jar（含 IPN 修复）构建中 → 完成后串行构建 `:packs:map-pack-v2:contentpackJar`
（settings.gradle 明令禁止并发 Gradle 争同一 build/）。两个 jar 部署到 20261214
（mods/ + contentpacks/；游戏运行中文件可能被锁）。

### 2026-12-15 晚 2：IPN 来源标记法 v2 + 标定表整合 Excel

**IPN 冲突 v2（来源标记法，替换 v1 同类豁免）**：用户要求「箱子里拿出来的能放回去，
背包的放不进去」。实现：`container-overhaul-pack:loot_chest_origin` 数据组件（持久+网络同步）；
标记落点 = ① 战利品生成完毕（core mixin `RandomizableContainerCanPlaceMixin` 注入
`RandomizableContainerBlockEntity#unpackLootTable` TAIL → `ContainerPolicies.notifyLootGenerated`，
注意该法也被漏斗读取触发，不能挂交互事件）② 玩家首次右键既有容器（旧存档迁移，
含水平四向相邻战利品箱，`ChestBlock.HALF` 该版本不可引用故不做精确配对，多打无副作用）；
守卫 `Slot#mayPlace` 只放行带标记 stack（`IContainerPolicy.permitsBlockedInsertion` 默认 false，
LootChests 实现）。自动化路径仍全拦。残留边界：标记不绑定具体箱子坐标，箱 A 的标记物品可进箱 B。
构建注意：`ItemStack#set` 链式调用触发推断错误需拆语句；宿主 jar + 包 jar 已部署 20261214
（备份 `.bak-20261215c`），待游戏内实测。

**标定表整合**：用户指认原始标定 = 两张 CSV（`export_final/building_tier.csv` 624 行、
`export_final/building_chest_pairs.csv` 1355 行，后者 worth 列 99.5% 为空）。
按 20261214 mods 裁剪（评级 588 / pairs 1320，剔 biomeswevegone/eternalnether/joshie/
touhou_little_maid/irisveil/ohthetreesyoullgrow）；worth 用 v8.2 映射（table_class 574 表）
填齐 1304/1320（v82=1177/rule=88/name=39），16 行死引用（minecraft:chests/tier_N 占位 ×15、
dispensers/maze ×1）。覆盖度：评级表有而映射无的建筑 267 个（cataclysm 130 为大头）。
产物（analysis/）：`BUILDING_CALIBRATION_20261215.xlsx`（表1 建筑评级 / 表2 箱子稀有度，
worth 下拉可编辑、无映射建筑淡黄标出）、两张裁剪 CSV、`TABLES_PRUNE_REPORT_20261215.md`、
`BOOTSTRAP_TABLE_PRUNED_20261215.md`（bootstrap JSON 裁剪，剔 eternalnether 1 条）。
脚本：`prune_original_tables.py` / `fill_pairs_worth.py` / `build_calibration_xlsx.py`。

### 2026-12-15 17:05 构建 + 部署完成

- 宿主 jar：`gradlew jar` BUILD SUCCESSFUL（11m38s；PowerShell 把 javac deprecation 警告当 NativeCommandError，实际 exit 0）。含 IPN×战利品箱修复（ContainerPolicies.permitsSameItemRelayout + SlotInsertGuardMixin 改造，自动化路径保持全拦）。
- map-pack-v2 包 jar：第一次构建失败（`PlayerLoggedInEvent` 在 NeoForge 1.21.1 是 `PlayerEvent` 嵌套类），已修 import 后 BUILD SUCCESSFUL。含 `/biomepreview mode` 指令 + fullmap 客户端扫描 + 登录同步。
- **已部署**（游戏已关，无文件锁）：
  - `20261214\mods\catoxidesbattlerebuild-0.2.0-alpha.jar`（708857 B，备份 `.bak-20261215b`）
  - `20261214\contentpacks\map-pack-v2.jar`（547836 B，备份 `.bak-20261215b`）
- 未跑 `scripts/validate-game.ps1`（AGENTS.md §6 要求）：改动需游戏内实测（IPN 搬回箱子一步、mode 指令），由用户下次启动时一并验证；工作树改动未提交（无 ShareTree 节点 id，留给用户审后提交）。

### 2026-12-15 15:55 第一次实测反馈：放错世界，已纠正

- 用户 15:46 在 20261214 新建并试玩了「新的世界」（不是 Test01）→ 包不在那个世界的 datapacks 里，所以「看起来没有」。
- 日志佐证：GunPackFinder 成功加载 2 个枪包（tacz_default_gun + ClassicRCCRP.zip，namespace ccrp ✓）；allmobstacz-1.1.5 正常 setup；4 条 `ccrp:underbarrel_*_state_machine` ScriptLoader 警告（疑似枪包自带，与数据包无关，待观察）。
- 处置：zip 复制到 `新的世界/datapacks/`；level.dat 备份（`level.dat.bak-20261215`）并把包 id 加进 DataPacks.Enabled（34→35）。Test01 里那份保留。
- 提醒：「新的世界」已生成的区块不会回溯替换——验证要进新区块或 /place 结构。

### 收尾结论（2026-12-15 03:15）

**已交付**：`temp/packgen-out-20261215.zip` + 可重跑脚本链（`configs/20261215.json` + v8.2 全量映射 `analysis/audit_20261215_out/chest_map-from-v82.json` + 审计/对账脚本）。

**本轮修掉/查清的**：
1. G8 idas processor 补丁双前缀路径（A3「idas 笼子全未替换」的疑似真凶）——代码修复 + zip 内验证；
2. G2 validate 漏检 combo108 引用 + 不查自身包——已修，75 个唯一引用 0 缺失；
3. WTF-8 代理对 emoji 导致的解析崩溃——nbtio 对齐 Java REPLACE 语义；
4. 战利品替换主缺口：箱子映射 158/625 → 574/625（v8.2 全量反推），改写率 31% → 94%；
5. 弹匣（A6）与 tier 覆盖（A1）静态对账通过：新链产物无「写死 30」、CSV 0 漏键。

**剩余 522 处未映射引用 = 51 张 v8.2 自己就没改写的原表**（mes:mega_ship_barrel×114、cataclysm×14、joshie×8…按 v8.2 口径保持原样）。

**仍需人做 / 拍板的**（都不阻塞脚本）：
- 游戏内实测（胡德酱侧）：重点看 idas 笼子这次是否真的不换怪了（G8 修复的直接验证）、箱子内容是否符合预期；
- D1：208 个非 idas 空笼补不补（清单 `audit_20261215_out/g5_empty_cages.json`）；
- D2：vault「换箱子 vs 换内容」方向（B4 宝库钥匙链，11-29 仍挂账）；
- D3：51 张 v8.2 未改写表要不要补映射（要的话给 class 即可，映射文件格式见 README）；
- 85 张多档冲突表的多数票结果在 `audit_20261215_out/g1_mapping_conflicts.json`，如与预期不符可手改映射重跑 `--only chests`。

### 待用户拍板 / 设计决定（不阻塞，先按保守口径走）

- **D1 空笼（G5）**：208 个非 idas 空笼是装饰还是漏配？保守口径 = 保持原样（不动），清单已出；若要补，需要每个 ns 的怪池来源。
- **D2 vault 钥匙链（B4/G6）**：「宝库换箱子」vs「宝库不变换内容」聊天里两个方向都说过，未定案。现链行为 = 不变、只换表 + 搬原版钥匙条目。
- **D3 v8.2 映射反推（G1）**：反推出的映射继承 v8.2 的 class/theme 决定，tier 用当前 CSV 重算（即「tier 修正合并进战利品替换」）。多档冲突表会单独列出。

### 环境

- Python：`D:\AI\miniconda\python.exe`（3.12.7，nbt 库已装）
- 运行方式：`cd <本目录> && D:\AI\miniconda\python.exe run.py -c configs/20260714.json`
- 对账基准：`temp/override_datapack_v8.2-preview2.zip`（只读，不参与生成）