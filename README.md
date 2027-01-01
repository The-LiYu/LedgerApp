# 记账本（LedgerApp）

[![CI](https://github.com/The-LiYu/LedgerApp/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/The-LiYu/LedgerApp/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/The-LiYu/LedgerApp)](https://github.com/The-LiYu/LedgerApp/releases/latest)
[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#下载安装)

原生 Android 记账 App：Kotlin + Jetpack Compose + Material 3，本地 SQLite 优先，联网时与自建云端 API 双向增量同步。支持应用内检查更新与自动下载安装。

- [下载安装](#下载安装)
- [功能](#功能)
- [截图](#截图)
- [快速开始](#快速开始)
- [文档](#文档)
- [贡献与许可](#贡献与许可)

## 下载安装

- 从 [Releases](https://github.com/The-LiYu/LedgerApp/releases/latest) 下载最新 APK（文件名为 `LedgerApp-v<版本号>.apk`）；Release 页面也提供 ghproxy.net、ghfast.top、gh-proxy.com 三个国内下载加速备选链接。
- 支持 Android 8.0（API 26）及以上；需要开启「允许安装未知来源应用」。
- 新版本由 Release 工作流使用固定 release keystore 签名（v2.3.2 及更早版本为 debug 签名）；新签名首个版本需先卸载旧版才能安装。
- 升级安装会保留本地账目与设置；覆盖安装需要与旧包使用同一签名。
- 应用内更新：启动时自动检查最新 Release 并依次尝试多个 GitHub 加速源下载 APK，失败后回退到 GitHub 原始地址（可在 设置 → 关于 关闭「自动检查更新」或手动检查）。

## 功能

| 页面 | 能力 |
| --- | --- |
| 记一笔 | 左右滑动切换支出/收入；支出/收入切换、分类九宫格（顺序可自定义）、自绘数字键盘、日期（今天/昨天/任意日）、备注；底部栏中间按钮长按语音记账（记账页变为麦克风，按住说一句话，松手立即识别并回填金额/分类/日期/备注，录音/识别有浮窗动画，核对后保存）；保存栏右侧「清除」一键清空金额、分类与备注（不切换收支页）；新增「一句话」文本记账，支持自建服务的可选 AI 分类缓存（原文和账目留在本机）；顶部卡片第一行左右对半：左金额、右备注入口（点击聚焦后在输入法键盘上方填备注，不常驻大输入框），第二行放日期胶囊；空金额时给「上次这个分类记了多少」的一键填入提示；保存后留在本页继续记下一笔 |
| 账单 | 左右滑动换月份；按月份切换、按天分组、当日小计；顶部三格汇总：支出 / 收入 / 上月结余（上月结余按本月 1 号之前的累计结余自动算出，不计入本月收入），其下单独一块「本月剩余」（本月剩余 = 上月结余 + 本月收入 − 本月支出）；设了月预算时显示「还能花多少」进度条（超 80% 变黄、超支变红）；点条目可看详情、编辑、删除（有二次确认）；右上角显示同步状态，点一下可手动同步 |
| 统计 | 左右滑动换月份；本月结余大卡（含上月结转）+ 收入 / 支出 / 上月结余三格；近 6 个月支出走势柱状图 + 环比上月 + 日均；支出/收入分类占比条形图（按分类色板着色）；点某个分类弹出该分类本月全部账目，可编辑/删除 |
| 搜索 | 关键词搜分类/备注，全部/支出/收入筛选；点开可编辑、删除 |
| 设置 | 云端同步状态与手动同步、同步设置（自建服务器 / WebDAV，可测试连接）、月预算、分类管理入口、主题（浅色 / 深色 / 跟随系统）、数据（导出 CSV / 从云端全量重拉）、本地笔数、版本与包名、检查更新与「自动检查更新」开关；分类与月预算跟账目一起同步 |

底部导航：账单 · 统计 · 记一笔（中间大圆）· 搜索 · 设置，整条 58dp，中间按钮 56dp。

## 截图

| 记一笔 | 账单 | 统计 |
| --- | --- | --- |
| ![记一笔](docs/screenshots/add.png) | ![账单](docs/screenshots/list.png) | ![统计](docs/screenshots/stats.png) |

| 搜索 | 设置 | 同步设置 |
| --- | --- | --- |
| ![搜索](docs/screenshots/search.png) | ![设置](docs/screenshots/settings.png) | ![同步设置](docs/screenshots/sync-settings.png) |

## 快速开始

本地调试构建（Windows）：

```powershell
.\scripts\build-apk.ps1
```

其他平台：

```bash
./gradlew --no-daemon assembleDebug
```

产物位于 `app/build/outputs/apk/debug/app-debug.apk`。完整构建、签名与 CI 说明见 [docs/BUILD.md](docs/BUILD.md)。

自建同步后端：把 `server/` 部署到自己的机器，在 App「设置 → 同步设置」填地址与 Token（或改用 WebDAV）。部署步骤见 [docs/DEPLOY.md](docs/DEPLOY.md)，同步协议见 [docs/SYNC.md](docs/SYNC.md)。

## 文档

| 文档 | 内容 |
| --- | --- |
| [docs/SYNC.md](docs/SYNC.md) | 本地数据表、同步策略、WebDAV 快照、安全边界、服务端接口 |
| [docs/BUILD.md](docs/BUILD.md) | 本地构建、测试、正式签名、CI 与下载加速 |
| [docs/DEPLOY.md](docs/DEPLOY.md) | 自建服务器部署、每日备份、管理台（/admin） |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | 源码目录、模块说明、顶层目录与测试 |
| [docs/CHANGELOG.md](docs/CHANGELOG.md) | 版本更新日志 |
| [CONTRIBUTING.md](CONTRIBUTING.md) | 开发环境、提交规范与 PR 流程 |
| [SECURITY.md](SECURITY.md) | 安全漏洞报告与使用提醒 |

## 贡献与许可

欢迎提 Issue 和 Pull Request，流程见 [CONTRIBUTING.md](CONTRIBUTING.md)；安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。

本项目以 [MIT + NO CLAUDE License (MITNC-1.0)](LICENSE) 开源：除 Anthropic, PBC 及其关联方外，其余用户享有 MIT 式许可。
