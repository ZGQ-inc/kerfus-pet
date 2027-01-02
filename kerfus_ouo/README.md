# Kerfuś OuO — 逆向分析与跨端实现（Web + Android APK）

基于对原版 `0u0.ver.1.611.build.35.apk` 的**仅逻辑分析（净室重实现，未复用任何原版代码或美术资源）**，使用 `vector_pack` 自绘/重建的原生 `1920×1080` Kerfuś / BellaBot 矢量表情构建的互动桌面宠物应用（网页版 + 原生签名 Android APK）。

## 目录结构

```text
kerfus_ouo/
├── web/                  # 离线零依赖网页版（双击 index.html 即可直接运行）
│   ├── index.html
│   ├── kerfus-data.js
│   └── app.js
├── android/              # 原生 Kotlin + Jetpack Compose Android 工程（Gradle Kotlin DSL）
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   ├── gradle/libs.versions.toml   # AGP 9.5.3 / Compose BOM 2026.09.00 / DataStore 1.3.0
│   ├── build_apk.ps1               # Gradle assembleRelease + bundleRelease + 扁平化 Split .apks
│   └── app/
│       ├── build.gradle.kts        # compileSdk 37 / minSdk 24 / targetSdk 37 / R8 + 4 ABIs
│       └── src/main/
│           ├── AndroidManifest.xml
│           ├── assets/kerfus_poses.json
│           ├── res/                # 经典/MDY 自适应与单色图标、Monet 色值、shortcuts.xml
│           └── java/com/zgqinc/kerfusouo/
│               ├── MainActivity.kt
│               ├── data/           # Pose JSON 异步仓库 + Jetpack DataStore 设置持久化
│               ├── domain/         # FacePhysicsEngine（无 UI 依赖的状态机与物理常量）
│               └── ui/             # MVVM ViewModel / StateFlow / Compose Canvas / M3 Sheet / Theme
└── README.md
```

## 原版 0u0 v1.611（build 35）逆向分析摘要

- **引擎与打包**：Clickteam Fusion 2.5 Unicode（`PAMU` / `build 296`），`1280×720` 横屏、`60 fps`，核心数据位于未压缩的 `res/MJ.ccn`（`507 KB`），对象句柄 `oiHandle` 按 `^ 28`（`0x1C`）异或混淆。
- **使用扩展**：`Accelerometer`（加速度计）、`MultipleTouch`（多点触控与 `$P` 轨迹识别）、`Android`（常亮、返回键、菜单、外链）、`kcini`（本地 INI 持久化）。
- **3 个场景**：
  - `Main`（168 条事件组）：核心交互循环、眼皮/眨眼/倾斜/摇晃/嘴部拉伸/捏脸/挂机睡眠。
  - `Config`（41 条事件组）：`lock_emotions`、`static_mood`、`disable_mouth_stretching`、`disable_tilt_winking`、`do_sleep`、心情滑条（`0..20`）与隐藏角标 `disable_menu_button`。
  - `Customization`（9 条事件组）：颜色系数预览。
- **关键状态与阈值（折算至物理单位）**：
  - **心情值 `mood`（`0..20`）**：值越小越开心（`≤1` 脸红开心，`≤4` 容易触发开心眯眼，`>10` 变烦躁，`>13` 休息嘴型转为撇嘴，`>20` 触发委屈）。
  - **摇晃眩晕**：`Δ = |Δax|+|Δay|+|Δaz|`（单位 `g`），`Δ > 0.12g` 唤醒并重置空闲计时；`Δ > 1.50g` 摇晃能量 `+2`；`0 < Δ ≤ 0.70g` 衰减 `-1`；能量 `> 15` 触发 `@u@` 眩晕。
  - **倾斜眨眼**：`|ax| ≥ 0.40g` 时闭上对应一侧眼睛。
  - **摸头**：在顶部区域（原版 `x∈(440,840), y<300`）拖拽揉搓，眼皮半垂、每 `250ms` 改善心情，快速抚摸触发开心脸红。
  - **嘴部拉伸与捏脸**：拖拽嘴部弹性缩放，拖拽脸颊左右牵引并触发害羞脸红。
  - **桌面快捷方式（`0x224b`）**：支持 `config`、`do_:D`、`do_grump`、`do_*A*`、`do_blink`、`do_sad`、`do_:(`, `do_:<`、`do_blink2`、`do_cheekysquint`、`do_frown` 与 `disable_menu_button`。

## Kerfuś 版映射与功能

- **实时参数化待机（`idle`）**：基于 `01_idle` 圆角矩形环几何，实时眼神跟随、随机眨眼+弹性回弹、摸头半垂眼+心情提升、戳眼逐级生气（`angry_1` → `angry_2` 脉冲 💢）、点鼻随机开心、嘴部弹性拉伸、脸颊拖拽+腮红、倾斜眨眼、空闲漂移与自动睡觉。
- **精确矢量关键帧（`happy_1` / `happy_2` / `happy_3` / `happy_4` / `angry_1` / `angry_2` / `sleep`）**：直接从 `vector_pack/svg/` 提取的亚像素 C1 三次贝塞尔动作段（`kerfus_poses.json` / `kerfus-data.js`，双端共用）。
- **实时眩晕（`dizzy`）**：纯参数化阿基米德螺旋逆时针旋转（相位差 `180°`）+ `1 Hz` 外传正弦波胡须，响应摇晃传感器、`S` 键或桌面快速左右拖拽。
- **Android 架构（Jetpack Compose，v2.5.0）**：
  - **UI 与状态**：`ComponentActivity` + `enableEdgeToEdge()` + Material 3（`ModalBottomSheet`、关闭 `IconButton`、`FilterChip`、可拖拽 `KerfusSwitch`、连续顺滑 `Slider`、MD3 `MessageBubbleOverlay` 通知气泡），遵循单向数据流 MVVM（`KerfusViewModel` + Application 级共享 `KerfusRuntime` + `StateFlow` + `SharedFlow` + `collectAsStateWithLifecycle()`），随系统语言自动切换 English（默认）与简体中文（`values-zh`）。
  - **系统模式与供电联动**：
    - **桌面主屏幕开关**（默认关闭 `<activity-alias .LauncherHome>`）：开启后自动拉起系统 `ROLE_HOME` / 默认桌面选择器，主屏幕形态下拦截返回键。
    - **充电屏保**：原生 AOSP `KerfusDreamService`（带防烧屏缓慢微移与 OLED 纯黑底），设置项一键跳转系统屏保选择。
    - **屏幕常亮 & 电量联动 & 后台保活**：独立 `keepScreenOn` 控制 `FLAG_KEEP_SCREEN_ON`；电量联动支持插电大笑、满电星星眼、低电生气；`KerfusKeepAliveService`（`specialUse` 静音前台通知）保持 MQTT 常连。
  - **Home Assistant 与 MQTT 3.1.1**：内置零第三方依赖纯 Kotlin MQTT 客户端（TCP/TLS、LWT、QoS 0/1、指数退避重连），自动发布 **MQTT Auto Discovery**（`select` 表情、`number` 心情、`switch` 锁定/常亮/OLED/摇晃/TTS/气泡、`button` 眨眼/眩晕、`sensor` 表情/电量/交互/语音指令、`binary_sensor` 充电）；支持 `<base>/notify/set`（纯文本或 JSON）弹窗气泡与 `<base>/tts/set` 系统 TTS 播报。DataStore 凭据文件已通过 `backup_rules.xml` / `data_extraction_rules.xml` 排除云备份。
  - **语音唤醒与 HA 对话**：基于系统 `SpeechRecognizer` 识别关键词（默认 `hey bella, bella, hey kerfus, kerfus, 小贝小贝, 科夫科夫`，可自定义），通过长期访问令牌（LLAT）调用 `POST <haUrl>/api/conversation/process`，回复显示于 MD3 气泡并可选系统 TTS 播报。
  - **摇晃与倾斜**：按 `display.rotation` 将加速度计重映射至屏幕坐标（兼容横屏双向），经低通滤波分离重力与线性加速度并按时间归一化积分摇晃能量（无关采样率），附带面部轻微惯性晃动反馈；设置菜单提供 **“禁用摇晃眩晕”** 独立开关（默认开启摇晃）。
  - **交互与过渡动画**：直接触控（摸头、嘴部拉伸、捏脸、视线跟随、开关滑动、心情滑条拖动）保持 1:1 零延迟；关闭菜单与切换快捷表情统一走 `sheetState.hide()` 下滑退出（且切表情先即时触发表情反应再下滑收起）；自定义 `KerfusSwitch` 支持点击与横向拖拽（`Animatable` 连续落位 + 跨中点触感）；戳眼/点鼻/唤醒/摇晃眩晕及色块按下/选中态使用快速响应曲线（`0.12s` 三次缓出 / 高刚度弹簧）；主题配色/OLED/开关展开/自动回待机与入睡使用柔和过渡（`0.19s–0.36s`）。
  - **数据与系统集成**：`Jetpack DataStore Preferences` 异步持久化、`Dispatchers.IO` 异步解析 `kerfus_poses.json`、`sensorLandscape` 沉浸式全屏、`FLAG_KEEP_SCREEN_ON`、震动反馈、长按桌面图标快捷表情（`shortcuts.xml`），并配备默认关闭的 **Toast 操作提示开关**。
  - **构建栈**：Gradle `9.8.0` + AGP `9.5.3`（内置 Kotlin `2.2.10`）+ Compose BOM `2026.09.00`（Compose `1.12.1` / Material 3 `1.4.0`），`targetSdk 37`，开启 R8 压缩混淆与资源收缩，并包含 `armeabi-v7a`、`arm64-v8a`、`x86`、`x86_64` 四大架构。
- **独立的 Material You (MDY) 配色、OLED 纯黑与主题图标（Android 12+）**：默认使用固定经典黑白配色与不带 `<monochrome>` 层的经典图标。二者在设置中**完全独立**：
  - **表情与菜单配色**：点击 **“壁纸 / Wallpaper”** 标签即可在固定预设与官方 M3 `dynamicDarkColorScheme` / `dynamicLightColorScheme` 之间平滑切换（不影响桌面图标），选中后会以 `AnimatedVisibility` 展开 **OLED 纯黑背景**开关（`#000000` 纯黑底色 + 深色高对比壁纸强调色，浅色系统模式下同样保持清晰可读）。
  - **主题/单色图标**：独立开关 **“Material You 主题图标”** 控制 `<activity-alias>` 切换 `ic_launcher_classic` 与 `ic_launcher_dynamic`（含 `system_neutral1`/`system_accent1` 与 Android 13+ `<monochrome>` 层）。切换时先落盘 DataStore 并弹出 Toast 提示，随后自动关闭应用以立即生效。
- **Web 快捷键**：`1`–`9` 切换表情、`Space` 暂停/继续、`H` 显隐表情栏、`M` 打开设置、`S` 触发摇晃眩晕、`F` 全屏。

## 构建 Android APK

依赖本地 Android SDK（`platforms/android-37.0` + `build-tools 36.1.0`）、JDK 17/21、Gradle（脚本自动查找 `gradlew.bat`、`PATH` 或本机缓存的 Gradle 9.8.0；通过环境变量 `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD` 传入正式签名，未设置时回退到 `app/debug.keystore`）及可选 `bundletool`（用于导出根目录平铺的 `base.apk` + `split_config.*.apk` 分包 `.apks`）：

```powershell
powershell -ExecutionPolicy Bypass -File .\android\build_apk.ps1
```

## 署名与许可

- 代码许可（`web/*.html`、`web/app.js`、`android/app/src/main/java/**`、`android/*.gradle.kts`、`android/build_apk.ps1`）：[MIT License](../LICENSE)
- 画面资产许可（`kerfus-data.js`、`kerfus_poses.json`、`ic_launcher*.xml` 及 `vector_pack/`）：[CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)
