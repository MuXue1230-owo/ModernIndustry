# 逐个模块运行单元测试。
# Gradle 9.2.1 在这台 Windows 机器上一次性跑多个模块的 test 任务时，会卡在测试进程收尾阶段
#（守护进程与测试 worker 互相等待），单个模块跑则正常。查清原因之前用这个脚本代替 `gradlew test`。
$ErrorActionPreference = "Stop"
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $env:JAVA_HOME = "D:\Program Files\Java\jdk-21.0.10"
}
$modules = "mi-plc", "mi-core", "mi-material", "mi-multiblock", "mi-process", "mi-energy", "mi-logistics", "mi-machines", "mi-neoforge"
$failed = @()
foreach ($m in $modules) {
    Write-Host "== $m"
    & "$PSScriptRoot\..\gradlew.bat" ":${m}:test" --no-daemon --console=plain -q
    if ($LASTEXITCODE -ne 0) { $failed += $m }
}
if ($failed.Count -gt 0) { Write-Host "失败：$($failed -join ', ')"; exit 1 }
Write-Host "全部模块的单元测试通过"
