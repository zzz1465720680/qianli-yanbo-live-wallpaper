# 千里烟波 · 青绿水墨长卷（Android 动态壁纸）

一款基于 **Android OpenGL ES 3.0 着色器** 打造的北宋青绿山水竖屏实时动态壁纸应用（`minSdk 31` / Android 12+）。

将锁屏、首页与次页连成同一幅可滑动的青绿长卷，随真实时辰、二十四节气、实时天气与冷暖自然流转，内置配套 **4×2 宋韵水墨时间天气小组件**、**明月夜色调节** 与 **夜泊零点护眼锁屏**。

> **直接体验**：前往 [Releases 页面](https://github.com/zzz1465720680/qianli-yanbo-live-wallpaper/releases) 下载最新 `v1.2.0` APK 安装包即可在 Android 12+ 手机上安装使用。

---

## 实机 GPU 渲染预览

### 昼夜三屏连景（左：锁屏 · 中：首页江舟 · 右：次页松亭石桥）

| 晴昼三屏（Day） | 晴夜三屏（Night） |
| :---: | :---: |
| [![晴昼三屏](showcase/preview-day-3screen.jpg)](showcase/preview-day-3screen.jpg) | [![晴夜三屏](showcase/preview-night-3screen.jpg)](showcase/preview-night-3screen.jpg) |

### v1.2.0 明月与天象单屏细节

| 晴昼首页 | 明月锁屏 | 明月首页（江舟渔灯） | 明月次页（松亭石桥） | 烟雨夜景 |
| :---: | :---: | :---: | :---: | :---: |
| [![晴昼首页](showcase/day-home.png)](showcase/day-home.png) | [![明月锁屏](showcase/night-lock.png)](showcase/night-lock.png) | [![明月首页](showcase/night-home.png)](showcase/night-home.png) | [![明月次页](showcase/night-page2.png)](showcase/night-page2.png) | [![烟雨夜景](showcase/night-rain.png)](showcase/night-rain.png) |

- 动效演示视频：[点击查看 8 秒解锁与左右翻页预览 (`demo-unlock-swipe.mp4`)](showcase/demo-unlock-swipe.mp4)

---

## 核心特性

### 1. 三屏连景与 2.5D 微交互
- **锁屏 → 首页 → 次页连贯运镜**：锁屏聚焦松亭烟波，解锁平滑过渡至首页瀑布孤舟，右滑进入松亭石桥与远山古塔；支持原生桌面偏移与智能手势双模自动衔接，适配澎湃 OS（HyperOS）等不透传壁纸偏移的桌面。
- **三层视差与水面涟漪**：远山、中景长卷、近景松枝芦苇独立视差；支持陀螺仪 2.5D 柔和倾角错动与轻触江面生墨澜涟漪。
- **桌面图标柔雾衬底**：锁屏保持原画清朗，解锁进入桌面后可自动叠加轻微柔雾衬底，提升图标与文字可读性。

### 2. 实时天象、四时与意境试景
- **免费免密钥实时气象**：内置 20 个预设城市并支持全球城市搜索（基于 Open-Meteo 开放接口，无需 API Key），实时同步气温、云量、风速、日出日落及晴/云/雾/雨/雷/雪六种天象。
- **二十四节气与四季色调**：依日期自动计算节气与连续季节相位，春夏秋冬呈现不同山色与粒子生态（微风、细雨、雷电、飞雪、流萤等）。
- **意境试景工坊**：应用内自带实时竖屏预览舞台，提供「月下渔灯」「破晓微光」「江南春雨」「盛夏萤夜」「秋山红叶」「寒江独雪」「烟雨惊雷」等一键意境预设，以及时辰、天象、四时、冷暖滑块。

### 3. 配套 4×2 宋韵时间天气小组件
- 与动态壁纸共享同一份环境与昼夜状态，随画卷昼夜自动切换墨色与月白色排版。
- 展示大字时间、公历、农历、当前城市天气、节气朱文印章与随天象/夜泊变化的四字短句。

### 4. 明月夜色与夜泊（v1.2.0 新增）
- **夜色明度调节**：提供「幽夜（0%）」「明月（60%，默认）」「月华（100%）」三档预设与无级滑块，仅调节夜间画面与月影亮度，不改动系统屏幕亮度。
- **夜泊防熬夜守护（可选开启）**：
  - `23:30` 起江面水纹与云雾逐渐放缓，船灯偏暖；`23:45` 桌面小组件短句转为「夜深宜眠」。
  - `23:55`、`23:59` 发送轻声静音提醒（通话、息屏或已锁屏时自动跳过）。
  - `00:00` 在正在使用手机时触发一次锁屏（通话中暂缓，需用户主动授权设备管理员锁屏策略与精确定时，**仅声明锁屏权限**，卸载前在系统「设备管理应用」中停用即可）。

### 5. HyperOS 锁屏小字昼夜变色（可选）
- 针对澎湃 OS 锁屏次级时钟文字，支持白天自动切深赭色（`#823C26`）、夜间切浅金色（`#FFBB37`）。
- 需通过电脑 ADB 一次性授予 `WRITE_SECURE_SETTINGS` 权限（不授权完全不影响壁纸与其他功能正常运行）：
  ```bash
  adb shell pm grant com.qianli.wallpaper android.permission.WRITE_SECURE_SETTINGS
  ```

---

## 安装与使用

### 方式一：直接安装 APK（推荐）
1. 在本仓库的 [Releases](https://github.com/zzz1465720680/qianli-yanbo-live-wallpaper/releases) 下载 `qianli-yanbo-v1.2.0.apk`。
2. 在 Android 12+ 手机上允许安装未知来源应用并完成安装。
3. 打开 **《千里烟波》**：
   - 点击 **「设为锁屏与桌面壁纸」** 应用动态壁纸；
   - 点击 **「添加 4×2 小组件」** 将水墨天气时钟添加到桌面首页；
   - 点击 **「切换城市」** 选择你所在的城市即可自动同步当地实时天象。

### 方式二：从源码编译
#### 环境要求
- **JDK 17**
- **Android SDK**（`compileSdk = 36`，`minSdk = 31`）
- **Gradle 9.x**（或使用最新版 Android Studio 直接打开本目录）

#### 编译命令
1. 在仓库根目录创建 `local.properties`，指定本地 Android SDK 路径：
   ```properties
   sdk.dir=/path/to/your/android-sdk
   ```
2. 执行构建：
   ```bash
   gradle :app:assembleDebug
   ```
   生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

3. （可选）运行无手机竖屏构图与夜泊回归检查，参见 [checks/README.md](checks/README.md)。

---

## 目录结构

```text
qianli-yanbo-live-wallpaper/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/art/                 # 手机端运行时 WebP 分层画稿、环境/发光遮罩与噪声表
│       ├── java/com/qianli/wallpaper/
│       │   ├── QianliWallpaperService.kt   # 动态壁纸服务（三屏联动、手势接管、陀螺仪）
│       │   ├── data/                       # 实时气象仓库、状态模型、HyperOS 锁屏配色同步
│       │   ├── gl/                         # OpenGL ES 3.0 渲染器、GLSL 着色器与竖屏运镜
│       │   ├── night/                      # 夜泊排程、静音提醒与零点锁屏控制器
│       │   ├── ui/                         # 伴生预览工坊与设置页（MainActivity）
│       │   └── widget/                     # 4×2 宋韵时间天气小组件与农历/水墨图标绘制
│       └── res/                        # 图标、主题、壁纸与小组件声明资源
├── artwork/                            # 原始高清分层 PNG 画稿与生成提示词（PROMPTS.md）
├── showcase/                           # 纯净离屏 GPU 渲染预览图与动效演示视频
├── checks/                             # 竖屏构图与夜泊定时离线回归检查脚本
├── build.gradle.kts / settings.gradle.kts / gradle.properties
├── LICENSE
└── README.md
```

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
