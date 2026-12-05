<p align="center">
  <img src="design/brand-yuyu/yuyu_logo.png" alt="余屿图标" width="96">
</p>

<h1 align="center">余屿</h1>

<p align="center"><strong>面向新余学院的校园课表与生活服务聚合应用</strong></p>

余屿是一款为新余学院学生打造的 Android 校园聚合应用，集成了课程表同步、学习通通知中心、课程笔记与提醒、校园服务聚合（喝水、洗澡、校园快递、校园地图、充电费、报修、洗衣）以及桌面小组件，所有本地凭据均经 Android Keystore 加密存储。

## 核心功能

### 课程与学习
- **新余学院教务课表同步**：支持使用新余学院手机门户账号密码一键自动同步正方教务课表，同时提供手机门户内置网页导入兜底；课表离线保存在本机，支持多教学楼作息预设、学期周次校准与未排节次课程展示。
- **画布排课与课程管理**：在课表网格上直接点选与拖拽排课，自动检测时间冲突；支持隐藏/恢复教务课程与管理自定义课程。
- **课程笔记与提醒**：在课程详情页记录作业、课堂笔记与考点，支持相册插图及精确闹钟定时提醒，到点发送系统通知直达对应课程。
- **学习通通知中心**：独立登录学习通后自动汇总作业、签到与课程公告，划分为「待办」「课表异动」「通知原文」视图，支持调课公告一键预填改课表与后台定时检查提醒。
- **课程表洞察**：提供课程异动、课时与学分画像、空闲时段分析等本地统计。

### 校园服务聚合
采用「2×4 快捷网格（支持长按拖拽排序）+ 错版瀑布流服务卡片」布局，整合日常高频校园服务：
- **喝水**：支持手机号登录、扫码或编号绑定饮水设备与一键启动。
- **洗澡**：支持账户管理、余额查询、附近蓝牙设备扫描与蓝牙开关水结算。
- **校园快递**：聚合取件信息与通知解析，提供常用取件身份码快捷入口。
- **校园地图**：内置新余学院 2D/3D 校园地图、建筑检索、校内步行路线规划与高德/百度/腾讯地图外部导航拉起。
- **校园洗衣**：支持洗衣机、烘干机与洗鞋机设备查询及洗衣完成本地通知提醒。
- **充电费 / 校园报修**：内置图文指引与服务快捷入口。

### 桌面组件与体验
- **桌面小组件**：提供 2×2「下一节课」、4×2「下一节课 · 今日概览」以及 2×2 喝水/洗澡控制组件。
- **外观与更新**：支持跟随系统 / 浅色 / 深色主题切换，支持应用内检查 [GitHub Releases](https://github.com/043520lxy-cmd/YUYU/releases) 新版本。

## 使用说明

运行环境为 Android 8.0（API 26）及以上。Release 构建默认面向 `arm64-v8a` 设备。

1. 首次打开应用，按「欢迎 → 教务 → 服务 → 偏好 → 完成」完成初始化设置。
2. 输入新余学院手机门户账号密码自动同步课表，或点击「改用手机门户网页导入」，在学校页面打开「统一认证应用 → 教务系统 → 个人课表」后点击顶部「导入学期课表」。
3. 默认采用主教学楼作息，可在「我的 → 课程表设置」中调整上课时间、第一教学周日期与周末显示。
4. 在「我的 → 校园服务账户」中分别管理喝水、洗澡与学习通账户。
5. 长按桌面空白处，在系统组件列表中找到「余屿」，添加所需课表或校园服务组件。

教务密码、学习通凭据与服务令牌均使用 Android Keystore 管理密钥并加密保存在本机，课表与服务请求直连对应官方接口。

## 从源码构建

### 环境要求

以下命令在 Windows PowerShell 中执行，工作目录为项目根目录。

| 项目 | 要求 |
| --- | --- |
| JDK | 17，配置 `JAVA_HOME` 或使用 Android Studio Gradle JDK |
| Android SDK | Android SDK Platform 36、Build Tools 36.0.0、Platform Tools |
| Gradle | 使用仓库内置 Wrapper（8.14.3） |

在 Android Studio 中打开项目，或在本机 `local.properties` 中设置 `sdk.dir`。

### 构建与安装

```powershell
# 运行单元测试
.\gradlew.bat :app:testDebugUnitTest

# 构建调试包（含 arm64-v8a 与 x86_64）
.\gradlew.bat :app:assembleDebug

# 安装到已连接的设备或模拟器
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

应用正式包名为 `com.fengkao.timetable.xinyu`。

### 离线演示包

项目提供独立的 Demo 变体（包名 `com.fengkao.timetable.xinyu.demo`），使用虚构课表与演示状态并移除网络与蓝牙权限：

```powershell
.\gradlew.bat :app:assembleDemo
adb install -r .\app\build\outputs\apk\demo\app-demo.apk
adb shell am start -S -n com.fengkao.timetable.xinyu.demo/com.fengkao.timetable.demo.DemoActivity
```

可通过 `--es screen <name>` 指定启动页（如 `welcome`、`login`、`water`、`shower`、`profile`）。

### 饮水服务与 Release 签名配置

```powershell
Copy-Item .\water.properties.example .\water.properties
Copy-Item .\keystore.properties.example .\keystore.properties
```

按需填写本机 `water.properties`（`API_GATEWAY`、`API_CID`）及 `keystore.properties`（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`），然后执行：

```powershell
.\gradlew.bat :app:assembleRelease
```

输出位于 `app/build/outputs/apk/release/`。真实服务配置、签名凭据及密钥库文件均已加入 `.gitignore`，请勿提交到仓库。

## 项目结构

```text
app/src/main/
├── assets/         新余学院校园地图 GeoJSON、3D 视图资源、门户课表解析脚本与开源许可
├── java/com/fengkao/timetable/
│   ├── data/       教务同步、学习通通知、校园地图、快递、洗衣、饮水、洗澡与本地加密存储
│   ├── notify/     课程笔记精确闹钟提醒
│   ├── ui/         课表、服务聚合中心、个人设置、统计洞察与更新弹窗界面
│   └── widget/     桌面小组件与状态更新
└── res/            余屿图标、字符串、样式与小组件布局
app/src/demo/       离线演示入口与示例数据
app/src/test/       单元测试
design/brand-yuyu/  余屿品牌图标源文件与生成脚本
docs/               发布说明与技术文档
gradle/             Gradle Wrapper 与依赖版本目录
scripts/            发布快照辅助脚本
```

项目基于 Kotlin、Jetpack Compose 与 Material 3 构建，持久化使用 DataStore，后台任务使用 WorkManager，提醒使用 AlarmManager。

## 致谢与说明

本项目部分基础功能（如课表基础架构、学习通通知中心、饮水与洗澡服务模块等）基于开源项目 [有梧（Youwu）](https://github.com/f3ngka0/youwu)（MIT License）进行开发与扩展，在此向原作者及开源社区贡献者致谢。

## 许可证

本项目采用 [MIT License](LICENSE)。第三方开源组件许可详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)，也可在应用内「我的 → 关于 → 开源许可」中查看。
