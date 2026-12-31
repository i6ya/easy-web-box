# 站点盒子 (easy-web-box)

仓库地址：

- GitHub：https://github.com/i6ya/easy-web-box
- Gitee：https://gitee.com/i6ya/easy-web-box

一个"**每个网站一个独立登录会话**"的安卓极简浏览器。给常用的后台、管理面板各建一个卡片，登录互不干扰、退出不丢，打开 APP 直接回到上次离开的页面。

## 功能特性

### 会话隔离（核心）
- 每个站点一个独立 WebView Profile：**Cookie / localStorage / 缓存完全隔离**
- 站点之间互不干扰，也不受手机系统浏览器影响
- 登录态持久化在磁盘，重开 APP 不掉线

### 页面状态恢复
- **浏览状态跨进程恢复**：后退/前进历史栈 + 滚动位置落盘，APP 关掉（甚至进程被杀）重开，站点回到离开时的页面，左滑还能一路退回之前走过的每一页
- **保留页面状态**（可选，按站点在编辑弹窗勾选）：切走站点时页面原样暂存（DOM、表单、滚动位置全在），切回来**零刷新**——走什么样来什么样
- **冷启动直达**：退出 APP 时停在哪个站点页面，下次打开直接进到那里；主动退回列表后关闭则落在列表

### 日常操作
- 首页卡片：自定义名称（一眼认出登录身份）+ favicon（抓取失败显示首字母色块）
- **长按卡片拖动排序**（松手保存）；**右上角搜索**按名称/网址实时过滤
- 卡片 ⋮ 菜单：打开 / **重新打开（设置地址）**（覆盖已保存位置，带提示）/ 编辑 / 删除（可连登录数据一起清）
- 浏览页极简顶栏：主页（回站点列表）+ 刷新；网页内后退交给系统左滑手势
- 桌面版 UA 开关、文件上传/下载、`target=_blank` 与 OAuth/扫码登录兼容、加载失败重试
- Material 3 深浅色自适应，界面中文

## 实现原理

| 能力 | 机制 |
|---|---|
| 会话隔离 | `androidx.webkit` 1.15.0 MULTI_PROFILE：`ProfileStore.getOrCreateProfile("site_" + uuid)` + `WebViewCompat.setProfile()`，数据由系统 WebView 自动落盘 |
| 进程内切换不刷新 | keepAlive 站点的 WebView 暂存池（`WebViewPool`），切走 onPause 不销毁，切回复用；内存紧张自动释放 |
| 跨进程状态恢复 | 离站时 `WebView.saveState`（历史栈）序列化落盘（`WebViewState`），进站 `restoreState` 恢复后定位当前页 + 滚动位置 |
| 站点列表 | `filesDir/sites.json`，数组顺序即展示顺序 |

> 页面重新加载的说明：进程被杀后 DOM 无法跨进程存活（Chrome 恢复标签页也是重新加载），
> 但"走到哪、能退回哪、滚到哪、登录态"与离开时一致；进程存活 + 开启保留页面时则完全不刷新。

## 环境要求

- Android 8.0+（minSdk 26，targetSdk 35）
- "Android System WebView" 组件 ≥ Chromium 116（2020 年后的手机基本都满足；过低时 APP 会提示并降级为共享会话）

## 构建

```bash
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk   # 手机连 USB 后
```

- 工具链：JDK 17 / AGP 8.10.1 / Kotlin 2.0.21 / Gradle 8.11.1（已配腾讯分发镜像 + 阿里云 maven 镜像）

## 版本与更新记录

- 版本号在 `app/build.gradle.kts`：`versionCode`（安装升级用，只增）与 `versionName`（显示用）
- **每次改动都要递增版本号，并在 [CHANGELOG.md](CHANGELOG.md) 记一条**，否则不知道手机上的 APK 是不是最新
- 装好后在 **设置页底部** 可看到当前版本（如「版本 0.5.1（build 5）」），对照 CHANGELOG 即可确认是否已更新

## 使用

1. 右下角 **＋** 添加网站：名称自己起（方便认登录身份），网址可省略 `https://`
2. 点卡片进入站点；**长按卡片**拖动排序；卡片右上角 **⋮** 打开菜单
3. 编辑弹窗里可改名、改网址、切换桌面版 UA、勾选"只显示自定义名称"（隐藏网址与网页标题）、"保留页面状态"
4. 某页面卡住想重进？⋮ → **重新打开（设置地址）**，填个起始地址干净地重来

## 目录结构

```
app/src/main/java/com/xnksnmpy/webbox/
├── MainActivity.kt          首页：卡片网格 / 拖动排序 / 搜索 / 添加编辑删除
├── BrowseActivity.kt        浏览页：极简顶栏 + WebView + 状态保存恢复
├── App.kt                   Application：内存紧张时释放暂存页面
├── data/                    Site 模型 / sites.json 存储 / 图标缓存 / Prefs
└── web/                     Profile 隔离 / WebView 配置 / 暂存池 / 状态落盘
```

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
