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
| `regression.json` | 框架自身回归（8 条），与本 mod 无关 |

## 3. 端口（这就是「调试端口」的落点）

端口不是脚本常量，是**实例登记**的一对：

| 实例 | 世界 | 游戏端口 | 服务端探针 |
|---|---|---|---|
| `neoforge-l2`（CBR 默认） | 普通（方块可写） | 25568 | 39014 |
| `neoforge-cbr`（快，但只读） | 调试世界 | 25565 | 39011 |
| `neoforge-l1` | 普通（纯原版） | 25567 | 39013 |

- 客户端探针固定 39002 是**框架矩阵共用**的，别抢；将来接 `runClient` 的调试探针另开一段（建议 39021），不要复用 39002。
- 换端口 = 改框架的 `instances\<名>.json`，不要写死进本仓库脚本。

## 4. 四条硬边界（都是实测）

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

## 5. 加断言 = 在框架加场景，不改本仓库代码

- 新断言写在框架 `scenarios\*.json`（`expect` 支持 `status` / `json` / `contains` / `notContains` / `text`，
  以及 `retry`、`waitMs`、`{{player}}`）。
- 本仓库只保留这一个入口脚本 + 本说明；这样断言只有一份，不会两边漂。
- 只要「注册了、没崩、基本生效」的批量验证：用框架的 `gen-registry-scenario.ps1` 从一次
  `registry.json` 的取证生成场景（方块 place→回读→复原、实体 summon→find→kill）。

## 6. 与 `validate-game.ps1` 的分工

| | `validate-game.ps1` | `mcdev-test.ps1` |
|---|---|---|
| 判据 | 扫日志里的错误标记 | 对运行中的服发 HTTP 并断言字段 |
| 能答的问题 | 「有没有炸」 | 「这个端点/命令/内容对不对」 |
| 需要构建 | 是（runServer/runClient） | 是（jar），但不起 gradle 的 run 任务 |
| 留档 | 只有 latest.log | 每轮 `summary.md` / `results.json` / `server.out` |

两者都要跑：前者覆盖客户端/模型/资源，后者覆盖服务端行为。
