# bump-web-version.ps1 -- 统一修改前端版本号（9 个 html + myCloud-web/README.md）
#
# 背景：改过 css/js 后必须同步 bump 9 个 html 里的 ?v=YYYYMMDDx 以及 README 里的版本说明，
#       手工改 70 处容易漏，这里一次改完。
#
# 用法（仓库根目录执行）：
#   powershell -File scripts\bump-web-version.ps1                  # 自动：当天日期 + 末位字母 +1（换天则从 a 开始）
#   powershell -File scripts\bump-web-version.ps1 -Version 20261201a
#   powershell -File scripts\bump-web-version.ps1 -DryRun          # 只统计不写文件
param(
    [string]$Version,
    [string]$WebRoot,
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $WebRoot) { $WebRoot = Join-Path $repoRoot 'myCloud-web' }
if (-not (Test-Path $WebRoot)) { throw "找不到前端目录：$WebRoot" }

$pattern = '\?v=\d{8}[a-z]'
$files = @(Get-ChildItem -Path $WebRoot -Filter '*.html' -File | Sort-Object Name)
$readme = Join-Path $WebRoot 'README.md'
if (Test-Path $readme) { $files += Get-Item $readme }
if ($files.Count -eq 0) { throw "前端目录里没有 html/README，检查 $WebRoot" }

# 1. 统计现有版本号（正常应只有一个）
$counts = @{}
foreach ($f in $files) {
    $text = [System.IO.File]::ReadAllText($f.FullName)
    foreach ($m in [regex]::Matches($text, $pattern)) {
        $v = $m.Value.Substring(3)
        if ($counts.ContainsKey($v)) { $counts[$v]++ } else { $counts[$v] = 1 }
    }
}
if ($counts.Count -eq 0) { throw "没有找到 ?v=YYYYMMDDx 形式的版本号，检查前端文件是否正确" }
$oldVersions = @($counts.Keys | Sort-Object)
if ($oldVersions.Count -gt 1) {
    Write-Warning ("检测到多个版本号：{0}，将统一替换成新版本" -f ($oldVersions -join ', '))
}
$oldLatest = $oldVersions[-1]

# 2. 计算新版本号
if (-not $Version) {
    $today = Get-Date -Format 'yyyyMMdd'
    if ($oldLatest.Substring(0, 8) -eq $today) {
        $next = [char]([int][char]$oldLatest[8] + 1)
        if ($next -gt 'z') { throw "当天字母已用到 z，请用 -Version 手动指定" }
        $Version = $today + $next
    } else {
        $Version = $today + 'a'
    }
}
if ($Version -notmatch '^\d{8}[a-z]$') {
    throw "版本号格式应为 8 位日期 + 1 位小写字母（如 20261201a），当前：$Version"
}
if ($counts.ContainsKey($Version)) { throw "版本号 $Version 已存在，无需 bump" }

# 3. 替换并写回（保持原编码：这些文件都没有 BOM，用无 BOM UTF-8 写回）
$total = 0
foreach ($f in $files) {
    $bytes = [System.IO.File]::ReadAllBytes($f.FullName)
    $hasBom = $bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF
    $text = [System.IO.File]::ReadAllText($f.FullName)
    $count = ([regex]::Matches($text, $pattern)).Count
    if ($count -eq 0) { continue }
    $newText = [regex]::Replace($text, $pattern, ('?v=' + $Version))
    if (-not $DryRun) {
        [System.IO.File]::WriteAllText($f.FullName, $newText, [System.Text.UTF8Encoding]::new($hasBom))
    }
    $total += $count
    Write-Output ("{0,-14} {1,3} 处" -f $f.Name, $count)
}

Write-Output ''
if ($DryRun) {
    Write-Output ("DRY RUN：{0} -> {1}，共 {2} 处（未写文件）" -f $oldLatest, $Version, $total)
} else {
    Write-Output ("完成：{0} -> {1}，共替换 {2} 处" -f $oldLatest, $Version, $total)
    Write-Output '提示：确认无误后执行 git add myCloud-web && git commit'
}
