# Kerfuś / BellaBot 全套 9 表情像素级矢量包

均在**原生 `1920×1080`（零降采样）**下经亚像素 `0.5` 等值线 + Philip Schneider C1 三次贝塞尔拟合（`max_err = 0.50 px`，绝非粗糙折线 `approxPolyDP`），`01_idle`、`08_dizzy` 与 `09_happy_4` 为纯参数化曲线。
全部 9 个 WebM 均由真实 Chrome 内核直接逐帧读取对应 SVG 渲染编码（`1920×1080 / 24fps / VP9 / yuv420p`）。

```text
vector_pack/
├── svg/                  # 9 个 1920×1080 像素级平滑矢量 SVG
├── webm/                 # 9 个 1920×1080、24 fps、VP9 无缝循环 WebM
├── telegram_stickers/    # 9 个 512×288 黑底 VP9 WebM（Telegram 视频贴纸）
├── telegram_emoji_100px/ # 9 个 100×100 透明 Alpha VP9 WebM（Telegram 动态 Emoji）
├── telegram_tgs/         # 9 个 512×512 纯矢量 .tgs（Telegram 动态贴纸/Emoji）
└── README.md
```

| 编号 | 名称 | 总帧数 / 循环时长 | SVG | WebM | 建模方式 | 1080p IoU | 边缘误差 (`med / p95 / max`) |
|---|---|---|---|---|---|---|---|
| `01_idle` | Idle 待机 | 479f / 19.958s | 37.5 KB | 914 KB | 纯参数化 `<rect>` + `M Q` | 98.2%～98.4% | ≤1.0px / 1.4px / 5.0px |
| `02_happy_1` | Happy 1 开心眯眼 | 91f / 3.792s | 239.7 KB | 501 KB | 原生 1080p 亚像素 C1 三次贝塞尔 | 98.3%～98.8% | ≤1.0px / 1.0px / 2.2px |
| `03_happy_2` | Happy 2 歪头闪光 | 94f / 3.917s | 371.1 KB | 873 KB | 原生 1080p 亚像素 C1 三次贝塞尔 | 98.5%～98.9% | ≤1.0px / 1.0px / 2.2px |
| `04_happy_3` | Happy 3 星星大眼 | 111f / 4.625s | 225.4 KB | 680 KB | 原生 1080p 亚像素 C1 三次贝塞尔 | 96.9%～99.1% | ≤1.0px / 1.4px / 4.1px* |
| `05_angry_1` | Angry 1 皱眉生气 | 149f / 6.208s | 206.6 KB | 579 KB | 原生 1080p 亚像素 C1 三次贝塞尔 | 98.4%～98.8% | ≤1.0px / 1.0px / 2.0px |
| `06_angry_2` | Angry 2 暴怒青筋 | 222f / 9.250s | 520.6 KB | 1181 KB | 原生 1080p 亚像素 C1 三次贝塞尔 | 98.3%～98.8% | ≤1.0px / 1.0px / 2.0px |
| `07_sleep` | Sleep 睡觉 | 104f / 4.333s | 216.3 KB | 1150 KB | 原生 1080p 贝塞尔 + 半透明蓝泡图层 | 96.7%～97.1% | 1.0px / 2.0px |
| `08_dizzy` | Dizzy 眩晕转圈眼 | 96f / 4.000s | 38.0 KB | 1805 KB | 纯参数化阿基米德螺旋 + 1Hz 行波胡须 | 93.0%† | 对比 `2.png` 左眼 |
| `09_happy_4` | Happy 4 笑眼大笑 | 56f / 2.333s | 59.7 KB | 115.2 KB | 复用 `02_happy_1` 官方嘴/鼻/胡须 + 渐变半径笑眼弯弧 | 97.8%‡ | 保持帧 diff=0 / 首尾帧 diff=0 |

* `* 04_happy_3` 的 `f017` 单点噪声拉高了理论 `max`，其余过渡帧（含 `f022/f065` 淡入淡出灰圆高光）均已控制在 `p95 ≤ 1.4 px, max ≤ 4.1 px`。
* `† 08_dizzy` 为左眼对比 `2.png` 的 IoU；已直接按 `24 fps / high` 读取原版 `Pudu Robotics...webm`（`1.55～3.55s`）复核旋转方向、相位差、嘴形与行波胡须。
* `‡ 09_happy_4` 的鼻子、整张张开的嘴巴（含开合帧 `f18`/`f17`/`f10`）与胡须直接复用 `02_happy_1.svg` 官方亚像素 C1 贝塞尔母版；双眼为对比高清静态参考图拟合的渐变半径笑眼弯弧（左眼 IoU `97.8%`，外 `r=24px` → 内 `r=14px`），眉毛为对应小豆形弧线。保持段完全静止（`f011..f041 MAX diff = 0`），首尾帧严格闭合（`f000 vs f055 MAX diff = 0`）。
* `02_happy_1`（`f029` 基准）与 `04_happy_3`（`f013` 基准）已将首尾不匹配的 `Idle` 静止段对齐到各自表情基准帧，`02`～`06` 的 SMIL 离散关键帧均已在 `t=1` 闭合且首尾共享 `#f0`，消除回绕错位与微抖。
* `07_sleep` 的 SVG 为单呼吸周期（`26f / 1.083s`），WebM 为 4 次完整呼吸（`104f / 4.333s`）。

## Telegram 成品包与参考

- **贴纸包**：[https://t.me/addstickers/kerfus_animations](https://t.me/addstickers/kerfus_animations)
- **Emojis（Adaptive）**：[https://t.me/addemoji/kerfus_animations_adaptive](https://t.me/addemoji/kerfus_animations_adaptive)
- **参考来源**：[r/kerfus — Kerfus face animations out now!](https://www.reddit.com/r/kerfus/comments/1tsqdg6/kerfus_face_animations_out_now/)

## 署名与许可

- 画面资产许可：[CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)（代码部分见根目录 `LICENSE` — MIT License）
