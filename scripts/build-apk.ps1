$ErrorActionPreference = "Stop"

# 记账本 APK 构建脚本：复用本机共用的 Android 工具链
# JDK / Android SDK 在 E:\Env，Gradle 用户目录在 E:\Env\Data\Gradle
$projectRoot = Split-Path -Parent $PSScriptRoot

$jdkHome = "E:\Env\Languages\Java\jdk-21"
$androidHome = "E:\Env\SDKs\Android"
$gradleHome = "E:\Env\Data\Gradle"

foreach ($path in @($jdkHome, $androidHome, $gradleHome)) {
    if (-not (Test-Path $path)) {
        throw "找不到构建环境 $path（JDK / Android SDK / Gradle 用户目录）。"
    }
}

$env:JAVA_HOME = $jdkHome
$env:ANDROID_HOME = $androidHome
$env:ANDROID_SDK_ROOT = $androidHome
$env:GRADLE_USER_HOME = $gradleHome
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
$ver = (Select-String -Path (Join-Path $projectRoot "app\build.gradle.kts") -Pattern 'versionName\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value
$target = Join-Path $dist "记账本-$ver.apk"
Copy-Item -LiteralPath $apk -Destination $target -Force
Write-Host "APK 已生成：$target"
