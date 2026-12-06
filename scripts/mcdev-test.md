# 自动测试入口（MCDevBridge）

> 一条命令：`.\scripts\mcdev-test.ps1`
> 断言不在本仓库里 —— 在本仓库之外的工具里（`MCDevBridge-1.21.1\scenarios\*.json`）。
> 本文件只讲「怎么用、边界在哪」，不复制场景内容。

## 1. 它做什么

```
gradlew jar --offline            # 构建当前 worktree 的 jar
      ↓
框架 devrun.ps1 -Instance neoforge-l2 -Scenario cbr-regression.json -Mods <jar>
      ↓ 起真服 → 装探针 + 被测 jar → 跑场景 JSON 的 HTTP 断言 → 取证 → 收尾
结论行 PASS/FAIL + 取证目录 tmp\devrun-neoforge-<时间戳>\summary.md
```

- jar 通过 `-Mods` 复制进**测试服目录的 `mods\`**，不改 `build.gradle`、不 commit、不进依赖。
- 探针 mod（`mcdev_probe`）同理：由框架 `lab/neoforge` 构建，`devrun` 每轮复制。**本仓库不存探针 jar。**
- 脚本自己的日志：`tmp\mcdev-test-<时间戳>.log`（`tmp/` 被 gitignore）。

## 2. 常用参数

| 参数 | 缺省 | 说明 |
|---|---|---|
| `-Scenario` | `cbr-regression.json` | 框架 `scenarios\` 下的文件名，或绝对路径 |
| `-Instance` | `neoforge-l2` | 框架 `instances\<名>.json`；决定游戏端口/探针端口/世界 |
| `-Framework` | `$env:MCDEV_FRAMEWORK` 或兄弟目录 | 框架根 |
| `-NoBuild` | 关 | 跳过 gradlew，用 `build\libs` 里现有 jar |
| `-KeepRunning` | 关 | 跑完不杀服，人工排查用 |
| `-SyncPacks` | 关 | 跑前把 `.server-debug\contentpacks` 同步进实例目录（包更新后用它） |

常用场景：

| 场景 | 断什么 |
|---|---|
| `cbr-regression.json` | mod + 内容包加载、`/quest list` 与任务内容（5 条） |
| `cbr-registry.json` | 已注册内容：core 命名空间的物品、内容包命名空间的方块、`/quest` `/techtree` `/catoxides` 命令（6 条） |
| `gen-l2.json` | 生成的方块/实体断言：`create:` 方块 写入→回读→复原、`catoxidesbattlerebuild:` 生物 summon→find→kill（20 条） |
| `drop-smoke.json` | **实际掉落**：钻石矿破坏掉钻石；带 `LootTable` 的容器破坏时掉出内容（容器本体 + 随机内容，用 `min` 断数量） |
| `container-smoke.json` | 容器内容读取（`/block/container`）：槽位/数量/总量，非容器 400 |
| `vault-smoke.json` | 原版宝库：插 trial_key → 钥匙被吃 → ejecting → 地上刷战利品（需服务端+客户端同时在场） |
| `regression.json` | 框架自身回归（8 条），与本 mod 无关 |

## 3. 端口（这就是「调试端口」的落点）

端口不是脚本常量，是**实例登记**的一对：

| 实例 | 世界 | 游戏端口 | 服务端探针 |
|---|---|---|---|
| `neoforge-l2`（CBR 默认） | 普通（方块可写） | 25568 | 39014 |
| `neoforge-cbr`（快，但只读） | 调试世界 | 25565 | 39011 |
| `neoforge-l1` | 普通（纯原版） | 25567 | 39013 |
| `neoforge-ext-268`（外部 PCL 客户端，21.1.268） | 玩家真实 modpack | — | **39022** |
| `neoforge-ext-268-attach`（同上，只接不起） | 同上 | — | **39022** |

- 客户端探针 39002 是**框架矩阵共用**的，别抢；外部客户端固定 **39022**。
- 换端口 = 改框架的 `instances\<名>.json`，不要写死进本仓库脚本。

## 4. 外部实例（非开发环境）与多 AI 共用

外部客户端（PCL / 官方启动器）比 `gradlew runClient` 快得多（实测 **55 s vs 3.5 min**），
而且跑的就是**生产环境**（真实 modpack、真实加载器版本）——版本兼容性问题只有在这里才复现。

```powershell
# 一次性：把探针装进外部实例（写 mods + config + 安装台账）
cd D:\Software\MC develop pack\MCDevBridge-1.21.1
.\scripts\install-probe.ps1 -Loader neoforge -Side client `
  -Target 'D:\喵喵\PCL\.minecraft\versions\1.21.1-NeoForge_21.1.268' -Port 39022
```

然后**由人用启动器起它**（探针端口从 `config\mcdev-probe.properties` 读，不需要 JVM 参数）。
AI 不负责起、也不许杀 —— AI 的 shell 是后台作业，作业结束会连带杀掉它拉起的客户端。

```powershell
# 任意 AI 接入（只读；-Attach 跳过端口接管、收尾不 /quit）
..\MCDevBridge-1.21.1\scripts\probe.ps1 -Instance neoforge-ext-268-attach -Path /status
..\MCDevBridge-1.21.1\scripts\devrun.ps1 -Instance neoforge-ext-268-attach `
  -Scenario scenarios\client-smoke.json -Attach
```

**多 AI 规则**：39022 同一时刻只对应一个客户端 → 接入串行；所有人一律 `-Attach`，
谁都不许独占或关闭别人的客户端。

版本兼容：探针对 `neoforge` 的版本范围是 `[0,)`、对 `minecraft` 锁 `[1.21.1]`，
实测 **按 21.1.228 编译的探针在 21.1.268 上正常**（client-smoke 6/6）。
做兼容矩阵 = 同一场景分别跑 `neoforge-l2`（228）与 `neoforge-ext-268`（268），比 `summary.md`。

## 5. 排队（实例锁）与一致性

**排队**：devrun 每次跑都拿实例锁 `instances\locks\<实例>.lock.json`，同一实例同一时刻只允许一个测试。

```powershell
# 想排队而不是撞墙
..\MCDevBridge-1.21.1\scripts\devrun.ps1 -Instance neoforge-ext-268-attach `
  -Scenario scenarios\client-smoke.json -Attach -LockWaitSec 120

# 看谁在占 / 手动释放（-KeepRunning 会故意留锁）
..\MCDevBridge-1.21.1\scripts\instance-lock.ps1
..\MCDevBridge-1.21.1\scripts\instance-lock.ps1 -Instance neoforge-l2 -Release
```

- 锁被活人占着 → 立刻报 owner/purpose/已持有秒数；
- 上一轮崩了（同机 pid 不在）→ 自动接管；确认死了可 `-ForceLock`；
- `-KeepRunning` 保留锁；`-NoLock` 只给只读探测。

**一致性**：探针 `/status.startedAt` 是 JVM 启动时间。外部客户端如果 `mods\` 里有比它更新的 jar，
`-Attach` 会警告「这一轮跑的是旧代码；先重启客户端再测」。
所以外部实例的顺序永远是：**装 jar → 重启客户端 → 断言**。

## 6. 五条硬边界（都是实测）

1. **调试世界写不进方块**：`neoforge-cbr` 的 `server.properties` 是
   `level-type=minecraft:debug_all_block_states`，vanilla 的 `Level#setBlock` 直接返回 false
   （`Level.java:216-220`）。要验方块写入必须用 `neoforge-l2`/`neoforge-l1`（普通世界）。
   `server-only.json` 在 `neoforge-cbr` 上失败是预期的。
2. **`/command` 恒返回 `ok:true, result:0`**：命令 200 不是「生效了」。真实效果看 `/log/tail`
   （缓冲只 100 行，命令后立刻读，别加 `waitMs`）或回读世界/注册表。
3. **实体不能一概自动验**：注册表里的 `create:contraption`、`display`、`marker` 这类
   「注册了但 summon 不出来」，自动生成时要排除（生成器有 `-EntityDeny`）。
4. **内容包必须在测试服目录的 `contentpacks\` 里**：本 mod 的 `/quest`、`tech_tree_pack` 等
   是运行时从 `gameDir\contentpacks\` 加载的，不在 `mods\`、也不在 jar 里。少了它不会报「包没加载」，
   而是 `/quest` 变成「Unknown or incomplete command」，断言却只看到「log 里搜不到 test_json_quest」。
   入口脚本会预检并给出 `-SyncPacks` / robocopy 命令（2026-11-30 在 `neoforge-l2` 上实踩）。
5. **断言日志时 `/log/tail` 的 n 要够大**：默认 `n=100`，重 modpack 上一轮命令的输出会被别的日志挤掉，
   表现为假红。`cbr-regression.json` 已改成 `n=500`。

## 7. 加断言 = 在框架加场景，不改本仓库代码

- 新断言写在框架 `scenarios\*.json`（`expect` 支持 `status` / `json` / `contains` / `notContains` / `text`，
  以及 `retry`、`waitMs`、`{{player}}`）。
- 本仓库只保留这一个入口脚本 + 本说明；这样断言只有一份，不会两边漂。
- 只要「注册了、没崩、基本生效」的批量验证：用框架的 `gen-registry-scenario.ps1` 从一次
  `registry.json` 的取证生成场景（方块 place→回读→复原、实体 summon→find→kill）。

## 8. 与 `validate-game.ps1` 的分工

| | `validate-game.ps1` | `mcdev-test.ps1` |
|---|---|---|
| 判据 | 扫日志里的错误标记 | 对运行中的服发 HTTP 并断言字段 |
| 能答的问题 | 「有没有炸」 | 「这个端点/命令/内容对不对」 |
| 需要构建 | 是（runServer/runClient） | 是（jar），但不起 gradle 的 run 任务 |
| 留档 | 只有 latest.log | 每轮 `summary.md` / `results.json` / `server.out` |

两者都要跑：前者覆盖客户端/模型/资源，后者覆盖服务端行为。
