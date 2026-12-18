# AGENTS.md

给在本仓库工作的 AI 的常读约束。**本文件只放指针，不抄内容** —— 每条规则的正本在别处；要改规则就改正本，不要改这里。

---

## 0. 工作树分工（2026-11-16）

| 树 | 状态 | 用途 |
|---|---|---|
| `catoxides-battle-rebuild-241`（本仓库，分支 `nf241`） | **活跃** | NeoForge 21.1.241；`run/client/mods` 已装 Sable / Create / JEI。新功能与需要 Sable 的验证都在这里做 |
| `catoxides-battle-rebuild`（221，分支 `Neoforge-1.21.1-map-v2`） | **已弃用，未删除** | 只收尾并提交 221 上遗留的尾巴；不再开新功能 |

- 221 有未完成 / 未提交的尾巴时，**先在 221 做完并提交**，再在 241 继续。
- 例外：221 开发端无法复现 / 验证的改动（例如 Sable —— 221 的 `run/client/mods` 没有 Sable）直接在 241 实现，不为「先 221」绕路。
- **复现与验收以开发端为准**（`gradlew runClient` / `scripts/validate-game.ps1`）；不再维护独立测试端。

---

## 1. 权威分工（谁说了算）

| 问题 | 权威 | 怎么读 |
|---|---|---|
| 需求 / 进度 / 计划 | **ShareTree 计划树**（外部服务） | `GET https://aitree.catoxide.cn/api/tree?outline`（LLM 优化版）。`GET /api/help` 无需鉴权，自描述全部端点 |
| 代码实际形状 | **仓库代码 + git 历史** | 读 `src/`、`contentpacks-source/`；`git log` / `git blame` |
| 设计理念 / 规则正本 | `design/*.md`（见 §3） | 读正本，不凭 ID 猜含义 |

三条硬纪律：

- **ShareTree 是 Yjs CRDT，实时同步给所有在线用户 ⇒ AI 永不写入**（不调 `POST /api/apply`）。只能产出 ops 草稿交人审、人工提交。
- **计划侧与实践侧不一致时，以代码为准出证据，不自行改权威文档。** 状态符号（✅/🔄/⬜）由用户判定。
- **token 不进任何文件**：仓库内、memory 内、commit message 内都不得出现 ShareTree token。

> ⚠️ `design/`、`docs/`、`TASKS.md`、`.scratch/` 全被 `.gitignore` 排除（`.gitignore:53`、`:88-90`、`:57`）。
> 即：规则正本与可跑断言**都没有版本历史**，只存在于这台机器。本文件是唯一 tracked 的规则相关文件。

---

## 2. 禁读 / 禁改

**禁读**（第三方解包与历史垃圾；上下文再大也别读，读了只会改错地方）：
`Deprecated&References/`（默认不读；仅当用户特意提及，或当前任务恰好需要其中某个子目录的内容时按需读取）、`tools/_spark_src/`、`tools/_spark_core/`、`tools/_spark_core_src/`、`tools/spark-core-fork/`、`1/`（含 `com/jme3/bullet`）、`logs/`、`tmp/`、`scratch/`、`runclient_decomp/`、`META-INF/`、`example/`、`contentpacks_staging/`、`.omo/`、任何 `node_modules/`、`build/`、`run/`。

**禁改**：
- `git status` 里已存在的未提交改动 = 用户自己在推进的工作。不顺手改、不 revert、不 stash。
- `contentpacks/`（jar 产物）与 `libs/` 由构建脚本生成 —— 改源，不改产物。
- 内容侧（包里的资源 / JSON）走内容包编辑器（CPE）流程，不手改。

**tracked 但不是权威**：`PROJECT_GUIDE.md`（1088 行）是骨骼/部位系统的**历史设计稿**，含大量代码样例。实际形状以 `src/main/java/.../client/`、`.../server/bodypart/` 的代码为准。

---

## 3. 规则 ID → 正本

代码注释里的规则 ID 正本都在下面两处。**改行为前先读正本。**

| ID | 正本位置 | 管什么 |
|---|---|---|
| R1–R15 | `design/CONTENTPACK_FORMAT.md` 附录 A（可机械检查的规则清单）；附录 B 是证据索引 | 内容包全部纪律 |
| S1–S6（临时脚本） | `design/SCRIPTING_RUNTIME.md`（2026-12-01 临时决议） | 临时包 / 临时功能的 Rhino 脚本：白名单 API、`register()` 前执行、失败隔离、版本锁定、可迁移、可验证；当前脚本清单 §6 |
| 规则 A / 规则 B | 同上 = R4 / R5 | core 不得引包类 |
| F1–F4 | `design/CONTENTPACK_FORMAT.md` §5.1 | 从第一行就写成包的最终形状 |
| S0–S4 | `design/CONTENTPACK_FORMAT.md` §5.2 | 壳子化（core → 包）流程 |
| 版本区间 / 星型依赖 | `design/NATIVE_CONTENTPACK_DEV.md` §4 | `Module-Requires` 语义、包间禁直接版本约束 |
| 包间依赖 / 联动 | `design/PACK_DEPS_AND_LINKAGE.md`（操作手册，2026-10-26） | 硬/软依赖 MANIFEST 键、联动规范 = capability 单路线（注册表/定位器为存量 `todo:deprecated`）、外部 mod 两轴与缺失处置（shutdown+响亮，强制归 FML/CI）、禁令与配方 |
| A7、M0–M7 | `design/CORE_TO_PACK_MIGRATION_GUIDE.md`（A7 在 `:412`，M0–M7 表在 `:348-356`） | 显式注册；迁移阶段 |
| HUD 布局声明契约 | `design/HUD_LAYOUT_INTERFACE.md`（正本在 §2/§3/§5/§7/§12；证据索引 §13） | 元素包 ↔ 布局包：`options()` 配置引用、`resize()` 边角拉伸、轴锁定、缺席语义、变更纪律 |
| REVIEW-L6 | `tools/contentpack-editor/src/core/structureSchema.js`（拒绝 `..` 作目录段） | 路径逃逸 |
| 设计意图入账 | `design/DESIGN_INTAKE.md`（2026-12-18） | 设计意图 / 人的决策与纠正默认写进 `design/`；命名、证据纪律、工作树→主树同步纪律 |

**当前不可执行的规则**：R7（`Module-Requires` 必须带上界）。`ContentPackManifest.verifyCompatibility()` 只 `split(">=")` 且要求 `parts.length == 2`，不支持区间 —— 是 core 能力缺失，不是包违规。别给 R7 加门禁：11 个有 MANIFEST 的包全写裸 `>=`，加了会全红（2026-10-25 实测）。

---

## 4. core ↔ 包 的桥（生产实际用的形态）

**静态注册表 + 接口**，不是 `capability`。

- core 侧：`src/main/java/.../core/combat/SwordAttackHandlers.java`（`register()` `:22` / `isAvailable()` `:28` / `getAll()` `:33`）；同形还有 `ArrowCombatHandlers`、`HurtInterceptors`。接口（`ISwordAttackHandler` 等）住 core。
- 包侧：`contentpacks-source/melee-combat-pack/java/example/contentpack/meleecombat/MeleeCombatPack.java:89-91` —— 三行注册。
- mixin 侧：`src/main/java/.../mixin/SwordAttackMixin.java:25` 遍历 `getAll()`，命中才 `ci.cancel()`（`:27`）；注册表为空 = 原版行为（**R3**，见 `:18` 注释）。

三条 mixin 硬纪律（正本 `CONTENTPACK_FORMAT.md:22`、`:193`、`:229-234`）：

1. **mixin 方法体不得引包类** —— 已实崩 `IllegalClassLoadError`，且不是时序问题。
2. **mixin 只做「查询 + 委托 + 回退」**；机制逻辑（业务分支 / 数值 / 状态机）住包内普通类。
3. **跨 mixin 共享状态住包内普通类**，mixin 只读它。

`capability`（`core/contentpack/Capability.java`）是**包 → 包**机制，别把它当 core↔包 的桥推荐。自 map-pack/sable-base 联动起已有真实使用者（provide `map-pack/.../MapPack.java:67`，consume `sablebase/map/SableMapIntegration.java:34`）；用法口径见 `design/PACK_DEPS_AND_LINKAGE.md`。

类可见性：包由 `core/contentpack/ChildFirstClassLoader.java` 加载，`PARENT_FIRST_PREFIXES`（`:32` 起，主 mod 前缀在 `:55`）决定哪些走父加载器 —— 所以包能看见 core，反向不行。

---

## 5. 内容 vs 机制

- **内容增减**（结构 / 物品 / 方块 / 模型 / 动画）→ 走 **CPE**（`tools/contentpack-editor/`）。
- **机制**（combat / durability / structure / quest 行为）→ 写代码，但**从第一行就按 §3 的形状纪律写成包的最终形状**。别先内联进 mixin 再想着搬：`CONTENTPACK_FORMAT.md:328` 有实证 —— 普通类形态 6 天搬完，mixin 内联那个至今搬不动（搬 = 重写）。
- **临时脚本（Rhino，2026-12-01 临时决议）**：只有临时包 / 临时功能可以用包 jar 根 `scripts/**.js` 做部分实现；永久机制仍按 F1–F4 写 Java / 包。脚本只能经白名单 API（`recipes.remove` / `recipes.replaceInput` / `log`），在 `register()` 之前执行，失败 = 包隔离；Rhino 缺席时用 `ContentPackScripting.ran(id)` 走 native 兜底。正本 `design/SCRIPTING_RUNTIME.md`（S1–S6），新增脚本先登记到它的 §6 清单。

---

## 6. 改完必须跑

| 改了什么 | 跑什么 |
|---|---|
| `src/main/` Java、mixin、包源 | `scripts/validate-game.ps1`（无头启服 + 客户端，扫 log 错误标记）；指定包用 `-Pack <名>` |
| `src/main/` Java、内容包注册 / `/quest` 等**服务端行为** | `scripts/mcdev-test.ps1`（用 MCDevBridge 起真服跑场景断言；结论看取证目录的 `summary.md`）。用法与边界见 `scripts/mcdev-test.md` |
| `tools/contentpack-editor/` | `cd tools/contentpack-editor && npm test`（42 个契约测试文件） |
| 包加载 / 依赖图 / data 预检 | `.scratch/pack-graph-check/`、`.scratch/pack-data-check/`、`.scratch/nesting-check/`（各有 `run-check.ps1`） |
| 包脚本 `scripts/**.js` | `gradlew runGameTestServer`（脚本在包加载时执行；`ContentPackScripting.ran(...)` + 规则生效断言；Rhino 缺席时走 native 兜底） |

**只读校验可以用脚本；写文件一律用 Edit / Write**（要有可见 diff）。不要用 `sed` / `node -e` 改文件。

---

## 7. 证据与数字

- 不编数字。估算标「推算」。每条数据要能给出 `文件:行号`，或命令 + 日期 + 逐字摘录。
- **机械事实归脚本，判断归 AI（带 `file:line`），状态符号归用户。**
- 每个提议标注「一次性 / 永久」。一次性修复要升级成能自动抓同类问题的永久检查。
- review 只产出证据报告（`design/REVIEW_<日期>_<主题>.md`），不批量改权威文档。

---

## 8. commit

前缀用 **ShareTree 节点 id**（形如 `[wd-dgn]`、`[w-mele]`），不是计划书 §号 —— ShareTree 的 id 是独立语义名，与 §号无派生关系。id 从 `GET /api/tree?outline` 取。

---

## 9. 报告与决策边界（2026-12-18 人立）

**人已决定即执行**：人直接说「什么东西有什么问题，改一下」，且问题**查得出来**（可定位）、执行**没有疑义** ⇒ **直接改**，不必先报告等一轮；任一条件不满足（查不出来 / 有执行疑义）落回下面三档。

否则按动作规模与指示明确程度分三档：

1. **小规模更改**：动手前**显式报告原因**（不许只默默思考然后直接改），报告完**立刻动手**，不等批准。
2. **明确指示的调研**：必须显式报告「**查到什么 + 打算做什么**」，**不自动执行**后续动作；方向拿不准时**用提问代替动手**。
3. **要求不明确**：**显式反馈**给人，**由人决策**，不自行脑补口径。

**尾巴默认闭环**：人没有「完成后向 AI 报告」的习惯。AI 给人留的尾巴（待拍板 / 待提交 / 待验证等），人接下来**明确转移话题或不再回应** ⇒ **默认视为人已手动搞定**，不再追问。**AI 提议的后续工作 / 方法，人不再提及 ⇒ 默认否定**，不执行、不再主动提起。确需提醒**最多一次**，到此为止；提醒前可先**静默确认**（查 git log / 文件状态等可观察证据），查得到就不问人；查不到也按闭环处理。

> 逐字来源与上下文见 `design/RECONSTRUCTION_2026-12_决策与改动.md` §3「工作流 / 协作边界」。
