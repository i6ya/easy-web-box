# 项目约定（站点盒子 easy-web）

## 版本号与更新记录（必须遵守）

每次改动（加功能、修 bug、改配置）在交付前都要：

1. **递增版本号**：`app/build.gradle.kts` 里的 `versionCode` +1，`versionName` 按语义递增
   （修 bug 调末位如 0.5.1 → 0.5.2，加功能调中间位如 0.5.1 → 0.6.0）。
2. **记一笔更新记录**：在根目录 `CHANGELOG.md` 的表格顶部新增一行（版本 / versionCode / 日期 / 改动），
   改动写成一句用户能看懂的话。
3. 设置页底部会显示版本号，用户靠它确认手机上装的是不是最新一版——所以版本号必须随每次改动变化。

## 其他

- 运行时的 `sites.json`、`.zcodetemp/`、`.zcode/plans/` 不入库。
- 界面统一浅色系，中文文案集中在 `app/src/main/res/values/strings.xml`。
