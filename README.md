# kerfus-pet

Kerfuś / BellaBot 全套 9 表情高清矢量资产包、Telegram 动态贴纸/表情包，以及受 `0u0` 启发制作的跨端互动电子宠物（Web + 原生 Android）。

## 目录结构

```text
kerfus-pet/
├── vector_pack/
│   ├── svg/                    # 9 个原生 1920×1080 像素级平滑矢量 SVG
│   ├── webm/                   # 9 个 1920×1080、24 fps、VP9 无缝循环 WebM
│   ├── telegram_stickers/      # 9 个 512×288 黑底 VP9 WebM（Telegram 视频贴纸）
│   ├── telegram_emoji_100px/   # 9 个 100×100 透明 Alpha VP9 WebM（Telegram 动态 Emoji）
│   └── telegram_tgs/           # 9 个 512×512 纯矢量 .tgs（Telegram Lottie 动态贴纸/Emoji）
├── kerfus_ouo/
│   ├── web/                    # 离线零依赖网页版（双击 index.html 即可运行）
│   └── android/                # 原生 Kotlin + Jetpack Compose Android 工程（M3 / MVVM / DataStore）
├── LICENSE                     # MIT License（代码部分）
├── LICENSE-ASSETS.md           # CC BY-NC-SA 4.0（SVG/WebM/TGS 等画面资产）
└── README.md
```

## 表情预览

<table>
  <tr>
    <td align="center" width="50%">
      <img src="./vector_pack/svg/01_idle.svg" alt="01_idle 待机" width="100%" /><br />
      <sub><code>01_idle</code> · Idle 待机</sub>
    </td>
    <td align="center" width="50%">
      <img src="./vector_pack/svg/02_happy_1.svg" alt="02_happy_1 开心" width="100%" /><br />
      <sub><code>02_happy_1</code> · Happy 1 开心 <code>&gt; &lt;</code></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="./vector_pack/svg/03_happy_2.svg" alt="03_happy_2 歪头 Wink" width="100%" /><br />
      <sub><code>03_happy_2</code> · Happy 2 歪头 Wink</sub>
    </td>
    <td align="center" width="50%">
      <img src="./vector_pack/svg/04_happy_3.svg" alt="04_happy_3 星星眼" width="100%" /><br />
      <sub><code>04_happy_3</code> · Happy 3 星星眼</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="./vector_pack/svg/05_angry_1.svg" alt="05_angry_1 生气" width="100%" /><br />
      <sub><code>05_angry_1</code> · Angry 1 生气</sub>
    </td>
    <td align="center" width="50%">
      <img src="./vector_pack/svg/06_angry_2.svg" alt="06_angry_2 暴怒" width="100%" /><br />
      <sub><code>06_angry_2</code> · Angry 2 暴怒 💢</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="./vector_pack/svg/07_sleep.svg" alt="07_sleep 睡觉" width="100%" /><br />
      <sub><code>07_sleep</code> · Sleep 睡觉</sub>
    </td>
    <td align="center" width="50%">
      <img src="./vector_pack/svg/08_dizzy.svg" alt="08_dizzy 眩晕" width="100%" /><br />
      <sub><code>08_dizzy</code> · Dizzy 眩晕</sub>
    </td>
  </tr>
  <tr>
    <td align="center" colspan="2">
      <img src="./vector_pack/svg/09_happy_4.svg" alt="09_happy_4 笑眼大笑" width="50%" /><br />
      <sub><code>09_happy_4</code> · Happy 4 笑眼大笑</sub>
    </td>
  </tr>
</table>

## 全套 9 表情参数

- `02_happy_1`～`07_sleep` 均在原生 `1920×1080`（零降采样）下以亚像素 `0.5` 等值线 + Philip Schneider C1 三次贝塞尔拟合（`max_err = 0.50 px`），`01_idle`、`08_dizzy` 与 `09_happy_4` 为纯参数化曲线（`09_happy_4` 峰值轮廓由高清静态图变半径三次贝塞尔拟合，动作时序复刻自实拍视频）。
- 全部 9 个 `webm/` 均由 Chrome 内核逐帧渲染对应 SVG 编码导出（`1920×1080 / 24 fps / VP9 / yuv420p`）。
- 详细参数与边缘误差指标见 [`vector_pack/README.md`](./vector_pack/README.md)。

| 编号 | 表情 | 1080p SVG / WebM | Telegram 视频贴纸 (`512×288`) | Telegram Emoji (`100×100` Alpha) | Telegram `.tgs` (`512×512` 60fps) |
|---|---|---|---|---|---|
| `01_idle` | Idle 待机（游移眼神/眨眼/挑眉） | `479f / 19.958s` | `71f / 2.959s` | `71f / 2.959s` | `177f / 2.950s` |
| `02_happy_1` | Happy 1 开心眯眼 `> <` + 吐舌 | `91f / 3.792s` | `71f / 2.959s` | `71f / 2.959s` | `177f / 2.950s` |
| `03_happy_2` | Happy 2 歪头 Wink + 闪光 | `94f / 3.917s` | `71f / 2.959s` | `71f / 2.959s` | `177f / 2.950s` |
| `04_happy_3` | Happy 3 星星大眼 + 吐舌 | `111f / 4.625s` | `71f / 2.959s` | `71f / 2.959s` | `177f / 2.950s` |
| `05_angry_1` | Angry 1 皱眉生气 | `149f / 6.208s` | `71f / 2.959s` | `71f / 2.959s` | `177f / 2.950s` |
| `06_angry_2` | Angry 2 暴怒斜切眼 + 脉冲 💢 | `222f / 9.250s` | `70f / 2.917s` | `70f / 2.917s` | `175f / 2.917s` |
| `07_sleep` | Sleep 睡觉 + 半透明蓝泡 + `Z` | `104f / 4.333s` | `52f / 2.167s` | `52f / 2.167s` | `130f / 2.167s` |
| `08_dizzy` | Dizzy 眩晕螺旋眼 + 1Hz 行波胡须 | `96f / 4.000s` | `70f / 2.917s` | `70f / 2.917s` | `175f / 2.917s` |
| `09_happy_4` | Happy 4 笑眼弯弧 + 张嘴大笑 | `56f / 2.333s` | `56f / 2.334s` | `56f / 2.334s` | `140f / 2.333s` |

## 使用方式

### 1. Telegram 贴纸与自定义表情
已发布的现成合集（点击直接添加）：
- **贴纸包（Video Stickers）**：[https://t.me/addstickers/kerfus_animations](https://t.me/addstickers/kerfus_animations)
- **动态 Emoji 包（Adaptive）**：[https://t.me/addemoji/kerfus_animations_adaptive](https://t.me/addemoji/kerfus_animations_adaptive)

如需自行创建合集，可直接将以下目录中的文件发送给 Telegram 官方 `@Stickers` 机器人：
- **Video Stickers**：[`vector_pack/telegram_stickers/`](./vector_pack/telegram_stickers/)（`512×288` 黑底 VP9 WebM，全部 `< 256 KB`、`≤ 3s`）
- **Custom Video Emoji**：[`vector_pack/telegram_emoji_100px/`](./vector_pack/telegram_emoji_100px/)（`100×100` 透明 Alpha `yuva420p` VP9 WebM，全部 `< 64 KB`、`≤ 3s`）
- **Animated Stickers / Emoji (`.tgs`)**：[`vector_pack/telegram_tgs/`](./vector_pack/telegram_tgs/)（`512×512` `60 fps` 纯矢量 Lottie gzip，原生透明背景，全部 `< 64 KB`、`≤ 3s`）

### 2. Kerfuś OuO 网页版
直接用现代浏览器打开 [`kerfus_ouo/web/index.html`](./kerfus_ouo/web/index.html) 即可离线运行（无需构建或本地服务器）。界面采用 **Material Design 3 + 毛玻璃（Frosted Glass）** 风格：动态主题色联动玻璃态控制栏与设置弹窗、支持横向拖拽切换的 MD3 开关、连续进度条心情滑块、顶层进出场动画（含跨浏览器回退），以及按响应需求分级的表情过渡曲线（触控/戳眼/唤醒快速缓出，自动回待机与入睡柔和过渡）。

- **触控/鼠标互动**：摸额头提升心情并眯眼、戳眼睛逐级生气（`angry_1` → `angry_2`）、点鼻子随机开心、拖动嘴巴弹性拉伸、拖动脸颊捏脸害羞、快速左右拖拽或摇晃设备触发眩晕、空闲自动进入睡觉冒泡、待机时随机偶尔触发 `01_idle.svg` 的 6 段眼神游移与挑眉动画。
- **键盘快捷键**：`1`–`9` 切换表情 · `Space` 暂停/继续 · `H` 显隐表情栏 · `M` 打开设置 · `S` 触发眩晕 · `F` 全屏。
- **设置项**：锁定表情、固定心情、禁用嘴部拉伸、禁用倾斜眨眼、允许挂机睡觉、自动淡出角标、操作提示 Toast 开关（默认关闭）、心情滑条（`0–20`）与 6 套配色预设。

### 3. Kerfuś OuO Android 原生版（Kotlin + Jetpack Compose）
采用主流原生架构重构：**Kotlin + Jetpack Compose + Material 3 + MVVM / `StateFlow` / `SharedFlow` + Jetpack DataStore Preferences + Gradle Kotlin DSL（Version Catalog）**，`compileSdk 37` / `minSdk 24` / `targetSdk 37`（Release 开启 R8 压缩混淆与资源收缩，内置 `armeabi-v7a`、`arm64-v8a`、`x86`、`x86_64` 四大架构），`sensorLandscape` 沉浸式全屏。支持 `withFrameNanos` 驱动的 Compose `Canvas` 矢量渲染、分级过渡动画、加速度计摇晃眩晕、重力倾斜眨眼、震动反馈、**屏幕常亮 / 电量与充电联动**、桌面长按快捷表情（`shortcuts.xml`）、**随系统语言自动切换中/英文（默认 English + `values-zh` 简体中文）**、**相互独立的 Material You (MDY) 壁纸取色（含 OLED 纯黑开关）与主题/单色自适应图标开关**，以及 **桌面主屏幕开关、AOSP 原生 `DreamService` 充电屏保、可选前台保活、零依赖 MQTT 3.1.1（HA 自动发现）、MD3 消息气泡 + 系统 TTS，与关键词语音唤醒联动 Home Assistant 对话 API**。

在已安装 Android SDK（`platforms/android-37.0` + `build-tools 36.1.0`）、JDK 17/21、Gradle（自动查找 `gradlew.bat`、`PATH` 或本机缓存的 Gradle 9.8.0）与可选 `bundletool` 的 Windows 环境下可一键构建签名的 Release `.apk`、`.aab` 及根目录平铺 Split `.apks`（`base.apk` + `split_config.*.apk`；通过 `RELEASE_STORE_FILE`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD` 环境变量指定正式签名）：

```powershell
powershell -ExecutionPolicy Bypass -File .\kerfus_ouo\android\build_apk.ps1
```

## 开源与授权声明（双重许可）

- **代码部分**：采用 [**MIT License**](./LICENSE)。
- **画面与矢量资产部分**（SVG / WebM / TGS 及派生路径数据、应用矢量图标）：采用 [**CC BY-NC-SA 4.0**](./LICENSE-ASSETS.md)，非商业性使用，相同方式共享）。
- **净室说明**：交互状态机设计参考了经典应用 `0u0`（Mike Inel 原作 / elPatrixF 移植）的交互理念，未包含或复用任何第三方 APK 代码或美术资源；本仓库也未包含任何原版机器人视频/图片素材。
- **参考来源**：[r/kerfus — Kerfus face animations out now!](https://www.reddit.com/r/kerfus/comments/1tsqdg6/kerfus_face_animations_out_now/)
