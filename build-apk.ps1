$ErrorActionPreference = "Stop"

# 记账本 APK 构建脚本：复用本机 Android 工具链（项目内 Env，或同级「同学录/Env」）
$projectRoot = $PSScriptRoot
$envCandidates = @(
    (Join-Path $projectRoot "Env"),
    "D:\Projects\同学录\Env"
)
$envRoot = $envCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $envRoot) {
    throw "找不到构建环境 Env（JDK / Android SDK / Gradle）。"
}
$envRoot = (Resolve-Path $envRoot).Path
$androidHome = Join-Path $envRoot "android-sdk"

$env:JAVA_HOME = Join-Path $envRoot "jdk-21"
$env:ANDROID_HOME = $androidHome
$env:ANDROID_SDK_ROOT = $androidHome
$env:GRADLE_USER_HOME = Join-Path $envRoot "gradle"
$env:PATH = "$($env:JAVA_HOME)\bin;$env:PATH"

Push-Location $projectRoot
try {
    .\gradlew.bat --no-daemon assembleDebug
} finally {
    Pop-Location
}

$apk = Join-Path $projectRoot "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $apk)) { throw "APK 构建失败：找不到 $apk" }

$dist = Join-Path $projectRoot "dist"
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$target = Join-Path $dist "记账本-1.0.0.apk"
Copy-Item -LiteralPath $apk -Destination $target -Force
Write-Host "APK 已生成：$target"
