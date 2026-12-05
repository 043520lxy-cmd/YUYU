# 构建余屿

面向需要自行构建的开发者。功能介绍与使用方式见 [README.md](README.md)。

## 环境

- JDK 17
- Android SDK Platform 36、Build-Tools 36.0.0、Platform-Tools
- Gradle 8.14.3，使用仓库内的 wrapper

在 Android Studio 中打开项目，或设置 `JAVA_HOME` 并创建本机 `local.properties`，将 `sdk.dir` 指向 Android SDK。

## 构建

~~~powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleRelease
~~~

Debug 产物位于 `app/build/outputs/apk/debug/`（包含 `arm64-v8a` 与 `x86_64`）。Release 产物位于 `app/build/outputs/apk/release/`，默认只包含 `arm64-v8a`。正式包名为 `com.fengkao.timetable.xinyu`。

## 服务配置和签名

将 `water.properties.example` 复制为 `water.properties`，自行填写饮水平台配置。缺失配置时仍可构建，喝水页提示未配置。真实文件不进入版本管理。

将 `keystore.properties.example` 复制为 `keystore.properties`，填写自己的签名密钥路径和凭据。没有签名密钥时生成未签名 Release 包；发布可安装包需要正式签名。密钥库、密码和本机配置不得提交。

## 离线演示

~~~powershell
.\gradlew.bat :app:assembleDemo
adb install -r app/build/outputs/apk/demo/app-demo.apk
adb shell am start -S -n com.fengkao.timetable.xinyu.demo/com.fengkao.timetable.demo.DemoActivity --es screen profile
~~~

演示包拥有独立 `applicationId`（`com.fengkao.timetable.xinyu.demo`），使用生产界面与虚构数据，移除了联网和蓝牙权限，不会读取正式应用的私有目录。`screen` 可选 `welcome`、`login`、`water`、`water-login`、`shower`、`shower-login`、`profile`，省略时打开课表。演示包请勿作为正式安装包发布。

## Widget 适配

2×2、4×2 是启动器网格规格，实际外形取决于桌面行列与屏幕比例。当前实现按屏幕方向选择宿主宽高；Android 12 及以上对异常偏高的格子限制卡片高度，标准桌面上的正常缩放继续保留；Android 8–11 使用宿主原始尺寸。

## 验证边界

单元测试使用本地模拟服务验证协议与状态处理。模拟器运行不代表真实短信、支付、蓝牙连接或现场开关水成功；发布前应在真机与现场环境上进行相应验证。
