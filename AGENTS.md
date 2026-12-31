# 项目约定（站点盒子 easy-web）

## 版本号与更新记录（必须遵守）

每次改动（加功能、修 bug、改配置）在交付前都要：

1. **递增版本号**：`app/build.gradle.kts` 里的 `versionCode` +1，`versionName` 按语义递增：
   - **默认调末位**（如 0.6.1 → 0.6.2）：修 bug、调圆角/配色/间距等界面微调、改文案、移除某个功能或菜单项、
     改配置。拿不准算不算新功能时，一律调末位。
   - **只有新增一个用户能用的新功能时才调中间位**（如 0.5.1 → 0.6.0），例如新增输入框清空按钮、新增设置页。
2. **记一笔更新记录**：在根目录 `CHANGELOG.md` 的表格顶部新增一行（版本 / versionCode / 日期 / 改动），
   改动写成一句用户能看懂的话。
3. 设置页底部会显示版本号，用户靠它确认手机上装的是不是最新一版——所以版本号必须随每次改动变化。

## 其他

- 运行时的 `sites.json`、`.zcodetemp/`、`.zcode/plans/` 不入库。
- 界面统一浅色系，中文文案集中在 `app/src/main/res/values/strings.xml`。

## 打包与局域网下载链接（用户说「打包」时按此执行）

用户说「打包」时，除构建 APK 外要顺手配一个局域网下载链接：

1. 构建调试包：`./gradlew.bat assembleDebug`（本机 Windows + bash）。
2. 按当前版本号命名并复制到分享目录：
   `mkdir -p ~/.capy/work/apk-share && cp app/build/outputs/apk/debug/app-debug.apk ~/.capy/work/apk-share/webbox-<versionName>.apk`
3. 后台启动局域网 HTTP 服务（自动限时关闭，默认 5~10 分钟）：
   `cd ~/.capy/work/apk-share && timeout 600 python -m http.server 8765 --bind 0.0.0.0`
4. 用 `ipconfig` 取当前以太网 IPv4（如 192.168.1.13），`curl -sI` 验证后把链接
   `http://<IPv4>:8765/webbox-<versionName>.apk` 发给用户，并说明多久后自动失效。
5. 用户明确要求只给本地/局域网链接即可，不需要公网托管（设备不支持公网预览）。
