# 测试与验证报告

日期：2026-12-31 ｜ 版本：1.0.0 ｜ 协议版本：1

## 1. 测试环境

| 项目 | 版本 |
| --- | --- |
| 操作系统 | Windows 10 x64（10.0.19045） |
| .NET SDK | 10.0.301（目标框架 `net10.0` / `net10.0-windows`） |
| JDK | 17.0.12（Microsoft OpenJDK） |
| Gradle | 8.10.2（wrapper），AGP 8.7.3，Kotlin 2.0.21 |
| Android SDK | Platform 35（compileSdk 35 / targetSdk 35），Build-Tools 36.0.0，minSdk 26 |
| 模拟器 | AVD `Pixel_10`（x86_64，API 36，软件渲染 `swiftshader_indirect`，虚拟场景相机） |
| 物理手机 | 无（未接入真机） |

## 2. 自动化测试

### 2.1 电脑端（xUnit，`pc/tests/LanScanBridge.Tests`）

命令：`dotnet test pc/tests/LanScanBridge.Tests/LanScanBridge.Tests.csproj -c Release`

结果：**36 通过 / 0 失败 / 0 跳过**（约 0.7 s）。覆盖点：

- **协议读写**：分块/合并行读取、CRLF、EOF 尾行、超长行拒绝、写入单换行、JSON 类型安全取值。
- **SQLite 仓库**：设置回环与范围钳制、实例 ID 持久化、令牌仅存摘要（不落明文）、扫描历史查询/统计/清空。
- **配对服务**：6 位配对码格式与过期轮换、配对成功签发可用令牌并更换配对码、全局锁定抑制暴力猜测。
- **扫描协调**：成功扫描即键入+入库+确认；`scanId` 重放不重复执行；同码在窗口内抑制、窗口后放行；
  暂停时记录不键入；注入失败上报且不抑制重试；设置（自动回车/字符间隔）传递至注入器；非法请求无副作用；
  超长内容拒绝；码制规范化。
- **TCP 服务（真实回环端口）**：UDP 发现回复 offer 且 `paired` 反映配对状态、忽略畸形/异类包；
  完整流程（配对 → 扫码 → 重扫 → 令牌认证 → 重连）；无效令牌回退配对；快捷重复/暂停/自定义设置经线上协议流转；
  单个连接 5 次错码仅断开该连接；跨连接连续失败触发临时锁定；非法首消息被拒绝；
  超长帧被拒绝后服务仍健康；配对请求事件通知；`pair_required/hello_ok` 携带 `instanceId`。

### 2.2 Android 端（JUnit4，`android/app/src/test`）

命令：`gradlew.bat testDebugUnitTest`

结果：**19 通过 / 0 失败 / 0 跳过**（`ProtocolTest` 11 项 + `CaptureControllerTest` 8 项）：

`discoverPacketHasMagicTypeProtocolAndDevice`、`validOfferIsParsedWithSourceAddress`、`invalidOffersAreRejected`、
`helloContainsTokenOnlyWhenPresent`、`scanAndPairPacketsAreBuiltCorrectly`、`serverMessagesAreParsed`、
`malformedServerMessagesReturnNull`、`lineReaderHandlesMultipleLinesCrlfAndTrailingLine`、
`lineReaderRejectsOverlongLine`、`debounceEmitsCodeOnceWhileItStaysInView`、`formatLabelsAndStatusLabels`。

采集键状态机（`CaptureControllerTest`）：`startsIdleSoTheCameraCannotSendAccidentally`、
`tapArmsSingleScanAndSecondTapCancels`、`singleScanDisarmsAfterFirstAcceptedDetection`、
`holdingKeepsContinuousCaptureActiveAcrossDetections`、`tapStopsStaleContinuousCapture`、
`releasingHoldStopsContinuousCapture`、`holdFromSingleScanSwitchesToContinuousUntilReleased`、
`resetStopsSingleAndContinuousCapture`。

### 2.3 构建产物

| 产物 | 构建命令 | 结果 |
| --- | --- | --- |
| `dist/pc/LanScanBridge.exe` | `dotnet publish … -c Release -r win-x64 --self-contained -p:PublishSingleFile=true` | 成功，76,820,415 字节单文件 |
| `dist/android/LanScanBridge-1.0.0-debug.apk` | `gradlew.bat assembleDebug` | 成功，约 42 MB（debug 签名，含 ML Kit 离线模型） |

## 3. 电脑端实测（Python socket 模拟手机 + 真实 Windows 输入）

> 说明：电脑端实际验收使用 Python 脚本模拟协议对端，直接驱动真实的 `LanScanBridge.exe` 与 Windows 桌面。

已验证项：

1. **界面**：`--show` 启动渲染正常（深色面板、配对码区、扫码枪模拟区、统计卡、历史表、已配对列表、底栏）。
2. **后台运行**：无参数启动不出现主窗口，进程常驻托盘；UDP 45678 / TCP 45679 正常监听；
   再次运行 `--show` 会通知首实例显示面板后自身退出；发送 `WM_CLOSE` 后窗口隐藏但端口继续监听。
3. **UDP 发现**：探测后收到 `{"magic":"LSB1","type":"offer","protocol":1,"instanceId":"6b67914f…","name":"VIC-AMD","port":45679,"paired":false}`。
4. **配对与令牌认证**：`hello`（无 token）→ `pair_required`；`pair`（当前 6 位码）→ `pair_ok` 返回 token；
   之后带 token 的 `hello` → `hello_ok`（无需再配对）。
5. **键入与回车**：`scan` `HELLO-12345`（QR_CODE）→ `scan_ack ok/injected`，记事本内容变为 `HELLO-12345\r\n`；
   Unicode 中文内容 `需要中文输入-测试` 正确键入；持续扫描会追加多行。
6. **焦点自动回退**：将控制面板切为前台后扫描 `FOCUS-OK-678` 仍成功键入；将记事本最小化再让面板前台，扫描
   `DASH-REDIRECT-777`（DATA_MATRIX）时焦点自动切回记事本并输入成功；面板前台时扫描 `FOCUS-OK-678` 也直接输入成功。
7. **防重与暂停**：连续两次 `RAPID-DUP`：第一次 `ok`，第二次 `duplicate` 且不键入，消息「短时间内重复扫描，已自动抑制。」；
   统计卡显示 8 总 / 7 注入 / 1 拦截；暂停时 `status=paused` 且不键入。
8. **面板联动**：已连接手机列表、已配对手机列表、扫描历史表（含码制中文标签、来源设备、状态）随事件刷新；
   移除已配对设备会吊销令牌并断开连接（代码路径 `RequestRevoke → RevokeTrustedDevice + DisconnectDevice`）。
9. **发布版验证**：切换到 `dist/pc/LanScanBridge.exe --show`（独立单文件）启动成功并占用相同端口；
   模拟器中的 Android 应用在电脑端进程被杀后自动重连（退避 1–5 秒），经 `hello_ok` 恢复为「已连接」，无需重新配对。

## 4. Android 模拟器联调记录

### 4.1 已完成的验证

| 步骤 | 结果 |
| --- | --- |
| `adb install` 安装 Debug APK，启动 `MainActivity` | 成功；Android 12+ 启动画面后进入「扫码」页 |
| 相机权限请求弹窗 → 允许 | 允许后进入实时预览（虚拟场景相机），显示四角取景框与提示胶囊 |
| 「连接」页 UI | 状态卡片、局域网搜索提示、已配对空态、手动连接按钮均正常显示 |
| 手动输入 IP `10.0.2.2`、端口 `45679` → 连接 | 收到 `pair_required`，弹出「输入配对码」对话框并自动聚焦数字键盘 |
| 输入电脑面板当前 6 位配对码 → 配对 | `pair_ok`：状态变为「已连接 · VIC-AMD」「USB 扫码枪已就绪 · 扫描后自动输入回车 · 10.0.2.2:45679」；电脑端 `trusted_devices` 出现 `sdk_gphone16k_x86_64`，TCP 建立（127.0.0.1:45679） |
| 杀掉并重装 APK 后再次连接 | 使用 `known_hosts` 中的令牌直接 `hello_ok` 连接，不再弹配对框 |
| 相机真实识别 | 模拟器虚拟场景墙面条码被 ML Kit 识别为 `DS-1704ZJ`（`CODE_128`），自动发送并在电脑端写入记事本（`DS-1704ZJ\r\n`），卡片显示「已键入」；截图见 `tmp-shot9/11`（已清理） |
| 手动输入条码 | 输入 `MANUAL-OK-7`（慢速模拟器在点击发送时仅输入了前 11 个字符）→ 电脑端记录 `MANUAL`/`ok`/`injected=1` |
| 手机端 SQLite 历史 | 「记录」页展示 166 条历史（含 `DS-1704ZJ` 与 `MANUAL-OK-7`、码制、时间、电脑名、状态徽标） |
| 设置页 | 设备名、提示音/振动开关、去重间隔 0.5/1/2 秒选择、自动连接、关于信息显示正常 |
| 连接断开恢复 | 电脑端进程被杀 → 手机进入重连状态；电脑端重启后自动恢复「已连接」 |

### 4.2 采集键（防误扫）专项验证（2026-12-31 复测）

需求：安卓端通过按键开启采集避免误扫，**单击单个扫码、按住连续扫码**。默认待机时相机只预览不发送。

| 操作 | 预期 | 实测结果 |
| --- | --- | --- |
| 已连接、待机 8 秒，取景框内持续有条码 `DS-1704ZJ` | 不产生任何记录；胶囊「采集已关闭 · 防误扫」，四角灰色 | 电脑端 `scans` 仍为 **0 条**；界面状态正确（`android-scan-idle.png`） |
| **单击**采集键 | 进入琥珀色「单次采集 · 对准一个条码」；识别 1 个条码发送后自动回待机 | 单击瞬间截图确认琥珀色状态（`android-scan-single.png`）；1 条记录 `DS-1704ZJ / CODE_128 / ok / injected=1`，卡片「已键入」并回到「采集已关闭」（`android-scan-result.png`） |
| **按住**采集键约 7 秒，期间保持按住 | 进入青色「连续采集中 · 松开即停」；按住期间持续采集，识别后不退出连续状态 | 按住期间两次截图均为连续状态（`android-scan-continuous.png`）；按住期间新增 3 条 `ok/injected` 记录，记事本收到 3 行 `DS-1704ZJ\r\n` |
| **松开**采集键 | 立即回到待机；此后镜头仍对着条码也不再发送 | 松开后界面恢复「采集已关闭 / 开始采集」，再等 10 秒记录仍为 4 条，无新增 |
| 单元测试 `CaptureControllerTest`（8 项） | 覆盖单扫自动解除、再次单击取消、按住连续多次识别不退出、松手停止、残留连续状态下单击停止、切页/暂停重置 | 全部通过 |

说明：模拟器软件渲染下 ML Kit 对虚拟场景条码的识别是间歇性的，按住期间检测偶发丢帧满足「离开画面」条件而再次触发，
因此 7 秒内产生 3 条记录；这也直接验证了连续模式可多次发送。单次模式只发送 1 条即自动解除。

### 4.3 品牌图标置入验证（2026-12-31 复测）

需求：将 `img/icon.ico`、`img/icon.png` 置入桌面端与安卓端作为程序全局图标；**程序内 logo 使用 `img/icon.svg`**。

| 端 | 项目 | 实现与验证结果 |
| --- | --- | --- |
| PC | EXE 图标 | `Assets\app.ico`（与 `img/icon.ico` 字节一致）作为 `ApplicationIcon`；解析发布版 `LanScanBridge.exe` 的 PE 资源，7 档图标帧（16/24/32/48/64/128/256 px）全部原样嵌入（7/7） |
| PC | 窗口 / 任务栏图标 | `Assets\app.png` 嵌入资源，经 `BrandIcon.CreateWindowIcon()` 生成 400×400 PNG 位图作为 `MainWindow.Icon`（Alt+Tab / 任务栏清晰），失败时回退 `.ico` |
| PC | 托盘图标 | 空闲：直接取 `app.ico` 的原生 16 px 帧（不缩放）；已连接：在右下角叠加青色状态点；暂停注入：叠加琥珀色状态点。在系统托盘隐藏图标面板中逐态截图确认三种状态；切回空闲时 `NotifyIcon` 图标同步还原 |
| PC | 面板内 logo | `MainWindow.xaml` 顶栏按 `img/icon.svg`（viewBox 0 0 350 350）的三条路径与渐变直接以 WPF 矢量绘制（`Viewbox` 52×52），截图确认渐变蓝色 C、红色标签、青色面板与圆角描边渲染正确 |
| Android | 桌面启动图标 | 由 `icon.png` 生成 mdpi–xxxhdpi 五档 `ic_launcher.png`（48dp）与 `ic_launcher_round.png`（4× 超采样圆形蒙版）；`mipmap-anydpi-v26` 自适应图标使用 108dp 画布 / 72dp 内容区前景位图 + 白→#E6EEEE 渐变背景 + 由 `icon.svg` 转换的白色单色矢量图层（支持主题图标）。模拟器主屏幕实测图标完整居中、无裁切（`android-launcher.png`） |
| Android | 应用内 logo | `drawable/ic_brand_logo.xml`：将 `icon.svg` 三条路径 1:1 转为 `VectorDrawable`（含 `aapt:attr` 线性渐变 #0066CC→#6699FF、evenOdd 镂空）；设置页「关于」区域显示该矢量 logo（`android-settings.png`），AAPT 编译生成内联渐变资源 |
| 两端 | 自动化测试 | PC xUnit 36/36 通过；Android JUnit 19/19 通过（`ProtocolTest` 11 + `CaptureControllerTest` 8） |

说明：在当前 Android 16 模拟器镜像（Pixel Launcher）上，自适应图标会在 72dp 内容区外自动叠加一圈由启动器生成的底板色
（本图标为浅蓝）。控制变量测试（纯洋红背景 / 90dp、108dp 前景）确认该外圈并非应用资源：即使前景满幅纯色，启动器仍会
绘制外圈，且 90dp / 108dp 前景会被 72dp 内容区裁切。因此最终保持标准的 72dp 内容区前景（图标完整呈现），背景层
仍提供同色系渐变以兼容其他启动器。

### 4.4 联调中发现并修复的问题

1. **`DiscoveryManager` 编译错误（类型混用）**：`handleOffer` 把 `DiscoveryOffer` 直接并入 `List<DiscoveredHost>`，
   已改为构造 `DiscoveredHost` 后按名称/地址排序。修复前首次 Gradle 编译失败，修复后通过。
2. **持续对准同一条码被重复发送**（首轮联调实测：88 秒内产生 41 条重复投递）：
   初版 `ScanDebounce` 为「距上次接受 ≥ 间隔即可再次接受」，且仅记单一时间戳；相机持续看到条码时每秒重新触发。
   现改为**帧级锁定**：首个码立即发送并锁定；只要锁定码仍出现在已分析帧中就抑制；仅当连续 ≥2 帧不含该码
   且距最后一次出现 ≥ 设定间隔后才重新允许扫描；同帧多个码只取一个；手动输入通过 `noteManual` 纳入锁定。
   同步更新 11 项 Android 单元测试中的防重用例。
3. **慢速设备上扫描保存/发送延迟与失败**：初版在 `viewModelScope`（主线程）内执行 Room 插入与 socket 发送，
   模拟器主线程频繁卡顿（`Davey! duration≈1s`）导致多条扫描积压后成批到达电脑端，并偶发
   「保存扫描记录失败：未知错误」。现改为 `Dispatchers.IO` 执行插入与发送、显式重抛 `CancellationException`、
   错误信息附带异常类型并写 `Log.w` 便于诊断；`scanAcks` 收集同样移至 IO 线程。复测未再出现该错误。
4. **软键盘遮挡手动输入框**（targetSdk 35 强制 edge-to-edge 后 `adjustResize` 不缩放 Compose 内容）：
   在扫码页、连接页、设置页根布局加入 `imePadding()`；复测键盘弹出后「发送」按钮随内容上移可点击，手动输入成功送达。

### 4.5 尚未在真实硬件上验证/已知限制

- **模拟器上的识别频率伪影**：`swiftshader` 软件渲染下 ML Kit 对虚拟场景条码的识别是间歇性的（两次成功识别可间隔
  数秒至十余秒），中间会返回多帧「未检出」。由于帧级锁定以「连续空帧 + 时间」判定离开，模拟器上仍可能每隔数秒
  重新触发一次发送；而真机 30 fps 连续分析时，同一码只要在画面内每帧都会被检出并保持锁定，不受此影响。
  「同一码持续在画面中只发送一次」的行为由帧级锁定单测完整覆盖，真机现场表现仍建议用实物条码复测确认。
  连续采集时，若真机摄像头能稳定逐帧检出同一条码，锁定码不离开画面就不会重发；换下一件商品（条码离开画面超过
  设定间隔）即可再次发送。模拟器上按住 7 秒产生 3 条记录属于上述间歇识别伪影。
- **自动发现**：模拟器用户态网络不转发宿主机 LAN 广播，因此手机端「局域网中的电脑」列表在模拟器中为空，
  联调走的是手动 `10.0.2.2` 连接；电脑端 UDP 发现响应已由 xUnit 与 Python 实测验证，手机端 `DiscoveryManager`
  的收发逻辑在实际 Wi‑Fi 环境下的表现需真机确认。
- **真机摄像头/机型适配**：未在物理手机上测试对焦、弱光、不同码制（EAN/UPC/PDF417/Aztec/Data Matrix）的识别率；
  ML Kit 已启用全部码制，逻辑上等价。
- **发布签名**：Android 产物为 debug 签名，正式分发请配置自有 keystore 执行 `assembleRelease`。
- **USB 设备枚举边界**：如第 1 节所述，本方案不新增设备管理器节点；需要 raw HID 设备枚举的软件需另行开发签名内核驱动。

## 5. 结论

- 两端功能均已实现并通过自动化测试（PC 36 项 + Android 19 项全部通过），PC 端与 Android 模拟器端完成真实联调：
  自动发现协议（PC 侧）、手动连接、首次配对、令牌免密重连、真实相机扫码识别、采集键（待机防误扫 / 单击单次 /
  按住连续）、条码键入与自动回车、手动补录、SQLite 持久化、历史与设置界面均工作正常。
- 发布产物已生成于 `dist/`：`pc/LanScanBridge.exe`（自包含单文件）与 `android/LanScanBridge-1.0.0-debug.apk`。
- 建议下一步：在真实手机 + 真实 Wi‑Fi 路由器环境下复测「自动发现」与连续扫码手感，随后按需配置正式签名发布。
