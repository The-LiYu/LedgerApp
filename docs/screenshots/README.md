# 截图目录

把 App 截图放在这里，文件名建议：

- `add.png` — 记一笔
- `list.png` — 账单
- `stats.png` — 统计
- `search.png` — 搜索
- `settings.png` — 设置
- `sync-settings.png` — 同步设置

当前截图由 `app/src/test/java/com/ledgerbook/ui/ScreenshotTest.kt` 在 JVM 上用 Robolectric + Roborazzi 渲染生成，使用假数据，不依赖真机：

```bash
./gradlew --no-daemon testDebugUnitTest --tests "com.ledgerbook.ui.ScreenshotTest"
```

根目录 `README.md` 的「截图」表格已指向上述文件。
