<#
.SYNOPSIS
  用 MCDevBridge 对**当前 worktree 的构建**跑一遍服务端断言（起真服 → 装探针+被测 jar → 跑场景 → 取证 → 收尾）。

.DESCRIPTION
  这是本仓库对「自动测试」的唯一入口：脚本本身不含断言，断言是框架里的场景 JSON。
  它做四件事：
    1) 在仓库根构建 jar（`gradlew jar --offline`，-NoBuild 可跳过）
    2) 找框架（-Framework / $env:MCDEV_FRAMEWORK / 默认兄弟目录）
    3) 调框架的 devrun.ps1：-Instance <实例> -Scenario <场景> -Mods <刚构建的 jar>
    4) 把输出同时写进 tmp\mcdev-test-<时间戳>.log，退出码沿用 devrun（有 FAIL 就是非 0）

  为什么 jar 走 -Mods 而不是改 build.gradle：测试服是框架自己的目录（不是本仓库的 run\），
  jar 每轮复制进去覆盖，**不需要 commit、也不需要进依赖**。

.PARAMETER Scenario
  场景名（框架 scenarios\ 下的文件名）或绝对路径。默认 cbr-regression.json（mod+内容包加载、/quest）。
  其它常用：cbr-registry.json（已注册内容）、gen-l2.json（生成的方块/实体断言，需普通世界）。

.PARAMETER Instance
  框架实例名（instances\<名字>.json）。默认 neoforge-l2 = CBR modpack + **普通世界**（方块可写）。
  用 neoforge-cbr 会快一点，但那是调试世界，**方块写不进去**（见 scripts\mcdev-test.md）。

.PARAMETER Framework
  框架根目录。缺省 $env:MCDEV_FRAMEWORK，再缺省 D:\Software\MC develop pack\MCDevBridge-1.21.1。

.PARAMETER NoBuild
  跳过 gradlew，直接用 build\libs 里已有的 jar（调场景时省时间）。

.PARAMETER KeepRunning
  跑完不杀服（人工排查用），控制台会打印怎么继续。

.PARAMETER SyncPacks
  跑之前把 .server-debug\contentpacks 同步进实例目录。实例目录缺 contentpacks\ 时本来就会报错；
  这个开关让你一条命令补齐（包更新后也用它）。

.EXAMPLE
  .\scripts\mcdev-test.ps1
  .\scripts\mcdev-test.ps1 -Scenario cbr-registry.json
  .\scripts\mcdev-test.ps1 -Scenario gen-l2.json -NoBuild
#>
param(
    [string]$Scenario = 'cbr-regression.json',
    [string]$Instance = 'neoforge-l2',
    [string]$Framework,
    [switch]$NoBuild,
    [switch]$KeepRunning,
    [switch]$SyncPacks
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot

# ---------------------------------------------------------------- 找框架
if (-not $Framework) { $Framework = $env:MCDEV_FRAMEWORK }
if (-not $Framework) { $Framework = 'D:\Software\MC develop pack\MCDevBridge-1.21.1' }
if (-not (Test-Path -LiteralPath $Framework)) {
    throw "找不到 MCDevBridge 框架：$Framework。用 -Framework 指定，或设环境变量 MCDEV_FRAMEWORK。"
}
$devrun = Join-Path $Framework 'scripts\devrun.ps1'
if (-not (Test-Path -LiteralPath $devrun)) { throw "$Framework 里没有 scripts\devrun.ps1 —— 这不是 MCDevBridge 根目录" }

# ---------------------------------------------------------------- 实例与端口（调试端口就是这里登记的）
$instPath = Join-Path $Framework "instances\$Instance.json"
if (-not (Test-Path -LiteralPath $instPath)) {
    throw "框架里没有实例 '$Instance'（$instPath）。先跑框架的 register-instance.ps1 / provision-instance.ps1，或用 -Instance 指定已有实例。"
}
$inst = Get-Content -LiteralPath $instPath -Raw | ConvertFrom-Json
Write-Host "[mcdev-test] 实例 $($inst.name)：游戏 $($inst.gamePort) / 服务端探针 $($inst.probePort) / 目录 $($inst.dir)"

# ---------------------------------------------------------------- 内容包预检
# 测试服目录必须有自己的 contentpacks\（本 mod 的包是运行时从 gameDir\contentpacks\ 加载的，
# 不在 mods\ 里也不在 jar 里）。少了它，/quest、tech_tree_pack 这些全都"命令不存在"，
# 报出来的却是「log 里搜不到 test_json_quest」—— 一眼看不出根因。
$packDir = Join-Path $inst.dir 'contentpacks'
$packSource = 'D:\Software\MC develop pack\.server-debug\contentpacks'
if ($SyncPacks) {
    if (-not (Test-Path -LiteralPath $packSource)) { throw "-SyncPacks 但找不到包来源：$packSource" }
    Write-Host "[mcdev-test] 同步内容包：$packSource -> $packDir"
    robocopy $packSource $packDir /E /NFL /NDL /NJH /NJS /NP | Out-Null
    if ($LASTEXITCODE -ge 8) { throw "robocopy 失败（exit $LASTEXITCODE）" }
}
if (-not (Test-Path -LiteralPath $packDir)) {
    $jars = if (Test-Path -LiteralPath $packSource) { (Get-ChildItem $packSource -Filter '*.jar' -File | Measure-Object).Count } else { 0 }
    $hint = if ($jars -gt 0) { "`n  可用的包来源：$packSource（$jars 个 .jar）。加 -SyncPacks 自动同步，或手动：`n  robocopy `"$packSource`" `"$packDir`" /E" } else { '' }
    throw "实例目录缺 contentpacks\：$packDir —— 本 mod 的 /quest、tech_tree_pack 等内容都从这里加载，缺了会表现为「命令不存在」。$hint"
}

# ---------------------------------------------------------------- 构建
$jar = $null
if (-not $NoBuild) {
    Write-Host '[mcdev-test] 构建 jar（gradlew jar --offline）…'
    Push-Location $repoRoot
    try {
        # 先把输出整段收下来再判退出码：直接 `& gradlew ... | Select-Object` 时，
        # 一旦 gradle 立刻失败（例如配置缓存失效/离线缺依赖），管道里可能一行都没留下，
        # 报错就只剩「gradlew jar 失败」而没有原因 —— 真踩过一次，查了半天。
        $buildLog = & (Join-Path $repoRoot 'gradlew.bat') jar --offline --console=plain 2>&1
        $buildExit = $LASTEXITCODE
        $buildLog | Select-Object -Last 20 | ForEach-Object { Write-Host "  $_" }
        if ($buildExit -ne 0) { throw "gradlew jar 失败（exit $buildExit）。上面是最后 20 行输出；完整日志用 gradlew jar 直接跑一遍。" }
    } finally {
        Pop-Location
    }
}
$jar = Get-ChildItem -Path (Join-Path $repoRoot 'build\libs\*.jar') -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notlike '*sources*' } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $jar) { throw "build\libs 里没有 jar —— 先跑 gradlew jar，或去掉 -NoBuild" }
Write-Host "[mcdev-test] 被测 jar：$($jar.Name)  $($jar.Length) B  $($jar.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss'))"

# ---------------------------------------------------------------- 场景
if ([System.IO.Path]::IsPathRooted($Scenario)) {
    $scenarioPath = $Scenario
} else {
    $scenarioPath = Join-Path $Framework "scenarios\$Scenario"
}
if (-not (Test-Path -LiteralPath $scenarioPath)) { throw "场景不存在：$scenarioPath" }
Write-Host "[mcdev-test] 场景：$(Split-Path -Leaf $scenarioPath)"

# ---------------------------------------------------------------- 跑
$logDir = Join-Path $repoRoot 'tmp'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$logPath = Join-Path $logDir ("mcdev-test-{0}.log" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
$devrunArgs = @(
    '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $devrun,
    '-Family', 'neoforge',
    '-Instance', $Instance,
    '-Scenario', $scenarioPath,
    '-Mods', $jar.FullName
)
if ($KeepRunning) { $devrunArgs += '-KeepRunning' }

Write-Host ''
& powershell.exe @devrunArgs 2>&1 | Tee-Object -FilePath $logPath
$code = $LASTEXITCODE
Write-Host ''
Write-Host "[mcdev-test] 退出码 $code；日志 $logPath"
if ($code -ne 0) {
    Write-Host '[mcdev-test] 有 FAIL —— 结论行与逐步结果看上面 devrun 打印的「取证」目录里的 summary.md'
    exit $code
}
exit 0
