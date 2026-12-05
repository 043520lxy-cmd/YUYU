# 新余学院手机门户自动同步课表实现说明

本文档说明「新余学院课表」如何绕过繁琐的手动 WebView 操作，仅通过**手机综合门户账号 + 密码**完成统一身份认证并自动拉取新版正方教务系统课表，同时保留 WebView 网页导入作为兜底方案。

---

## 1. 背景与痛点

- 新余学院教务系统（`zfjwxt.xyc.edu.cn`）虽然使用新版正方，但直接用门户账号密码无法在其独立登录页通过认证。
- 电脑端门户（`https://ehall.xyc.edu.cn/index`）登录需要图形验证码。
- 手机端综合门户（`https://ehallmobile.xyc.edu.cn/mobile/login`）默认配置为 `picCodeShow: 0`（不开启图形验证码），仅需账号 + 密码即可登录，再通过「统一认证应用 → 教务系统」单点登录进入移动端正方教务。

因此，应用采用**纯 HTTP 模拟手机门户登录 + 单点跳转（SSO）+ 拉取正方移动端 JSON 接口**的方案，实现一键同步与自动刷新。

---

## 2. 整体流程

```mermaid
flowchart TD
    A["用户输入手机门户账号 + 密码"] --> B["POST /api/v4/api/guest/bootstrap<br/>领取访客凭证 X-Guest-Ticket"]
    B -->|code == 20010 需图形验证码| Z["降级提示：打开 WebView 网页导入"]
    B -->|成功| C["3DES-ECB 加密账号、密码、随机密钥"]
    C --> D["POST /api/v4/api/login<br/>携带 Origin / Referer / X-Guest-Ticket"]
    D -->|code == 1111 需短信验证| Z
    D -->|code == 200| E["保存 token / CASTGC / JSESSIONID"]
    E --> F["GET /api/v4/api/app/getApplication<br/>筛选「教务系统」应用并拼装 ticket"]
    F --> G["跟随 302 / 脚本跳转进入 zfjwxt.xyc.edu.cn<br/>自动将 HTTP 升级为 HTTPS"]
    G --> H["读取移动端课表页隐藏字段 xnm_hide / xqm_hide"]
    H --> I["POST xskbcxMobile_cxXsgrkb.html<br/>kblx=2 获取整学期课表，kblx=1&zs=1 获取第1周周一"]
    I --> J["PortalSchedule.parse 解析并写入本地缓存"]
    J --> K["勾选记住密码时：Android Keystore AES-GCM 加密落盘"]
```

---

## 3. 核心模块与实现细节

### 3.1 门户加密与 HTTP 客户端：`XycPortalClient.kt`

路径：`app/src/main/java/com/fengkao/timetable/data/XycPortalClient.kt`

#### 1) 登录参数加密（`PortalCipher`）
与手机门户前端 `reEncrypt` 保持完全一致：
1. 生成 24 位大小写字母+数字的随机对称密钥 `rnd`。
2. 使用 `DESede/ECB/PKCS5Padding`（即 3DES-ECB）分别加密：
   - `loginName` = `3DES(账号, rnd)`（十六进制小写字符串）
   - `passWord` = `3DES(密码, rnd)`
   - `key` = `3DES(rnd, "dc651e062a92599aa1230153")`
3. 组装表单字段 `userDevice`、`loginType=2`、`loginName`、`passWord`、`key` 提交登录。

#### 2) 关键请求头（域名环境识别）
学校门户与统一认证网关会校验请求头中的 `Origin` 与 `Referer` 来识别当前请求属于手机门户环境（`https://ehallmobile.xyc.edu.cn`），缺少这些头会触发服务端报错「服务器无法确定使用域名环境，无法使用统一认证」。因此客户端为每类请求补齐浏览器同款请求头：
- 访客凭证 & 登录接口：`Origin: https://ehallmobile.xyc.edu.cn`、`Referer: https://ehallmobile.xyc.edu.cn/mobile/login`、`X-Requested-With: XMLHttpRequest`
- 应用列表接口：`Origin: https://ehallmobile.xyc.edu.cn`、`Referer: https://ehallmobile.xyc.edu.cn/mobile/third`
- SSO 重定向链：逐跳携带上一跳 URL 作为 `Referer`
- 正方课表接口：`Origin: https://zfjwxt.xyc.edu.cn`、`Referer: https://zfjwxt.xyc.edu.cn/jwglxt/kbcx/xskbcxMobile_cxTimeTableIndex.html`

#### 3) 应用匹配与单点登录（`openTeaching` & `followToTeaching`）
- 调用 `/api/v4/api/app/getApplication` 获取门户应用列表。
- `pickTeachingApp` 按以下优先级挑选教务系统入口：移动端可用（`isMobile` 为 `1` 或 `3`）> 名称精确匹配「教务系统」> 链接含 `zfjwxt`/`jwglxt`，并过滤小程序类型（`hrefType == 4`）。
- `launchUrl` 按门户前端 `openThirdPage` 规则生成起始链接：`hrefType == 5` 直接打开，其他支持类型追加 `?ticket=<token>`。
- `followToTeaching` 使用单次同步专属的内存 CookieJar（`MemoryCookieJar`，不落盘），手动控制重定向（最多 12 跳）：
  - 若门户返回 `http://zfjwxt.xyc.edu.cn/...`，自动升级为 `https://`。
  - 限制所有跳转域名必须属于学校域名（`xyc.edu.cn`）。
  - 同时兼容 HTTP `302` 重定向以及 SSO 中间页常见的 `<meta http-equiv="refresh">` / `window.location.href` / `location.replace` 跳转。
  - 当落地在 `zfjwxt.xyc.edu.cn/jwglxt/...` 且路径不再包含 `login` 时，说明教务会话 Cookie 已建立。

#### 4) 课表拉取（`fetchSchedule`）
- 若落地页 HTML 中没有 `xnm_hide`（例如先落到了教务菜单页），会自动 `GET /jwglxt/kbcx/xskbcxMobile_cxTimeTableIndex.html` 读取当前默认学年 `xnm_hide` 与学期码 `xqm_hide`（`3`=第一学期、`12`=第二学期、`16`=第三学期）。
- `POST /jwglxt/kbcx/xskbcxMobile_cxXsgrkb.html`：
  - `kblx=2&doType=app`：拉取整学期课程列表（`kbList`）、学生信息（`xsxx`）与实践/选修活动（`sjkList`）。
  - `kblx=1&zs=1&doType=app`：拉取第 1 周日期映射（`rqazcList`），提取星期一日期作为学期起始日。
- 组装为与 WebView 脚本 `assets/xyc_schedule.js` 完全一致的 JSON 结构，统一交由 `PortalSchedule.parse` 解析。

---

### 3.2 凭据加密存储与仓库层

- **本地加密**：`app/src/main/java/com/fengkao/timetable/data/local/Crypto.kt`
  - 使用 Android Keystore 生成 256 位 `AES/GCM/NoPadding` 密钥（别名 `timetable_master_key`），明文密码绝不落盘。
- **配置持久化**：`app/src/main/java/com/fengkao/timetable/data/local/SettingsStore.kt`
  - `setPortalPassword(account, passwordEnc)` 保存或清除加密后的门户密码。
  - `recordPortalImport` 在同账号导入时保留已保存密码，切换不同学号时自动清除旧密码。
- **仓库封装**：`app/src/main/java/com/fengkao/timetable/data/ScheduleRepository.kt`
  - `syncWithPassword(account, password, remember, term)` 串联登录、SSO 跳转、拉取课表、入库、课程异动比对（`diffSchedule`）和凭据加密保存。
  - `savedCredential()` 供后续一键刷新或切换未缓存学期时读取并解密本地凭据。

---

### 3.3 状态管理与界面交互

- **ViewModel**：`app/src/main/java/com/fengkao/timetable/ui/MainViewModel.kt`
  - `loginWithPassword(...)`：登录页 / 欢迎引导页直接调用。
  - `refresh(targetTerm)`：检查本机是否已保存加密门户密码——有则静默 HTTP 同步；无则打开 WebView 网页导入。若同步过程中遇到 `PortalSyncException(needsWebImport = true)`（如图形验证码或非常用设备短信验证），自动弹出 WebView 兜底。
  - `selectTerm(term)`：切换学期时若本地无缓存且已存密码，直接按目标学期的 `xnm`/`xqm` 后台拉取，无需人工进网页切换。
  - `clearSavedPassword()`：允许用户随时清除本机保存的门户密码。
- **登录与设置页面**：
  - `app/src/main/java/com/fengkao/timetable/ui/login/LoginScreen.kt`：提供门户账号、密码输入框、显示/隐藏密码、勾选「记住密码，支持下次一键自动同步」，下方保留「改用手机门户网页导入」入口。
  - `app/src/main/java/com/fengkao/timetable/ui/welcome/WelcomeScreen.kt`：复用同一套 `TeachingLoginForm`。
  - `app/src/main/java/com/fengkao/timetable/ui/profile/ProfileScreen.kt`：在「我的 → 同步与数据 → 教务同步设置」中展示当前同步方式（手机门户自动同步 / 网页手动导入），支持手动打开网页导入或清除已保存密码。
- **WebView 兜底**：`app/src/main/java/com/fengkao/timetable/ui/login/PortalImport.kt` 与 `app/src/main/assets/xyc_schedule.js` 保持完整可用，确保在任何风控或门户接口变动场景下依然能正常导入课表。

---

## 4. 测试与联调

测试文件：`app/src/test/java/com/fengkao/timetable/data/XycPortalClientTest.kt`

### 4.1 离线单元测试（MockWebServer）
覆盖 3DES 加密/解密一致性、完整登录→应用列表→SSO 重定向→课表拉取→`PortalSchedule.parse` 解析、`Origin`/`Referer`/`X-Guest-Ticket` 请求头校验，以及错误密码（`1022`）与短信验证降级（`1111`）处理：

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.fengkao.timetable.data.XycPortalClientTest"
```

### 4.2 真实账号联调测试
`XycPortalLiveTest` 默认跳过，本地调试时通过环境变量注入凭据（不写入代码或配置文件）：

```powershell
$env:XYC_PORTAL_ACCOUNT="你的学号"
$env:XYC_PORTAL_PASSWORD="你的门户密码"
.\gradlew.bat :app:testDebugUnitTest --tests "com.fengkao.timetable.data.XycPortalLiveTest" --info
```
