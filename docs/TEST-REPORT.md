# 测试与验证报告

日期：2027-01-01 ｜ 版本：1.0.3 ｜ 协议版本：1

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

结果：**42 通过 / 0 失败 / 0 跳过**。覆盖点：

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
- **版本更新（`UpdateTests.cs`，6 项）**：`Compares_dotted_numeric_versions_and_ignores_prefix_and_build_suffix`（语义版本比较，忽略 `v` 前缀与构建后缀）、`Parses_update_metadata`（元数据字段解析）、`Rejects_metadata_without_required_fields`（缺 `platform/version/url/sha256` 拒绝）、`Check_returns_an_update_only_when_the_published_version_is_newer`（同版本 / 旧版本不提示更新）、`Download_verifies_sha256_and_reports_progress`（下载落盘、校验 SHA-256、进度回调）、`Download_rejects_wrong_hash_and_non_https_url`（哈希不符删除文件并报错、拒绝非 HTTPS 地址）。

### 2.2 Android 端（JUnit4，`android/app/src/test`）

命令：`gradlew.bat testDebugUnitTest`

结果：**40 通过 / 0 失败 / 0 跳过**（`ProtocolTest` 11 项 + `CaptureControllerTest` 11 项 + `UpdateTest` 3 项 + `MultiCodeTest` 15 项）：

`discoverPacketHasMagicTypeProtocolAndDevice`、`validOfferIsParsedWithSourceAddress`、`invalidOffersAreRejected`、
`helloContainsTokenOnlyWhenPresent`、`scanAndPairPacketsAreBuiltCorrectly`、`serverMessagesAreParsed`、
`malformedServerMessagesReturnNull`、`lineReaderHandlesMultipleLinesCrlfAndTrailingLine`、
`lineReaderRejectsOverlongLine`、`debounceEmitsCodeOnceWhileItStaysInView`、`formatLabelsAndStatusLabels`。

采集键状态机（`CaptureControllerTest`，11 项）：`startsIdleSoTheCameraCannotSendAccidentally`、
`tapArmsSingleScanAndSecondTapCancels`、`singleScanDisarmsAfterFirstAcceptedDetection`、
`holdingKeepsContinuousCaptureActiveAcrossDetections`、`tapStopsStaleContinuousCapture`、
`releasingHoldStopsContinuousCapture`、`holdFromSingleScanSwitchesToContinuousUntilReleased`、
`holdForFiveSecondsLocksContinuousCaptureAcrossReleaseAndDetections`（按住满 5 秒锁定，松手与后续识别都不解除）、
`tappingLockedContinuousCaptureUnlocksToIdle`（锁定态单击解除回待机）、`onlyAHeldContinuousCaptureCanBeLocked`（仅连续态可进入锁定）、
`resetStopsSingleContinuousAndLockedCapture`（切页 / 退后台 / 断连复位含锁定态）。

版本更新（`UpdateTest`，3 项）：`comparesDottedNumericVersions`、`parsesUpdateMetadata`、`rejectsMetadataWithoutRequiredFields`。

多码冻结选择（`MultiCodeTest`，15 项）：`pickerKeepsTheFrameWithTheMostRecognisedCodes`（连拍中码数量更多的帧替换当前最佳）、`pickerPrefersLargerDetectionAreaWhenCodeCountTiesAndSnapshotsOnlyImprovements`（码数相同时识别框总面积更大者胜出，且只为更优帧调用像素快照）、`pickerIgnoresSingleCodeAndDuplicateFrames`（单码 / 无框 / 重复读数不入选、不取快照）、`pickerFinishesOnMaxWaitAndKeepsTheFirstOfEqualFrames`（达到等待上限结束、同分保留先到帧）、`chooserFreezesCandidatesAndStaysUntilClosed`（冻结候选去重、保留首读识别框、box-less 忽略）、`chooserWithFewerThanTwoUsableCodesStaysInactive`、`chooserCloseResetsEverything`（关闭后清空候选并复位画面比例）、`scorePrefersMoreCodesThenLargerArea`（评分规则：≥2 个码才计分，码数优先、面积其次）、`boxMappingMatchesCentreCroppedPortraitPreview`（竖屏 1080×2000 `ContentScale.Crop` / `FILL_CENTER` 坐标换算）、`boxMappingFillsWidthForALandscapePreview`、`boundingBoxNormalisationClampsAndSkipsDegenerateRects`（识别框归一化、裁剪与退化矩形过滤）、`debounceReportsWhileALockedCodeIsStillInView`（持续在画面中的已选码保持抑制，并暴露 `heldCode` 供相机分析器跳过多码冻结）、`singleCodeGateHoldsTheFirstLoneFrameUntilAConfirmationFrame`（单码帧先被暂存，经后续帧确认后才上报最新帧）、`singleCodeGateKeepsWaitingUntilTheConfirmationTimeElapses`（确认需同时满足至少 2 帧且 ≥120 ms，快速帧流下也要等够时间）、`singleCodeGateDropsPendingFrameOnReset`（多码帧 / 采集停止时丢弃暂存单码帧，重新计确认窗口）。

### 2.3 构建产物

| 产物 | 构建命令 | 结果 |
| --- | --- | --- |
| `dist/pc/LanScanBridge.exe` | `dotnet publish … -c Release -r win-x64 --self-contained -p:PublishSingleFile=true` | 成功，76,739,240 字节单文件；文件版本 1.0.1.0，SHA-256 `74b1bbb2fa401e6e2c07a9afc4eb77ae3c83100a685ab60a04115b266956c76c` |
| `dist/android/LanScanBridge-1.0.1-debug.apk` | `gradlew.bat assembleDebug`（`scripts\build-android.ps1`） | 成功，41,524,065 字节（debug 签名，含 ML Kit 离线模型）；versionCode 2 / versionName 1.0.1，SHA-256 `38bbaf0f01144120ba97d94acd15475577e4cd7991faacb5960fd390441be901` |
| `dist/pc/LanScanBridge.exe`（1.0.2 发布版） | `scripts\build-pc.ps1` | 成功，76,744,377 字节单文件；文件版本 1.0.2.0，SHA-256 `3e672284bf2cda12a3f3264f548fc1e533d4edb4e81f41a1eda1ed92f9aafdf7`；xUnit 42/42 通过 |
| `dist/android/LanScanBridge-1.0.2-debug.apk` | `scripts\build-android.ps1` | 成功，41,366,797 字节；`aapt dump badging` 确认 versionCode 3 / versionName 1.0.2；SHA-256 `b7233f792ce18effae7f856a8784678b9bfe3e3a447353313d3bbb5e9ad44aa7`；JUnit 25/25 通过 |
| `dist/pc/LanScanBridge-1.0.3.exe`（1.0.3 发布版） | `scripts\build-pc.ps1` | 成功，76,744,371 字节单文件；文件版本 1.0.3.0，SHA-256 `41a1d10ac453387dd1c5b0e2806d64d8120741b4cd2ba036f9b6ab34c193ea2c`；xUnit 42/42 通过（与 1.0.2 功能一致，仅同步版本号） |
| `dist/android/LanScanBridge-1.0.3-debug.apk`（1.0.3 发布版） | `scripts\build-android.ps1`（`gradlew.bat testDebugUnitTest assembleDebug`） | 成功，41,400,564 字节；`aapt dump badging` 确认 versionCode 4 / versionName 1.0.3；SHA-256 `444fa7b78d655049b02deef5129a7be723e11612617e0f2a31517ea5fa17cf79`；JUnit 40/40 通过（含多码冻结选择与单码确认窗口 `SingleCodeGate`） |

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

### 4.2 扫码键（防误扫）与 5 秒锁定专项验证（2026-12-31 复测）

需求（1.0.1 更新）：安卓端采集键文案改为「**扫码**」，**按住 5 秒自动锁定为连续扫码**，**锁定状态下单击即为解除锁定**；默认待机时相机只预览不发送。

| 操作 | 预期 | 实测结果 |
| --- | --- | --- |
| 已连接、待机 8 秒，取景框内持续有条码 `DS-1704ZJ` | 不产生任何记录；胶囊「采集已关闭 · 防误扫」，四角灰色 | 电脑端 `scans` 无新增；界面状态正确，按钮文案「扫码 / 单击单扫 · 按住连扫 · 5 秒锁定」（`android-scan-idle.png`） |
| **单击**「扫码」键 | 进入琥珀色「单次采集 · 对准一个条码」；识别 1 个条码发送后自动回待机 | 录屏抽帧确认琥珀色状态（`android-scan-single.png`）；电脑端 `scans` 新增 1 条 `DS-1704ZJ / CODE_128 / ok / injected=1`，界面卡片「已键入」并自动回到「采集已关闭」（`android-scan-result.png`） |
| 按住 1 秒（未满 5 秒） | 进入青色「连续采集 · 松开停止」 | 截图与控件文本确认为「连续采集 · 松开停止」/ 按钮「连续采集中 · 松开即停 / 按住满 5 秒自动锁定连续扫码」（`android-scan-continuous.png`） |
| 继续按住满 5 秒（仍不松手） | 自动转为锁定态「连续扫码已锁定 · 单击解除」，并有一次明显触感反馈 | 按住约 6 秒截图确认为「连续扫码已锁定 · 单击解除」/ 按钮「连续扫码已锁定 / 单击「扫码」键解除锁定」，期间电脑端持续收到扫描记录 |
| 锁定后**松开手指** | 仍保持锁定并继续采集 | 松手后 0.4 秒截图与控件 dump 仍为「连续扫码已锁定 · 单击解除」，且继续新增记录（`android-scan-locked.png`） |
| 锁定态**单击**「扫码」键 | 解除锁定，回到待机「采集已关闭 · 防误扫」 | 单击后控件 dump 立即恢复待机文案，此后无新增记录 |
| 单元测试 `CaptureControllerTest`（11 项） | 覆盖单击单扫与取消、单扫自动解除、按住连续、松手停止、按住 5 秒锁定、锁定后松手与识别不解除、锁定态单击解除、仅连续态可锁定、复位覆盖锁定态 | 全部通过 |

说明：模拟器软件渲染下 ML Kit 对虚拟场景条码的识别是间歇性的，按住期间检测偶发丢帧满足「离开画面」条件而再次触发，
因此连续 / 锁定期间会产生多条记录；这也直接验证了连续模式与锁定模式可多次发送。单次模式只发送 1 条即自动解除。
需求原文中的「开始采集」按键即当前「扫码」键，文案已按需求更新。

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
| 两端 | 自动化测试 | 1.0.0 阶段 PC xUnit 36/36、Android JUnit 19/19 通过；1.0.1 新增更新模块与锁定用例后为 PC 42/42、Android 25/25 |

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
5. **1.0.1 启动自动检查更新在离线 / 网络未就绪时显示错误**（模拟器首次启动时出现「检查更新失败：ConnectException」状态文字）：
   将后台检查改为静默失败（不写错误状态、不弹提示），仍保留用户手动点击「检查更新」时的错误提示；复测启动时不再出现红色错误文案，手动检查正常显示「当前已是最新版本 v1.0.1」。
6. **1.0.1 服务端部署路径**：目标机为宝塔面板环境，Nginx 配置不在 `/etc/nginx` 而在 `/www/server/nginx/conf/nginx.conf` 与 `/www/server/panel/vhost/nginx/`；
   站点配置写入 `/www/server/panel/vhost/nginx/qr.viclai.top.conf` 并经 `nginx -t && nginx -s reload` 生效。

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

### 4.6 版本检测与在线升级专项验证（2026-12-31，1.0.1 新增）

**服务端（119.23.59.42，域名 qr.viclai.top）**

| 项目 | 结果 |
| --- | --- |
| 域名解析与 HTTPS 证书 | `qr.viclai.top` 解析到 119.23.59.42；`certbot certonly --webroot -w /www/wwwroot/qr.viclai.top -d qr.viclai.top` 签发 Let's Encrypt 证书成功，到期 2027-03-31；`http://` 访问 301 跳转 `https://`；自动续期复用服务器已有 `certbot-renew.timer` 与 deploy hook（续期后 `nginx -t && nginx -s reload`） |
| 版本元数据接口 | `GET https://qr.viclai.top/api/version/pc` 与 `/api/version/android` 返回 200 及正确 JSON（`Cache-Control: no-store`），`version 1.0.1`、`versionCode 2`、`url/size/sha256/notes` 与发布产物一致 |
| 文件下载 | `HEAD /files/pc/LanScanBridge-1.0.1.exe` 200，`Content-Length: 76739240`；`/files/android/LanScanBridge-1.0.1-debug.apk` 200，`Content-Length: 41524065`；`/assets/icon.png` 200；首页 `/` 200（含版本、更新说明、大小与 SHA-256） |
| 测试后恢复 | 联调期间临时将 `android.json` / `pc.json` 指向 v1.0.2 测试，完成后已恢复为 v1.0.1 正式元数据并再次 `curl` 校验 |

**PC 端在线升级实测**

| 步骤 | 结果 |
| --- | --- |
| 控制面板顶栏 | 显示版本徽标 `v1.0.1` 与「检查更新」按钮（`pc-dashboard.png`） |
| 点击「检查更新」（服务端为 1.0.1） | 弹出「当前已是最新版本（v1.0.1）。」 |
| 临时把服务端 `pc.json` 改为 1.0.2 后点击「检查更新」 | 弹出「发现新版本 v1.0.2（当前 v1.0.1）升级包大小 73.2 MB…是否立即下载并升级？」确认框 |
| 确认升级 | 下载到 `%LOCALAPPDATA%\LanScanBridge\updates\LanScanBridge-1.0.2.exe`，SHA-256 与源文件一致；旧进程退出；新进程以 `--apply-update <旧PID> <目标路径>` 启动，等待旧进程退出后覆盖 `E://Visual//QR//dist//pc//LanScanBridge.exe`（`LastWriteTime` 更新，哈希仍与发布包一致）并以 `--show` 重新显示控制面板；临时 1.0.2 测试包与元数据已删除 / 恢复 |
| 自动化测试 | `UpdateTests` 6 项通过 |

**Android 端在线升级实测**

| 步骤 | 结果 |
| --- | --- |
| 启动自动检查（服务端 1.0.1） | 设置页「版本更新」卡片显示「当前是最新版本 v1.0.1」，无错误提示 |
| 临时把服务端 `android.json` 改为 1.0.2（`versionCode 3`，URL 指向同签名 APK，`sha256/size` 与新包一致）后启动 / 查看设置页 | 卡片显示「发现新版本 v1.0.2（39.6 MB）」与更新说明，按钮变为「下载并安装」 |
| 点击「下载并安装」 | 显示下载进度；完成后应用私有目录 `files/updates/LanScanBridge-1.0.2.apk` 为 41,524,065 字节（与源 APK 一致，`.part` 已重命名，说明 SHA-256 校验通过） |
| 未授予安装权限时 | 自动跳转系统「Install unknown apps → Lan Scan Bridge（1.0.1）」页面；返回应用提示「请允许本应用安装未知应用，返回后再次点击「安装更新」」，按钮变为「安装更新」 |
| 打开「Allow from this source」并返回后点击「安装更新」 | 通过 `FileProvider` 拉起系统安装程序，显示「Update this app? · LanScan Bridge」；点击「Update」后安装成功，`dumpsys package` 的 `lastUpdateTime` 更新为升级时刻（versionCode 2 / versionName 1.0.1，因测试元数据指向 1.0.1 包） |
| 自动化测试 | `UpdateTest` 3 项通过 |

说明：为不改变发布签名，Android 端用「临时把线上元数据标为 1.0.2、URL 仍指向当前 1.0.1 APK」的方式验证了完整链路（检测 → 下载进度 → SHA-256 校验 → 权限引导 → 系统安装器安装）。真机收到真实 1.0.2 APK 时流程一致。
实测中模拟器启动约 1.5 秒的自动检查在个别时刻因模拟器网络尚未就绪曾抛出 `ConnectException`，已按 4.4 第 5 条改为启动检查静默失败；手动检查与下载链路均正常。

### 4.7 版本更新交互改版专项验证（2026-12-31，本轮改动）

需求：检测到新版本时更新按钮显示**绿色边框**与「**● 发现新版本**」（「●」为绿色）；点击后弹出与程序主题一致的窗口展示更新内容，含**蓝色「更新」**与**红色「取消」**；点击「更新」后显示**绿色进度条与进度百分比**；下载完成**自动运行安装包**。

**PC 端（实测，临时将服务端 `pc.json` 指到 v1.0.2 限速测试文件，测试后恢复）**

| 步骤 | 实测结果 |
| --- | --- |
| 启动 `LanScanBridge.exe --show`（服务端 1.0.2） | 约 1.5 秒后台自动检查生效，顶栏「检查更新」按钮变为绿色边框（`#34D399`、底色 `#10291F`），显示绿色「●」+「发现新版本」（`pc-dashboard.png`） |
| 点击「● 发现新版本」 | 弹出无边框深色主题窗口（516×360）：标题「发现新版本 v1.0.2」、副标题「当前版本 v1.0.1 · 升级包大小 73.2 MB」、更新内容区、右下红色「取消」（`#DC2626`）与蓝色「更新」（`#2563EB`）（`pc-update-dialog.png`） |
| 点击蓝色「更新」 | 弹窗切换为下载态：标题「正在下载 v1.0.2…」、绿色进度条（`#34D399`）与百分比，截屏 25%（`pc-update-progress.png`） |
| 下载完成 | 弹窗自动关闭，旧进程退出，新版本自动运行并以 `--show` 重新显示控制面板；`%LOCALAPPDATA%\LanScanBridge\updates\LanScanBridge-1.0.2.exe` 与 `dist\pc\LanScanBridge.exe` 哈希均与测试发布包一致（`616e0236…`） |
| 自动化测试 | `scripts/build-pc.ps1`：xUnit 42/42 通过 |

**Android 端（模拟器 Pixel_10，实测，临时将服务端 `android.json` 指到 v1.0.2 限速测试 APK，测试后恢复）**

| 步骤 | 实测结果 |
| --- | --- |
| 启动应用（服务端 1.0.2） | 后台自动检查后，设置页「版本更新」卡片显示绿色文字「发现新版本 v1.0.2（39.6 MB）」与绿色边框按钮「● 发现新版本」（`android-update.png`） |
| 点击「● 发现新版本」 | 弹出主题 `AlertDialog`：标题「发现新版本 v1.0.2」、副标题「当前版本 v1.0.1 · 升级包大小 39.6 MB」、更新内容框、底部红色「取消」与蓝色「更新」（`android-update-dialog.png`） |
| 点击蓝色「更新」 | 弹窗切换为「正在下载 v1.0.2」与绿色进度条 + 百分比（截屏 21% / 31%）（`android-update-progress.png`） |
| 下载完成（已授予安装未知应用权限） | 无需再次点击，**自动**弹出系统安装器「Update this app? · LanScan Bridge」（`android-update-installer.png`）→ 点击「Update」→ 系统显示「App updated」→ 点击「Open」应用正常进入扫码页 |
| 权限分支复测（`appops set com.lanscan.bridge REQUEST_INSTALL_PACKAGES ignore`） | 下载完成自动跳转系统「Install unknown apps → LanScan Bridge」页面；恢复授权后按返回键，应用 `onResume` 自动拉起安装器「Update this app?」→ 点击「Update」→ 系统显示「App updated」 |
| 自动化测试 | `scripts/build-android.ps1`：JUnit 25/25 通过 |
| 测试后恢复 | 删除服务端 `-test` 文件与临时 `slowfiles` 限速配置并重载 Nginx，元数据恢复为 v1.0.1 正式版本，`curl` 校验 404 / 旧版本已生效 |

说明：测试用 APK 与已安装应用的 `versionCode/versionName` 相同（均为 2 / 1.0.1），系统安装器以覆盖安装方式完成并更新 `lastUpdateTime`；正式发布新版本后版本号随之变化。测试用限速链路仅为观察进度条中间态，正式发布元数据指向正常文件路径。

**1.0.2 正式发布记录**

| 项目 | 结果 |
| --- | --- |
| 版本号 | PC `AppInfo.Version = 1.0.2`、`<Version>1.0.2</Version>`、文件版本 1.0.2.0；Android `versionCode 3` / `versionName 1.0.2`；`scripts/build-android.ps1` 默认输出 `LanScanBridge-1.0.2-debug.apk` |
| 服务端（`qr.viclai.top`） | `/files/pc/LanScanBridge-1.0.2.exe`（76,744,377 字节）与 `/files/android/LanScanBridge-1.0.2-debug.apk`（41,366,797 字节）已上传，服务器端 `sha256sum` 与本地发布包一致；`/api/version/{pc,android}.json` 已更新为 1.0.2 / versionCode 3，`size`、`sha256`、`url`、`notes`、`publishedAt` 齐全；首页 `/` 版本徽标、更新说明、下载链接、大小与 SHA-256 同步更新；`curl` 校验元数据、`HEAD` 文件均返回 200 且 `Content-Length` 正确 |
| GitHub | 提交并推送 `main`；创建 Release `v1.0.2` 并上传 `LanScanBridge.exe` 与 `LanScanBridge-1.0.2-debug.apk`，与 `qr.viclai.top` 托管文件逐字节一致 |
| 旧版本文件 | 服务器保留 1.0.1 旧包（供历史链接），元数据与首页均已指向 1.0.2 |

**1.0.3 正式发布记录（2027-01-01）**

| 项目 | 结果 |
| --- | --- |
| 版本号 | PC `AppInfo.Version = 1.0.3`、`<Version>1.0.3</Version>`、文件版本 1.0.3.0；Android `versionCode 4` / `versionName 1.0.3`；`scripts/build-android.ps1` 默认输出 `LanScanBridge-1.0.3-debug.apk` |
| 变更内容 | Android 端多码冻结选择（连拍选优 → 截图冻结 → 冻结画面内点击 `QR_X` 绿色箭头图标选择录入，冻结后移动手机不影响选择）与触发优化（`SingleCodeGate` 单码确认窗口约 2 帧 / ≥120 ms、相机分析分辨率 4:3 约 1280×960、连拍窗口 450 ms）；PC 端功能与 1.0.2 一致，仅同步版本号 |
| 服务端（`qr.viclai.top`） | `/files/pc/LanScanBridge-1.0.3.exe`（76,744,371 字节，SHA-256 `41a1d10a…`）与 `/files/android/LanScanBridge-1.0.3-debug.apk`（41,400,564 字节，SHA-256 `444fa7b7…`）已上传，服务器端 `sha256sum` 与本地发布包一致；`/api/version/{pc,android}.json` 已更新为 1.0.3 / versionCode 4，`size`、`sha256`、`url`、`notes`、`publishedAt`（`2026-12-31T17:34:44Z`）齐全；首页 `/` 版本徽标、更新说明、下载链接、大小与 SHA-256 同步更新；`curl` 校验元数据、`HEAD` 文件均返回 200 且 `Content-Length` 正确 |
| GitHub | 提交并推送 `main`；创建 Release `v1.0.3` 并上传 `LanScanBridge.exe` 与 `LanScanBridge-1.0.3-debug.apk`，与 `qr.viclai.top` 托管文件逐字节一致 |
| 旧版本文件 | 服务器保留 1.0.1 / 1.0.2 旧包（供历史链接），元数据与首页均已指向 1.0.3 |

### 4.8 取景框多码冻结选择专项验证（2026-12-31 初版，2027-01-01 冻结画面改版与触发优化）

需求：安卓端在取景框内同时采集到多个二维码、条码或混合多码时，可以**截图固定识别率最高的画面**，然后在**固定画面内**点击选择录入哪一个码，每一个码上动态显示 `QR_X.svg` 图标（示例：二维码与条形码上各叠加一个绿色圆形白色箭头图标，底部提示「扫描到多个码，请选择一个打开」）；选择图标出现后移动手机不得影响选择操作；多码冻结应一次点击即可触发，而不是反复点击「扫码」键。

**实现要点**

- `MultiCode.kt`（纯 Kotlin）：`multiCodeCandidates` 去重并过滤无识别框 / 空内容的读数；`multiCodeScore` 按「不同码数量 × 1000 + 识别框总面积」评分（少于 2 个可用码记 0 分）；`MultiCodeFramePicker` 在最多 3 帧 / 450 ms 的连拍窗口内保留评分最高的帧，**仅当帧成为新的最佳时才调用像素快照**，达到帧数或超时即结束；`MultiCodeChooser` 改为冻结候选：`open` 一次写入去重候选与画面比例，不再接受后续帧更新（可用码不足 2 个不激活），`close` 清空复位；`mapBoxToPreview` 同时适用于 `PreviewView` 的 `FILL_CENTER` 与冻结截图的 `ContentScale.Crop`；`SingleCodeGate`（新增）：单码帧先暂存，至少经过 2 帧且 ≥120 ms 的确认窗口才上报最新帧，多码帧 / 空帧 / 冻结 / 停止采集立即清空暂存。
- `StillFrame.kt`（新增）：`copyFrame` 把 `ImageProxy` 的 YUV_420_888 平面拷贝为紧凑 NV21 并记录旋转角；`rawFrameToBitmap` 按旋转角转为竖直 ARGB_8888 `Bitmap`（BT.601 YUV→RGB），与 ML Kit 归一化识别框的坐标空间一致。
- `BarcodeAnalyzer.kt`：识别到 ≥2 个带框不同码且防重锁定的码不在画面中（`heldCode()` 为空或不匹配）时启动连拍；连拍期间不向 ViewModel 上报普通帧，结束后用最佳帧生成 `FrozenMultiFrame(candidates, aspect, bitmap)` 上报 `onFrozen`，随后置 `holding` 冻结——后续 `ImageProxy` 直接关闭、不再解码；`releaseFrozen()`（选择层关闭时由 `CameraPreview` 的 `LaunchedEffect(isChoosing)` 触发）或采集关闭时复位并恢复实时识别；ML Kit 回调与位图转换均运行在分析器单线程执行器上，不阻塞主线程。**单码帧不再立即上报**：ML Kit 常在一帧内只解出多码画面中的某一个码，若立即发送会在单次采集下抢先录入并退出采集、或在连续模式下锁定该码并抑制后续多码帧，导致需要反复点击才能出现固定画面；现在单码帧经 `SingleCodeGate` 暂存确认，期间出现多码帧即转入连拍冻结。
- `CameraPreview.kt`：新增 `isChoosing`、`heldCode`、`onFrozen` 参数；`isChoosing` 变为 false 时调用 `releaseFrozen()`；`ImageAnalysis` 改用 `ResolutionSelector`（`RATIO_4_3_FALLBACK_AUTO_STRATEGY` + 4:3 约 `1280×960`、`FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER`），替代 CameraX 默认 VGA 分析分辨率，使 ML Kit 更容易在同一帧内同时解出多个码。`ScanDebounce` 暴露 `@Volatile` 的 `heldCode`，`MainViewModel` 透传给分析器。
- `MainViewModel.kt`：`onCameraFrame` 只处理单码帧；新增 `onFrozenMultiFrame` 以冻结帧打开选择层并发布 `MultiSelectUi(imageAspect, candidates, stillBitmap)`；`selectMultiCode` 录入后关闭选择层、`noteManual` 抑制所选码并回待机 / 保持连续；取消采集 / 松手 / 切页 / 退后台 / 断连同步关闭。
- `ScanScreen.kt`：`MultiCodeOverlay` 先在取景框内绘制冻结 `Bitmap`（`ContentScale.Crop` 全幅，替代实时预览），再叠加轻微压暗、固定坐标的脉冲绿色箭头图标与底部提示；状态胶囊改为「画面已固定 · 点击绿色箭头录入」，扫码键下方提示说明移动手机不影响选择。

**模拟器实测（Pixel_10，`-camera-back virtualscene`，用 `-virtualscene-poster code128=<含 QR + EAN-13 的海报>` 替换虚拟场景中的条码海报；PC 端运行并自动连接「已连接 · VIC-AMD」）**

| 步骤 | 实测结果 |
| --- | --- |
| 待机 | 相机仅预览不解码，无选择图标 |
| 单次采集 · 画面同时出现 QR 二维码与 EAN-13 条形码（新版仅**单击一次**「扫码」键） | 一次点击即完成连拍与冻结（模拟器软件解码约 4–5 秒；真机为硬件加速）：取景框显示冻结截图（清晰度 / 色彩正常），画面略压暗，两个码的识别框中心各有一个绿色脉冲箭头图标且与冻结截图精确对齐（QR 图标中心约 (188,903)、EAN-13 图标中心约 (719,887)）；状态胶囊「画面已固定 · 点击绿色箭头录入」，底部提示「扫描到多个码，请选择一个打开」；控件 dump 图标描述为「选择第 1 个条码：QR 二维码」/「选择第 2 个条码：EAN-13」（`android-multi-select.png`） |
| 冻结期间模拟镜头离开（`adb emu virtualscene-image wall` 更换虚拟场景墙面） | 冻结画面核心区域像素与更换前一致（抽样 24,702 点仅 200 个点因图标动画与状态栏时钟变化，码与场景像素完全相同），两个图标坐标保持不变、选择层未关闭，证明手机移动不影响选择 |
| 点击冻结画面上的二维码图标 | 录入 `https://qr.viclai.top/multi-a`（`QR 二维码`），PC 端 `scans` #36 `ok / injected=1`，选择层关闭，采集自动回到待机「采集已关闭 · 防误扫」 |
| 再次单击「扫码」触发冻结并取消 | 第二次冻结成功（图标随新布局重新定位到冻结截图上的码中心）；随后再次单击「扫码」键，选择层关闭并回到「采集已关闭 · 防误扫」（同时验证 `releaseFrozen` 与连拍可再次触发） |
| 连续扫码已锁定模式（在扫码按钮真实坐标处按住「扫码」键约 6.4 秒后松手） | 锁定状态下冻结选择层出现，按钮/胶囊为「连续扫码已锁定 · 单击解除」；点击 EAN-13 图标录入 `6901234567892`（PC 端 `scans` #37 `ok / injected=1`），选择层关闭并保持锁定；随后 6 秒以上（两码仍在画面中）未再次冻结弹窗、未重复录入；单击「扫码」键解除锁定回到「采集已关闭 · 防误扫」 |
| 单码画面（虚拟场景仅替换为 1 个 QR 二维码海报，重启模拟器）· 单击「扫码」键 | 经 `SingleCodeGate` 约 2 帧 / ≥120 ms 确认后正常上报，录入 `https://qr.viclai.top/single-only`（`QR 二维码`，`scans` #38 `ok / injected=1`），采集回到待机「采集已关闭 · 防误扫」，不弹出冻结选择层；确认窗口未阻断普通单码扫码 |
| 自动化测试 | JUnit 40/40 通过（`MultiCodeTest` 15 项，含连拍挑帧评分、快照时机、超时 / 帧数上限、冻结候选与坐标换算、单码确认窗口暂存 / 时间门槛 / 复位） |

说明：测试用海报仅替换模拟器虚拟场景中的条码海报以在摄像头画面里同时呈现 QR 与 EAN-13；测试后模拟器、临时脚本与截图已清理，未改动任何已发布的 1.0.2 产物与服务器。

---

## 5. 结论

- 1.0.1 在 1.0.0 基础上完成两项变更：① 安卓端「开始采集」键改为「**扫码**」，新增**按住满 5 秒自动锁定连续扫码、锁定后单击解除锁定**，状态机与界面（状态胶囊 / 按钮文案 / 触感反馈）同步更新；② 两端新增**版本检测与在线升级**，统一由 `https://qr.viclai.top`（HTTPS + Let's Encrypt，自动续期）提供版本元数据与安装包，客户端下载后校验 SHA-256，PC 自替换重启、Android 调起系统安装程序。
- 两端功能均已实现并通过自动化测试（PC 42 项 + Android 25 项全部通过），PC 端与 Android 模拟器端完成真实联调：
  自动发现协议（PC 侧）、手动连接、首次配对、令牌免密重连、真实相机扫码识别、扫码键（待机防误扫 / 单击单次 /
  按住连续 / 按住满 5 秒锁定 / 单击解除）、条码键入与自动回车、手动补录、SQLite 持久化、历史与设置界面，
  以及 PC 与 Android 的在线检查、下载、校验与安装全流程均工作正常。
- 发布产物已生成于 `dist/`：`pc/LanScanBridge-1.0.3.exe`（自包含单文件，76,744,371 字节，版本 1.0.3）与 `android/LanScanBridge-1.0.3-debug.apk`（41,400,564 字节，versionCode 4 / versionName 1.0.3），并与 `qr.viclai.top` 上托管的版本元数据及 GitHub Release `v1.0.3` 一致。
- 本轮（版本更新交互改版）在两端完成：发现新版本时更新按钮变为绿色边框「● 发现新版本」→ 点击弹出与程序主题一致的更新弹窗展示更新内容（蓝色「更新」/ 红色「取消」）→ 绿色进度条与百分比 → 下载完成自动运行安装包；PC 端与 Android 模拟器端均实测通过全链路（含 Android 未授权时跳转设置页、授权返回后自动安装分支），自动化测试保持 PC 42/42、Android 25/25 全部通过。
- 本轮（Android 多码冻结选择）完成：同帧出现多个二维码 / 条码 / 混合多码时，在最多 3 帧 / 450 ms 内按「不同码数量优先、识别框总面积其次」挑出最佳帧，**截图冻结显示在取景框内**并暂停实时识别；冻结画面上每个码显示 `QR_X.svg` 绿色动态箭头图标，点击选择录入；冻结后手机移动不会导致图标偏移、消失或选择层关闭；单次采集点选后回待机，连续 / 锁定模式点选后继续扫描且不重复弹窗，再次单击「扫码」键可取消。随后针对「需要点很多次才能实现固定画面」完成触发优化：单码帧经 `SingleCodeGate` 约 2 帧 / ≥120 ms 确认后才上报，期间出现多码帧立即转入冻结选择（不再被抢先的单码帧抢录入 / 锁定）；相机分析分辨率由 VGA 提升至 4:3 约 1280×960，提高同帧多码识别率。模拟器真实相机链路实测通过（含 QR + EAN-13 混合双码一次点击冻结、冻结期间场景变化验证、取消与重触发、锁定模式、单码画面正常单扫），Android 自动化测试增至 40/40 通过（PC 保持 42/42）。
- 1.0.3 发布：将 Android 端多码冻结选择与触发优化作为正式版本发布（版本 1.0.3 / versionCode 4），PC 端同步版本号至 1.0.3（功能与 1.0.2 一致）；两端产物已上传 `qr.viclai.top` 与 GitHub Release `v1.0.3`，线上元数据、文件大小与 SHA-256 校验一致，自动化测试 PC 42/42、Android 40/40 通过。
- 建议下一步：在真实手机 + 真实 Wi‑Fi 路由器环境下复测「自动发现」、连续扫码手感与 5 秒锁定触感，随后按需配置正式签名发布；发布新版本时按 README 第 5 节替换 `/www/wwwroot/qr.viclai.top/files/` 与 `api/version/*.json`。
