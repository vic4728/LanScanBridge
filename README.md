<p align="center">
  <img src="docs/assets/banner.png" alt="LanScan Bridge — 把 Android 手机变成局域网扫码枪" width="100%">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Windows%20%7C%20Android-0F172A?style=flat-square&logo=android&logoColor=3DDC84" alt="Platform">
  <img src="https://img.shields.io/badge/PC-C%23%20%C2%B7%20WPF%20%C2%B7%20.NET%2010-512BD4?style=flat-square&logo=dotnet&logoColor=white" alt="PC">
  <img src="https://img.shields.io/badge/Android-Kotlin%20%C2%B7%20Compose%20%C2%B7%20Room-3DDC84?style=flat-square&logo=kotlin&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Storage-SQLite-003B57?style=flat-square&logo=sqlite&logoColor=white" alt="SQLite">
  <img src="https://img.shields.io/badge/Protocol-JSON%20Lines%20v1-0EA5E9?style=flat-square" alt="Protocol">
  <img src="https://img.shields.io/badge/Version-1.0.3-14B8A6?style=flat-square" alt="Version">
  <img src="https://img.shields.io/badge/License-MIT-22C55E?style=flat-square&logo=opensourceinitiative&logoColor=white" alt="License: MIT">
</p>

<p align="center">
  <a href="https://github.com/vic4728/LanScanBridge/releases/download/v1.0.3/LanScanBridge.exe"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-PC%20%E7%AB%AF%20%C2%B7%20LanScanBridge.exe-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Download PC"></a>
  <a href="https://github.com/vic4728/LanScanBridge/releases/download/v1.0.3/LanScanBridge-1.0.3-debug.apk"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-Android%20%E7%AB%AF%20%C2%B7%20APK-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Download Android"></a>
  <a href="https://github.com/vic4728/LanScanBridge/releases"><img src="https://img.shields.io/badge/Releases-v1.0.3-334155?style=flat-square&logo=github&logoColor=white" alt="Releases"></a>
</p>

> **最新版本 v1.0.3（2027-01-01）**：Android 端新增取景框多码冻结选择与触发优化，PC 端同步版本号；详见 [版本更新记录](#版本更新记录) 与 [Release v1.0.3](https://github.com/vic4728/LanScanBridge/releases/tag/v1.0.3)。

**LanScan Bridge** 是一套「Android 扫码端 + Windows 后台接收端」的局域网扫码方案，使用 **C#（WPF / .NET 10）+ Kotlin（Jetpack Compose）+ SQLite** 实现。手机与电脑处于同一 Wi‑Fi 时自动发现、配对连接，扫码后把条码实时发送给电脑，由后台进程逐字符键入当前焦点窗口并自动回车——使用体验与 USB 扫码枪的键盘模式（HID Keyboard Wedge）一致。

- **手机端**：CameraX + ML Kit 离线识别常见一维码与二维码；取景框下方设**扫码键**避免误扫——默认待机，单击扫一个，按住连续扫，按住满 5 秒自动锁定为连续扫码，锁定后单击即解除；取景框内同时扫到多个二维码 / 条码 / 混合多码时，自动**冻结识别评分最高的一帧画面**，每个码上显示动态的 `QR_X.svg` 绿色箭头图标，在冻结画面上点击选择要录入的那一个（移动手机不影响选择）。
- **电脑端**：默认**后台运行**、托盘常驻；收到条码后通过 Win32 `SendInput` 键入前台窗口并回车；控制面板实时显示配对码、统计、扫描记录与已配对手机。
- **版本检测与在线升级**：两端均可在界面内检测新版本（PC 控制面板顶栏「检查更新」、Android 设置页「版本更新」，启动后后台自动检查一次）。发现新版本时按钮变为**绿色边框「● 发现新版本」**；点击后弹出与程序主题一致的窗口展示更新内容，含**蓝色「更新」与红色「取消」**按钮；点击更新后显示**绿色进度条与百分比**，下载完成并校验 SHA-256 后**自动运行安装包**完成升级。
- **本地持久化**：两端均使用 SQLite——电脑保存设置、已配对设备与扫描历史，手机保存扫描历史与配对凭据。

<p align="center">
  <img src="docs/screenshots/pc-dashboard.png" alt="Windows 控制面板" width="800">
  <br>
  <sub>Windows 控制面板：后台服务状态、6 位配对码、USB 扫码枪模拟设置、今日统计、扫描记录与已配对手机一屏可见</sub>
</p>

## 目录

- [核心功能图解](#核心功能图解)
  - [1. 采集键：默认待机，单击单扫，按住连扫，按满 5 秒锁定](#1-采集键默认待机单击单扫按住连扫按满-5-秒锁定)
  - [2. 自动发现与安全配对](#2-自动发现与安全配对)
  - [3. 离线识别、实时回执与历史记录](#3-离线识别实时回执与历史记录)
  - [4. 设置、关于与品牌图标](#4-设置关于与品牌图标)
  - [5. 版本检测与在线升级](#5-版本检测与在线升级)
- [功能清单](#功能清单)
- [工作流程](#工作流程)
- [快速开始](#快速开始)
- [关于「模拟成 USB 扫码枪」的技术边界](#关于模拟成-usb-扫码枪的技术边界)
- [系统架构](#系统架构)
- [通信协议摘要](#通信协议摘要)
- [数据存储](#数据存储)
- [安全设计](#安全设计)
- [从源码构建](#从源码构建)
- [测试与验证](#测试与验证)
- [版本更新记录](#版本更新记录)
- [常见问题](#常见问题)
- [目录结构](#目录结构)
- [开源许可](#开源许可)

---

## 核心功能图解

### 1. 采集键：默认待机，单击单扫，按住连扫，按满 5 秒锁定

手机扫码页**不会一打开就自动发送条码**。默认处于待机状态，相机只预览不解码；取景框下方的大号「**扫码**」键控制采集——单击单次采集、按住连续采集、按住满 5 秒自动锁定为连续扫码，锁定后单击即解除锁定：

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-scan-idle.png" width="185" alt="待机状态">
      <br><b>待机（默认）</b>
      <br><sub>只预览不解码，采集已关闭，避免误扫</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-scan-single.png" width="185" alt="单次采集">
      <br><b>单击 · 单次采集</b>
      <br><sub>对准一个条码，识别发送后自动回到待机</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-scan-continuous.png" width="185" alt="连续采集">
      <br><b>按住 · 连续采集</b>
      <br><sub>按住期间逐个扫码，松开立即停止</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/android-scan-locked.png" width="185" alt="连续扫码已锁定">
      <br><b>按住满 5 秒 · 自动锁定</b>
      <br><sub>松开后仍保持连续扫码，单击「扫码」键解除锁定</sub>
    </td>
  </tr>
</table>

| 状态 | 触发方式 | 取景框 / 状态胶囊 | 行为 | 退出条件 |
| --- | --- | --- | --- | --- |
| 待机 | 启动应用、离开扫码页、退到后台或断开连接 | 灰色 · 「采集已关闭 · 防误扫」 | 仅预览，不解码、不发送 | 单击或按住「扫码」键 |
| 单次采集 | 单击「扫码」键 | 琥珀色 · 「单次采集 · 对准一个条码」 | 识别到第一个条码并发送后自动回到待机 | 识别成功 / 再次单击取消 |
| 连续采集 | 按住「扫码」键（约 350 ms 长按阈值） | 青色 · 「连续采集 · 松开停止」 | 按住期间持续识别并逐条发送 | 松开按键（回待机）/ 按住满 5 秒进入锁定 |
| 连续扫码已锁定 | 在连续采集中继续按住满 5 秒（`LOCK_HOLD_MS = 5000`） | 青色 · 「连续扫码已锁定 · 单击解除」 | 松开手指后仍持续识别并逐条发送，适合长时间批量扫码 | 单击「扫码」键解除并回待机；切页 / 退后台 / 断连自动复位 |

- 取景框、状态胶囊与按钮配色随状态同步切换，并有轻微缩放与触感反馈；进入锁定瞬间有一颗更明显的触感提示。
- 锁定只从连续采集进入（待机或单次采集长按不会跨过连续阶段直接锁定）；锁定状态下松开手指、继续识别条码都不会解除。
- **帧级防重复**：同一条码持续停留在画面中只发送一次；只有连续多帧离开画面并超过「防重复扫描间隔」（0.5 / 1 / 2 秒）后才重新允许扫描，连续扫同款商品时把商品移开再对准即可。
- 离开扫码页、应用退到后台或连接断开时，采集状态自动复位。

**多码选择：冻结识别率最高的一帧，在固定画面上点选录入哪一个**

采集过程中，若画面里同时识别到多个二维码、条形码或混合多码，应用不会擅自任选一个发送：后台会先对连续最多 3 帧 / 约 450 ms 内的多码画面按「识别到的不同码数量优先，其次识别框总面积（码更大更清晰）」评分，**挑出评分最高的一帧，把这一帧截图冻结显示在取景框内**并暂停实时识别；随后画面略微压暗，每个码的识别框中心叠加一个带脉冲缩放与扩散光环的绿色箭头图标（`img/QR_X.svg` 矢量重绘为 `ic_qr_select.xml`），顶部状态胶囊变为「画面已固定 · 点击绿色箭头录入」，取景框底部提示「扫描到多个码，请选择一个打开」；点击任意一个码上的图标即录入该码。**画面与图标位置在冻结后不再随镜头变化，手机移动也不会让图标偏移、消失或自动关闭选择。**

<table>
  <tr>
    <td align="center">
      <img src="docs/screenshots/android-multi-select.png" width="300" alt="取景框内多码选择">
      <br><b>冻结画面内的多码选择</b>
      <br><sub>高亮箭头图标固定在冻结截图里的码上，点击选择要打开的码</sub>
    </td>
  </tr>
</table>

- 图标位置由所选那一帧的 ML Kit 识别框换算到冻结截图坐标（分析与画面均为竖直画面、4:3 居中裁剪 `ContentScale.Crop`，与预览的 `FILL_CENTER` 映射一致），图标精确落在冻结画面的码上；相机分析分辨率提升至 4:3 约 1280×960（`ResolutionSelector`，高于 CameraX 默认 VGA），ML Kit 更容易在同一帧里同时解出多个码。
- 冻结期间分析器丢弃新帧不再解码；选择完成并关闭选择层后才恢复实时识别。单次采集：点选后录入该码并回到待机；连续采集 / 连续扫码已锁定：点选后继续连续采集；选定码仍停留在画面中时不会重复录入，也不会立刻再次弹出选择，待其离开画面后恢复正常的逐条 / 多码选择流程。
- 选择层不会因为镜头移开而自动消失；再次单击「扫码」键取消、退到后台、切页或断开连接会立即关闭选择层并恢复/停止采集。**单帧只识别到 1 个码时不会立即发送**：`SingleCodeGate` 会先等待约 0.12 秒且至少 2 帧的确认窗口，期间一旦出现含多个码的画面立即改走冻结选择，确认始终只有 1 个码才按普通单码流程发送，避免刚对准多码画面时因首帧只解出一个码而被抢先录入并退出单次采集。
- 多码选择不会绕过原有的防误扫设计：采集处于待机时只预览不解码，也不会显示任何选择图标。

### 2. 自动发现与安全配对

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/android-connect.png" width="290" alt="连接页">
      <br><b>连接页</b>
      <br><sub>自动列出同一 Wi‑Fi 下正在运行的电脑，也支持手动输入 IP / 端口</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/android-pairing.png" width="290" alt="配对弹窗">
      <br><b>首次配对</b>
      <br><sub>输入电脑控制面板显示的 6 位配对码，配对后保存令牌免密重连</sub>
    </td>
  </tr>
</table>

- 手机每 1.5 秒广播一次 UDP `discover`，电脑单播回复 `offer`（服务名、实例 ID、端口、是否已配对），**广播中不包含配对码或令牌**；6 秒无响应自动从列表移除。
- 首次连接输入电脑面板上的 6 位配对码；配对码每 5 分钟自动轮换、配对成功立即更换。
- 配对成功后电脑签发 256 位随机令牌，手机保存在本地；下次发现该电脑自动免密重连（可在设置关闭自动连接）。
- 配对失败有速率限制：单连接最多尝试 5 次；60 秒内全局失败 8 次锁定 60 秒。

### 3. 离线识别、实时回执与历史记录

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/android-scan-result.png" width="290" alt="扫码结果">
      <br><b>扫码结果卡片</b>
      <br><sub>识别后立即显示内容、码制、时间与电脑回执（已键入 / 已拦截 / 已暂停 / 失败）</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/android-history.png" width="290" alt="扫描记录">
      <br><b>本机扫描记录</b>
      <br><sub>Room / SQLite 保存最近 300 条，包含手动输入与投递状态</sub>
    </td>
  </tr>
</table>

- 识别全部在手机本地完成（ML Kit `barcode-scanning` 离线模型随 APK 打包），支持 **QR Code、Code 128 / 39 / 93、Codabar、ITF、EAN‑13 / 8、UPC‑A / E、PDF417、Aztec、Data Matrix** 等常见码制。
- 识别成功发出短促提示音与振动；条码或二维码内容超长、异常时给出警告音。取景框始终显示最近一次扫描结果与电脑返回状态。
- 无法扫码时可手动输入条码内容发送；记录页展示每条扫描的电脑名、时间与投递结果。
- 电脑端对所有扫码记录串行写入 SQLite，并在控制面板统计今日扫描、已键入、重复拦截与暂停接收数量。

### 4. 设置、关于与品牌图标

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/android-settings.png" width="230" alt="设置页">
      <br><b>设置页</b>
      <br><sub>设备名、提示音、振动、防重复间隔、自动连接与关于信息</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/android-update.png" width="230" alt="版本更新卡片">
      <br><b>版本更新</b>
      <br><sub>后台自动检查 qr.viclai.top；发现新版本时按钮变为绿色边框「● 发现新版本」</sub>
    </td>
    <td align="center" width="34%">
      <img src="docs/screenshots/android-about.png" width="300" alt="关于页矢量 logo">
      <br><b>应用内品牌 logo</b>
      <br><sub>由 <code>img/icon.svg</code> 转换的 VectorDrawable（含线性渐变），任意 DPI 清晰</sub>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="55%">
      <img src="docs/screenshots/android-launcher.png" width="390" alt="Android 桌面图标">
      <br><b>Android 桌面启动图标</b>
      <br><sub>自适应图标（渐变背景 + 前景位图 + Android 13+ 单色主题图层）</sub>
    </td>
    <td align="center" width="45%">
      <img src="img/icon.png" width="120" alt="品牌图标">
      <br><b>品牌源文件</b>
      <br><sub><code>img/icon.svg</code> · <code>icon.png</code>（400×400）· <code>icon.ico</code>（7 档帧）</sub>
    </td>
  </tr>
</table>

> 以上截图均为模拟器联调实拍（Pixel_10，Android 16，虚拟场景相机识别到 Code 128 条码 `DS-1704ZJ`），PC 截图为 Windows 本机实测。模拟器使用手动 `10.0.2.2` 连接；真机在同一 Wi‑Fi 下会通过 UDP 广播自动出现在「局域网中的电脑」列表中。

### 5. 版本检测与在线升级

两端都内置版本检测与在线升级，升级文件统一托管在 **`https://qr.viclai.top`**（HTTPS，Let's Encrypt 证书，certbot 自动续期）。发现新版本时按钮统一变为**绿色边框「● 发现新版本」**（「●」为绿色）；点击后弹出与程序主题一致的更新窗口展示更新内容，提供蓝色「更新」与红色「取消」按钮；点击「更新」后显示绿色进度条与百分比，下载完成并校验 SHA-256 后**自动运行安装包**。

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/pc-dashboard.png" width="420" alt="PC 控制面板顶栏绿色更新按钮">
      <br><b>PC：顶栏「● 发现新版本」</b>
      <br><sub>绿色边框 + 绿色 ●；启动后约 1.5 秒后台自动检查，点击即打开更新弹窗</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/android-update.png" width="300" alt="Android 版本更新卡片">
      <br><b>Android：设置页「版本更新」卡片</b>
      <br><sub>同样显示「发现新版本 vX（大小）」与绿色边框「● 发现新版本」按钮</sub>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/pc-update-dialog.png" width="240" alt="PC 更新弹窗">
      <br><b>PC 更新弹窗</b>
      <br><sub>无边框深色主题卡：发现新版本、当前版本与包大小、更新内容、红色「取消」与蓝色「更新」</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/pc-update-progress.png" width="240" alt="PC 下载进度">
      <br><b>PC 下载进度</b>
      <br><sub>点击「更新」后切换为绿色进度条与百分比；完成后自动校验 SHA-256 并运行安装程序</sub>
    </td>
    <td align="center" width="34%">
      <img src="docs/screenshots/android-update-dialog.png" width="150" alt="Android 更新弹窗">
      <br><b>Android 更新弹窗</b>
      <br><sub>主题一致的弹窗：标题「发现新版本 vX」、更新内容滚动框、红色「取消」与蓝色「更新」</sub>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/android-update-progress.png" width="170" alt="Android 下载进度">
      <br><b>Android 下载进度</b>
      <br><sub>绿色进度条 + 百分比，下载同时校验 SHA-256</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/android-update-installer.png" width="170" alt="自动运行系统安装器">
      <br><b>下载完成 → 自动运行安装包</b>
      <br><sub>无需再次点击，直接经 FileProvider 拉起系统安装器（Update this app?）</sub>
    </td>
  </tr>
</table>

| 平台 | 入口 | 流程与要点 |
| --- | --- | --- |
| PC | 控制面板顶栏「检查更新」；发现新版本时变为绿色边框「**● 发现新版本**」 | 启动约 1.5 秒后台静默 `GET /api/version/pc`（失败不打扰）；点击按钮：有可用更新直接打开更新弹窗，否则手动复查并主题提示「已是最新版本」/失败原因。弹窗（`UpdateDialog.xaml`，无边框深色主题卡，可拖动）展示版本号、当前版本与升级包大小、更新内容；点击蓝色「更新」→ 弹窗切换为绿色进度条与百分比（`UpdateButtonText` 同步为「下载中 N%」），下载到 `%LOCALAPPDATA%\LanScanBridge\updates\LanScanBridge-<版本>.exe` 并边下边算 SHA-256，不匹配即删除报错；校验通过后显示「下载完成，正在自动运行安装程序…」→ 弹窗关闭、旧进程退出并自动运行新版本（`--apply-update <旧进程 PID> <目标路径>`，等待旧进程退出后覆盖安装路径并 `--show` 重启）；红色「取消」或 Esc 关闭弹窗，不下载 |
| Android | 设置页「**版本更新**」卡片；应用启动约 1.5 秒后台静默检查 | 发现新版本后卡片显示「发现新版本 vX（大小）」与绿色边框「**● 发现新版本**」按钮；点击弹出主题一致的 `AlertDialog`（`UpdateDialog.kt`）：标题「发现新版本 vX」、当前版本与包大小、更新内容滚动框、红色「取消」与蓝色「更新」；点击「更新」→ 弹窗切换为绿色进度条 + 百分比（「正在下载 vX」），下载至应用私有目录 `files/updates/LanScanBridge-<版本>.apk`（先写 `.part`）并校验 SHA-256 → 下载完成**自动**经 `FileProvider` 拉起系统安装器（无需再次点击）；若未授予「安装未知应用」权限，自动跳转系统「Install unknown apps」设置页，授权后返回应用（`onResume`）即自动拉起安装器；校验失败删除文件并在弹窗内提示错误，下载中不可关闭弹窗 |

**服务端（`qr.viclai.top`，Nginx + Let's Encrypt）**

| 路径 | 内容 |
| --- | --- |
| `GET /api/version/pc`、`/api/version/android` | 版本元数据 JSON（`Cache-Control: no-store`），字段：`platform`、`version`、`versionCode`、`url`、`size`、`sha256`、`notes`、`mandatory`、`publishedAt` |
| `GET /files/pc/LanScanBridge-<版本>.exe` | PC 发布包（自包含单文件） |
| `GET /files/android/LanScanBridge-<版本>-debug.apk` | Android 安装包 |
| `GET /` | 下载首页：两平台版本、更新说明、文件大小与 SHA-256 校验值 |

元数据示例：

```json
{
  "platform": "android",
  "version": "1.0.3",
  "versionCode": 4,
  "url": "https://qr.viclai.top/files/android/LanScanBridge-1.0.3-debug.apk",
  "size": 41400564,
  "sha256": "444fa7b78d655049b02deef5129a7be723e11612617e0f2a31517ea5fa17cf79",
  "notes": "1. 取景框内同时识别到多个二维码 / 条码 / 混合多码时，自动连拍选出识别效果最好的一帧并冻结截图，在冻结画面上点击绿色箭头图标选择录入；冻结后移动手机不影响选择。……",
  "mandatory": false,
  "publishedAt": "2026-12-31T17:34:44Z"
}
```

- 安全约束：两端只接受 **HTTPS** 下载地址；客户端下载完成后必须与元数据 `sha256` 一致才会应用升级；PC 侧在任何时候都能继续以旧版本运行，只有确认后才下载与替换。
- 证书与续期：`/etc/letsencrypt/live/qr.viclai.top/`（Let's Encrypt，有效期至 2027-03-31）；服务器上 `certbot-renew.timer` 自动续期，并通过 `/etc/letsencrypt/renewal-hooks/deploy/sync-viclai.sh` 在续期后执行 `nginx -t && nginx -s reload`。
- 运维：发布新版本时，把安装包上传到 `/www/wwwroot/qr.viclai.top/files/<平台>/`，更新 `/www/wwwroot/qr.viclai.top/api/version/{pc,android}.json` 中的 `version`、`url`、`size`、`sha256`、`notes` 即可，无需重启服务。

---

## 功能清单

### Windows 后台接收端（C# / WPF / .NET 10）

| 模块 | 能力 |
| --- | --- |
| 后台运行 | 启动不弹主窗口，托盘常驻（不占任务栏）；关闭控制面板仅隐藏，服务继续监听；单实例运行，二次启动或 `--show` 唤起面板；支持开机自启（写入 `HKCU\...\Run`） |
| 发现与配对 | UDP 45678 响应 `discover` 并单播 `offer`；6 位配对码 5 分钟轮换；配对成功签发 256 位令牌并立即更换配对码；令牌仅保存 SHA‑256 摘要 |
| 会话与安全 | TCP 45679 会话状态机（`hello → pair → scan`）；首消息 10 s、配对等待 6 min、已认证空闲 75 s、写超时 10 s；超长帧直接断开；限流与锁定 |
| 扫码处理 | 串行化写入 SQLite；同一设备同一内容在防重窗口（默认 400 ms，可调 0–5000 ms）内且此前已成功键入则拦截为 `duplicate`；暂停接收期间记录为 `paused` 且不抑制恢复后的扫描；注入失败不抑制重试 |
| 键盘楔入 | Win32 `SendInput` 的 `KEYEVENTF_UNICODE` 逐 UTF‑16 单元键入，回车发送 `VK_RETURN`；字符间隔 0–100 ms 可调；`ForegroundWindowTracker` 每 150 ms 记录最后的外部前台窗口，焦点停留在本程序或系统 Shell 时自动切回再输入（可关闭） |
| 控制面板 | 顶栏版本徽标 + 「检查更新」、连接状态胶囊、大号配对码 + 有效期进度条 + 刷新 / 复制、USB 扫码枪模拟设置、今日统计、最近 200 条扫描记录、已配对手机管理（移除即吊销令牌并断开）、网络摘要、开机自启开关、隐藏到托盘 / 退出 |
| 版本更新 | 启动约 1.5 秒后台静默检查 + 顶栏「检查更新」手动复查（`qr.viclai.top/api/version/pc`）；发现新版本顶栏按钮变绿色边框「● 发现新版本」→ 点击弹出主题一致的 `UpdateDialog`（更新内容、蓝「更新」/ 红「取消」）→ 绿色进度条与百分比 → 下载到 `%LOCALAPPDATA%\LanScanBridge\updates\` 并校验 SHA-256 → 下载完成自动运行新版本（`--apply-update` 自替换并重启）。`MainViewModel.cs` / `UpdateDialog.xaml` / `Updates.cs` / `UpdateInstaller.cs` |
| 托盘菜单 | 打开控制面板、复制当前配对码、暂停 / 恢复注入、退出；配对请求、手机连接与后台运行均有气泡提示；空闲 / 已连接（青点）/ 暂停注入（琥珀点）三态图标 |
| 品牌与存储 | EXE 图标与 7 档帧 `app.ico`；400×400 窗口 / 任务栏图标；顶栏以 XAML 矢量重绘 `icon.svg`；SQLite 数据库 `%LOCALAPPDATA%\LanScanBridge\bridge.db`（WAL） |

### Android 扫码端（Kotlin / Jetpack Compose / Room）

| 模块 | 能力 |
| --- | --- |
| 采集键 | `CaptureController` 状态机（待机 / 单次 / 连续 / 已锁定）：默认待机，单击单扫、再次单击取消，识别成功后自动回待机；按住连续扫、松开停止；连续按住满 5 秒锁定为持续连续扫码，松开不解除，单击「扫码」键解除；离开页面 / 退后台 / 断连自动复位 |
| 扫码识别 | CameraX `PreviewView` + `ImageAnalysis`（`KEEP_ONLY_LATEST`）+ ML Kit `barcode-scanning:17.3.0`（`FORMAT_ALL_FORMATS`，离线）；待机时跳过解码以省电；带取景框覆盖层、状态胶囊、结果卡片与手动输入框；每个码附带归一化识别框，供多码选择图标定位 |
| 多码选择 | `MultiCodeFramePicker` / `MultiCodeChooser` / `SingleCodeGate`（`MultiCode.kt`）+ `BarcodeAnalyzer` + `StillFrame.kt`：出现 ≥2 个不同码时在最多 3 帧 / 450 ms 内评分（不同码数量优先、识别框总面积其次）选出最佳帧，复制该帧 YUV 并转为竖直 `Bitmap` 冻结展示；单码帧先经约 2 帧 / ≥120 ms 确认窗口再上报，期间出现多码帧立即转入冻结（避免多码画面首帧只解出一个码时被抢录入）；相机分析分辨率提升到 4:3 约 1280×960 以提高同帧多码识别率；`MultiCodeOverlay` 在冻结截图上叠加脉冲缩放 / 扩散光环的 `QR_X` 绿色箭头图标，胶囊「画面已固定 · 点击绿色箭头录入」、底部「扫描到多个码，请选择一个打开」；冻结期间分析器暂停解码并忽略新帧（移动手机不影响选择），关闭选择层（`selectMultiCode` / 取消 / 离页 / 断连）后释放恢复；选定码离开画面前保持抑制（`heldCode` 防止连续模式反复弹窗） |
| 防重复 | `ScanDebounce` 帧级判定：持续在画面中的条码只发一次；移开超过设定间隔（0.5 / 1 / 2 s）后才允许再次扫描；同帧多码交由冻结画面等待点选，选定码在离开画面前保持抑制（`heldCode` / `isHoldingInView` 防止连续模式反复弹窗） |
| 连接与发现 | `DiscoveryManager` 1.5 s 探测 / 6 s TTL；`BridgeClient` 负责配对、令牌认证、15 s 心跳（8 s pong 超时）、指数退避重连（1 / 2 / 3 / 5 s）、已配对电脑自动重连；支持手动 IP / 端口 |
| 页面 | 扫码、连接、记录、设置四个标签页；记录页展示最近 300 条（Room）；设置页含设备名、提示音、振动、防重间隔、自动连接、版本更新与关于 |
| 版本更新 | 启动后约 1.5 秒静默检查 + 设置页手动检查（`GET /api/version/android`，`versionCode` 优先）；发现新版本卡片显示「发现新版本 vX（大小）」与绿色边框「● 发现新版本」按钮 → 点击弹出主题一致的 `UpdateDialog`（更新内容、蓝「更新」/ 红「取消」）→ 绿色进度条与百分比 → 下载至 `files/updates/` 并校验 SHA-256 → 下载完成自动经 `FileProvider` 拉起系统安装器；未授权时跳转「安装未知应用」设置页，授权返回（`onResume`）后自动拉起安装器（`UpdateChecker.kt` / `ui/UpdateDialog.kt`） |
| 反馈 | `ToneGenerator` 蜂鸣 + 振动；识别成功短促提示，异常为警告音 |
| 品牌与存储 | 自适应启动图标（108 dp 画布 / 72 dp 内容区 + 渐变背景 + 单色主题图层）、圆形备用图标；设置页「关于」使用 `icon.svg` 转换的矢量 logo；Room 数据库 `lanscan.db`（`scan_records`、`known_hosts`）与 `SharedPreferences("lanscan_settings")` |

### 默认值速查

| 项目 | 默认值 |
| --- | --- |
| 发现端口 | UDP 45678（广播 `255.255.255.255` 及各网卡广播地址） |
| 数据端口 | TCP 45679（JSON 行协议，UTF‑8，`\n` 分隔） |
| 扫码后自动回车 | 开启 |
| 字符间隔 | 0 ms |
| 手机端防重复扫描间隔 | 1 秒（可选 0.5 / 1 / 2 秒） |
| 电脑端防重窗口 | 400 ms（同设备同内容，可调 0–5000 ms） |
| 配对码 | 6 位数字，5 分钟轮换；单连接最多 5 次；60 秒内全局失败 8 次锁定 60 秒 |
| 开机自启 | 默认关闭，可在控制面板底部开启 |
| 更新服务地址 | `https://qr.viclai.top`（`/api/version/pc`、`/api/version/android`、`/files/...`） |

---

## 工作流程

```mermaid
sequenceDiagram
    autonumber
    participant P as Android 手机
    participant D as PC · UDP 45678
    participant S as PC · TCP 45679
    participant F as 当前前台窗口
    P->>D: discover（广播）
    D-->>P: offer（服务名 / 实例 ID / 端口 / 是否已配对）
    P->>S: hello（deviceId、deviceName、appVersion、token?）
    alt 首次连接或令牌失效
        S-->>P: pair_required
        P->>S: pair（6 位配对码）
        S-->>P: pair_ok（256-bit token）
    else 已配对
        S-->>P: hello_ok
    end
    P->>S: scan（scanId、code、format、scannedAt）
    S->>S: 去重校验 + SQLite 记录
    S->>F: SendInput（Unicode 字符 + Enter）
    S-->>P: scan_ack（status、injected、message?）
```

1. 手机在局域网内广播发现电脑，点击列表中的电脑发起连接。
2. 首次配对输入电脑面板上的 6 位配对码，之后凭令牌免密连接。
3. 回到扫码页，**单击**「扫码」键扫单个条码，或**按住**连续扫描；需要长时间连续扫码时按住满 5 秒自动锁定，再单击一次即可解除锁定。
4. 条码经 TCP 发送到电脑，电脑去重并写入 SQLite，再键入当前焦点窗口并回车；手机收到回执并展示状态。
5. 需要升级时：两端都会在启动后自动检测并在有新版本时把更新按钮变为绿色「● 发现新版本」——PC 点击控制面板顶栏的绿色按钮，手机进入「设置 → 版本更新」点击绿色按钮；在主题弹窗中查看更新内容后点击蓝色「更新」，绿色进度条走完即自动运行安装包（手机若提示「安装未知应用」授权，开启后返回应用即自动继续安装）。

---

## 快速开始

### 电脑端（Windows 10 / 11 x64）

1. 从 [Releases](https://github.com/vic4728/LanScanBridge/releases/latest) 下载 `LanScanBridge.exe` 并双击运行。默认**后台启动**，托盘常驻扫描枪图标，不弹主窗口。
2. 双击托盘图标（或再次运行 `LanScanBridge.exe --show`）打开控制面板，查看左上角的 **6 位配对码**。
3. 防火墙首次询问时选择**允许**（专用网络）；若未弹窗，以管理员身份运行一次 `scripts/firewall-allow.ps1` 放行 UDP 45678 与 TCP 45679。
4. 保持电脑端运行即可；后续连接与扫码无需再操作电脑。

### 手机端（Android 8.0+）

1. 从 [Releases](https://github.com/vic4728/LanScanBridge/releases/latest) 或 [`https://qr.viclai.top`](https://qr.viclai.top) 下载 `LanScanBridge-1.0.3-debug.apk` 并安装（需允许「安装未知来源应用」）。
2. 打开应用并授予**相机权限**，默认进入「扫码」页。
3. 切到「连接」页，稍候片刻，同一 Wi‑Fi 下的电脑会出现在「局域网中的电脑」列表，点击连接/配对并输入 6 位配对码。路由器禁用广播或跨网段时，点击「手动输入 IP 地址连接」（端口默认 `45679`）。
4. 连接成功后回到「扫码」页：默认待机，对准条码后**单击**「扫码」键扫一个，或**按住**连续扫码，松开即停；按住满 5 秒自动锁定连续扫码，单击即解除。
5. 升级：后续版本启动后会自动检测，有新版本时更新按钮变为绿色「● 发现新版本」；点击后查看更新内容 → 蓝色「更新」→ 绿色进度条下载并自动运行安装包；也可在「设置 → 版本更新」手动点击「检查更新」。

> 模拟器中测试时，宿主机固定地址为 `10.0.2.2`（用户态网络不转发 LAN 广播，需手动输入 IP）。

---

## 关于「模拟成 USB 扫码枪」的技术边界

需求中的「连上手机后模拟成 USB 扫码枪接入系统」在纯用户态程序下有明确边界，项目如实标注、没有伪装成真实 USB 设备：

| 方案 | Windows 设备管理器是否出现新设备 | 是否需要内核驱动 | 输入效果 |
| --- | --- | --- | --- |
| **本项目的键盘楔入（HID Keyboard Wedge）** | 否 | 否（纯用户态 C#） | 与 USB 扫码枪键盘模式完全相同：向焦点窗口键入文本并回车 |
| 虚拟 USB HID 设备（VHF 驱动） | 是 | 是，需要 WDF / VHF 内核驱动 + EV / WHQL 签名 | 相同，但可被只认 HID 设备路径的软件枚举 |

本项目采用**纯用户态键盘楔入**：不安装驱动、不修改系统内核，因此**不会在设备管理器中新增 USB 设备节点**，系统也不会把手机识别为一个新的硬件设备。它实现的是 USB 扫码枪最常见的「键盘模式」的等价效果——记事本、ERP、浏览器表单、Excel、收银软件等任何接受键盘输入的窗口都可以直接接收条码并触发回车。

如果业务软件必须在设备管理器 / raw HID 层看到真实 USB 设备（按 VID / PID 打开设备路径），则必须开发并签名内核驱动，这超出纯 C# 用户态程序的能力范围。

其他已知限制：

- 以管理员身份运行的窗口（如任务管理器、部分安装器）在前台时，普通权限进程的 `SendInput` 会被 UIPI 拦截；此时以管理员身份运行 LanScan Bridge 即可。
- 中文输入法处于**全角**或特殊模式时，注入字符可能被输入法转换；建议目标软件使用半角 / 英文状态。
- 注入内容为 Unicode 字符流 + 回车键，不模拟硬件按键时序；极少数要求慢速输入的软件可通过字符间隔（0–100 ms）适配。

---

## 系统架构

```mermaid
flowchart LR
  subgraph PHONE["Android 手机 · Kotlin / Compose"]
    direction TB
    UI["Scan / Connect / History / Settings 页面"]
    CAP["CaptureController<br/>待机 · 单次 · 连续"] --> CAM["CameraX + ML Kit<br/>离线条码识别"]
    CAM --> DEB["ScanDebounce<br/>帧级防重复"]
    DEB --> VM["MainViewModel"]
    VM --> ROOM[("Room · SQLite<br/>scan_records / known_hosts")]
    VM --> CLIENT["BridgeClient<br/>配对 · 心跳 · 退避重连"]
    DISC["DiscoveryManager<br/>UDP 广播发现"] --> CLIENT
    UI --> VM
  end

  subgraph PC["Windows 电脑 · C# / WPF / .NET 10"]
    direction TB
    SRV["BridgeServer<br/>TCP 45679 · JSON 行协议"]
    PAIR["PairingService<br/>6 位配对码 · 令牌 · 限流"]
    COORD["ScanCoordinator<br/>去重 · 暂停 · 串行处理"]
    FOCUS["ForegroundWindowTracker<br/>焦点跟踪与自动回退"]
    INJ["WindowsKeyboardInjector<br/>SendInput Unicode + Enter"]
    DB[("SQLite · bridge.db<br/>settings / trusted_devices / scans")]
    PANEL["TrayIconService + MainWindow<br/>后台托盘 · 控制面板"]
    SRV --> PAIR
    SRV --> COORD
    COORD --> INJ
    FOCUS --> INJ
    COORD --> DB
    PAIR --> DB
    PANEL -.->|状态 / 设置| SRV
  end

  CLIENT <-->|"TCP 45679<br/>hello / pair / scan / ping"| SRV
  DISC -.->|"discover 广播（UDP 45678）"| SRV
  SRV -.->|"offer 单播"| DISC
  INJ --> TARGET["当前前台窗口<br/>记事本 / ERP / 浏览器表单…"]
```

| 端 | 项目 | 职责 |
| --- | --- | --- |
| PC | `pc/src/LanScanBridge.Core` | 协议编解码、SQLite 仓库、配对与令牌、UDP 发现应答、扫描协调、TCP 服务、版本元数据解析与下载校验（`Updates.cs`，无 UI 依赖） |
| PC | `pc/src/LanScanBridge.App` | WPF 控制面板、托盘图标、`SendInput` 键盘注入、前台窗口跟踪、开机自启、品牌图标、在线升级自替换（`UpdateInstaller.cs`） |
| PC | `pc/tests/LanScanBridge.Tests` | xUnit 单元测试（42 项，含 `UpdateTests.cs` 6 项） |
| Android | `android/app/src/main/java/com/lanscan/bridge` | `data`（Room / 设置 / 反馈）、`net`（协议 / 客户端 / 发现 / 版本更新 `UpdateChecker.kt`）、`scanner`（相机 / 识别 / 防重 / 采集键 / 多码冻结 `MultiCode.kt` `StillFrame.kt`）、`ui`（Compose 页面，含冻结画面选择层 `ScanScreen.kt`） |
| Android | `android/app/src/test/...` | JVM 单元测试（40 项，含 `UpdateTest.kt` 3 项、`MultiCodeTest.kt` 15 项） |

---

## 通信协议摘要

完整定义、字段约束与示例见 [`docs/PROTOCOL.md`](docs/PROTOCOL.md)。

- 传输：TCP 45679 上的 **UTF‑8 JSON 行协议**（每条消息一行、以 `\n` 结束，单行上限 64 KB）。
- 发现：UDP 45678 广播 `{"magic":"LSB1","type":"discover","protocol":1,...}`，电脑单播回复 `offer`。

| 方向 | 消息 | 说明 |
| --- | --- | --- |
| 手机 → PC | `discover`（UDP 广播） | 携带 magic=`LSB1`、协议版本、设备 ID / 名称 |
| PC → 手机 | `offer`（UDP 单播） | 服务名、实例 ID、TCP 端口、是否已配对（不含配对码 / 令牌） |
| 手机 → PC | `hello` | 设备 ID、名称、版本号与可选已保存令牌 |
| PC → 手机 | `hello_ok` / `pair_required` | 令牌有效直接就绪，否则进入配对 |
| 手机 → PC | `pair` | 6 位配对码 |
| PC → 手机 | `pair_ok` / `pair_error` | 成功返回令牌；失败含 `retryAfterMs` 与剩余尝试次数 |
| 手机 → PC | `scan` | `scanId`、`code`、`format`、`scannedAt` |
| PC → 手机 | `scan_ack` | `status`（`ok` / `duplicate` / `paused` / `error`）、`injected`、可选 `message` |
| 双向 | `ping` / `pong` | 15 s 心跳，8 s 未收到 pong 视为断线 |
| PC → 手机 | `error` | `code` + `message`（如 `expected_hello`、`bad_json`、`not_authenticated` 等） |

条码码制名：`QR_CODE`、`CODE_128`、`CODE_39`、`CODE_93`、`CODABAR`、`ITF`、`EAN_13`、`EAN_8`、`UPC_A`、`UPC_E`、`PDF_417`、`AZTEC`、`DATA_MATRIX`、`MANUAL`（手动输入）。

---

## 数据存储

### 电脑端 SQLite（`%LOCALAPPDATA%\LanScanBridge\bridge.db`，WAL）

| 表 | 主要列 | 说明 |
| --- | --- | --- |
| `settings` | `key`, `value` | 自动回车、字符间隔、暂停注入、焦点回退、防重窗口等设置 |
| `trusted_devices` | `device_id` PK, `device_name`, `token_hash`（SHA‑256 十六进制）, `paired_at`, `last_seen_at` | 已配对手机；不保存令牌明文 |
| `scans` | `id`, `scan_id` UNIQUE, `code`, `format`, `device_id`, `device_name`, `received_at`, `status`, `injected`, `scanned_at` | 扫描历史与处理结果 |

### 手机端 SQLite（Room，`lanscan.db`）

| 表 | 主要列 | 说明 |
| --- | --- | --- |
| `scan_records` | `id`, `scanId`（唯一索引）, `code`, `format`, `hostName`, `hostId`, `hostAddress`, `createdAt`, `deliveryStatus`, `ackMessage` | 本机扫描历史；`deliveryStatus` ∈ `pending` / `unsent` / `ok` / `duplicate` / `paused` / `error` |
| `known_hosts` | `instanceId` PK, `name`, `address`, `port`, `token`, `lastConnectedAt` | 已配对电脑与访问令牌（`SharedPreferences` 保存界面偏好） |

---

## 安全设计

- 配对码为密码学随机 6 位数字，5 分钟自动轮换，配对成功立即更换；UDP 广播中不出现配对码或令牌。
- 配对失败：单连接最多 5 次后断开；全局 60 秒内 8 次失败锁定 60 秒；错误返回剩余尝试次数。
- 令牌为 256 位随机数（Base64URL）；电脑端只保存 SHA‑256 摘要，校验使用恒定时间比较。
- 未认证连接不能发送 `scan`；消息长度、字段长度、设备 ID 字符集均有校验；超长帧直接断开。
- 所有业务数据仅保存在本机 SQLite；局域网 TCP 会话未加密，面向可信内网使用，跨不受信网络请配合 VPN / 专线。
- 控制面板「移除」已配对手机即吊销令牌并断开当前连接；手机端「移除」仅删除本机保存的凭据。
- 在线升级仅允许 HTTPS 下载地址，并强制校验元数据中的 SHA-256 摘要后才应用升级包；升级页只托管静态安装包与版本元数据，不接收任何用户数据。

---

## 从源码构建

### 环境要求

| 端 | 依赖 |
| --- | --- |
| PC | Windows 10 / 11 x64、.NET SDK 10.0（已用 10.0.301 验证） |
| Android | JDK 17、Android SDK Platform 35、Build-Tools 36.0.0、Gradle 8.10.2（wrapper 自动下载） |

### 命令

```powershell
# PC：单元测试 + 自包含单文件发布（输出 dist\pc\LanScanBridge.exe）
.\scripts\build-pc.ps1

# Android：JVM 单元测试 + Debug APK（输出 dist\android\LanScanBridge-1.0.3-debug.apk）
.\scripts\build-android.ps1

# 或直接使用原始命令
dotnet test pc\tests\LanScanBridge.Tests\LanScanBridge.Tests.csproj -c Release
cd android; .\gradlew.bat testDebugUnitTest assembleDebug
```

> PC 发布包为 Windows x64 自包含单文件（无需安装 .NET）；Android 发布包为 debug 签名，可直接侧载安装。如需正式签名，请在 `android/app/build.gradle.kts` 中配置自己的 release keystore 后执行 `assembleRelease`。

---

## 测试与验证

详见 [`docs/TEST-REPORT.md`](docs/TEST-REPORT.md)。摘要：

- **PC 单元测试（xUnit）**：**42 项全部通过**——协议读写（分块流、CRLF、超长行）、仓库与设置持久化、配对码 / 令牌 / 限流 / 锁定期、去重与暂停、时间窗口统计、TCP 服务全流程（发现 offer、hello / 配对 / 令牌重连、重放重复、无效令牌、尝试次数限制、非法首消息、超长帧后服务仍健康、配对事件通知），以及更新模块 `UpdateTests` 6 项（语义版本比较、元数据解析、缺字段拒绝、仅新版本返回更新、下载校验哈希并报告进度、错误哈希与非 HTTPS 拒绝）。
- **Android 单元测试（JUnit4，JVM）**：**40 项全部通过**——协议消息构造与解析、`JsonLineReader`、帧级防重、码制 / 状态标签（`ProtocolTest` 11 项）、版本比较与元数据解析（`UpdateTest` 3 项）、采集键状态机 `CaptureControllerTest` 11 项（初始待机、单击单扫与取消、单扫后自动待机、按住连续、单击停止残留连续、松手回待机、单次切连续、按住满 5 秒锁定且松手与持续识别均不解除、锁定态单击解除、仅连续态可锁定、重置覆盖锁定），以及多码冻结选择 `MultiCodeTest` 15 项（挑码优先保留码更多、其次识别框总面积更大的帧且只为更优帧取像素快照、单码 / 重复 / 无框帧不入选、达到帧数或等待上限结束且同分保留首帧、评分规则、冻结候选去重与顺序、可用码不足两个不激活、关闭复位、预览 / 冻结截图 `ContentScale.Crop` 坐标换算（竖屏 / 横屏）、识别框归一化裁剪与退化过滤、已选码在画面中保持防重抑制并暴露 `heldCode`、单码确认窗口先暂存后确认 / 时间门槛 / 复位丢弃）。
- **PC 端实测**：使用脚本模拟手机完成配对、令牌重连、二维码 / 中文条码注入记事本并自动回车、焦点自动回退、重复扫描拦截、暂停接收、UDP offer、单实例唤醒、关闭面板后继续服务；发布版单文件独立启动与端口监听。
- **Android 模拟器联调（Pixel_10，Android 16，x86_64）**：安装与相机授权、手动 `10.0.2.2` 连接、首次配对、令牌免密重连（重启电脑端后自动恢复）、虚拟场景识别 Code 128 条码 `DS-1704ZJ` 并键入电脑记事本、手动输入条码、历史记录与设置页。
- **采集键专项（模拟器）**：待机 8 秒内画面中有条码但电脑端 0 条记录；单击产生 1 条后自动回待机；按压 1 秒处于「连续采集 · 松开停止」，继续按住满 5 秒自动转为「连续扫码已锁定 · 单击解除」，松手后仍保持锁定并继续产生记录，单击「扫码」键后恢复「采集已关闭 · 防误扫」；电脑端 `bridge.db` 的 `scans` 表与界面统计同步记录。
- **在线升级专项（实测）**：服务端证书、`/api/version/{pc,android}`、`/files/...`、`/` 均由 `curl` 与浏览器验证；**PC** 端将临时元数据调为 v1.0.2 后，启动约 1.5 秒后台自动检查发现新版本，顶栏「检查更新」按钮变为绿色边框并显示「● 发现新版本」（圆点为绿色）；点击后弹出无边框深色主题弹窗「发现新版本 v1.0.2 / 当前版本 v1.0.1 · 升级包大小 73.2 MB」与更新内容，含红色「取消」与蓝色「更新」；点击「更新」后弹窗切换为绿色进度条与百分比（截屏 25% 状态）；下载完成（限速 3 MB/s 的临时测试链路）后弹窗自动关闭、旧进程退出、新版本自动运行并以 `--show` 重新显示控制面板，`%LOCALAPPDATA%\LanScanBridge\updates\LanScanBridge-1.0.2.exe` 与 `dist\pc\LanScanBridge.exe` 哈希均与测试发布包一致。**Android** 端将临时元数据调为 v1.0.2 后，设置页显示「发现新版本 v1.0.2（39.6 MB）」与绿色边框「● 发现新版本」按钮；点击弹出主题弹窗（标题「发现新版本 v1.0.2」、当前版本与包大小、更新内容、红色「取消」与蓝色「更新」）；点击「更新」后弹窗显示「正在下载 v1.0.2」、绿色进度条与百分比（截屏 21% / 31%）；下载完成并校验 SHA-256 后**自动**弹出系统安装器「Update this app? · LanScan Bridge」（无需再次点击）→ 点击「Update」→ 系统显示「App updated」→ 点击「Open」应用正常运行；另将 `REQUEST_INSTALL_PACKAGES` 置为忽略后复测权限分支：下载完成自动跳转「Install unknown apps → LanScan Bridge」设置页，授权后按返回键，应用 `onResume` 自动拉起安装器并安装成功。两条分支测试后均将服务端恢复为 v1.0.1 正式元数据并删除临时测试文件。
- **多码冻结选择专项（Android 模拟器实测）**：以虚拟场景海报同时呈现 QR 二维码与 EAN-13 条形码，单次采集**单击一次**「扫码」键即触发多码冻结：连拍挑出评分最高的画面并冻结成截图显示，画面略压暗，二维码与条形码的识别框中心各出现一个绿色脉冲箭头图标（`QR_X.svg`），顶部胶囊「画面已固定 · 点击绿色箭头录入」、底部「扫描到多个码，请选择一个打开」；点击二维码图标录入 `https://qr.viclai.top/multi-a` 并自动回到待机，再次采集点击条形码图标录入 `6901234567892`；冻结期间更换虚拟场景墙面后冻结核心像素保持不变、图标坐标不变，证明移动手机不影响选择；再次冻结后单击「扫码」键可取消选择并关闭选择层；「连续扫码已锁定」模式下同样冻结选择，点选后保持锁定继续采集且两码仍在画面中时不会重复录入或再次弹窗，单击「扫码」键解除锁定；仅单个二维码的宣传画面下单击「扫码」仍按单码流程录入（`https://qr.viclai.top/single-only`）并回到待机。针对「需多次点击才出现固定画面」的问题，新增单码确认窗口（`SingleCodeGate`，约 2 帧 / ≥120 ms）与 1280×960 分析分辨率。截图见 `docs/screenshots/android-multi-select.png`，详见 `docs/TEST-REPORT.md` 4.8 节。
- **更新服务发布一致性**：`qr.viclai.top` 上 1.0.3 的 `pc.json` / `android.json` 中 `size`、`sha256` 与发布包逐字节一致（PC 76,744,371 字节，`41a1d10a…`；Android 41,400,564 字节，`444fa7b7…`）；下载首页、文件长度与版本号已同步更新，GitHub Release `v1.0.3` 资产与服务器一致；1.0.1 / 1.0.2 旧包保留在服务器供历史链接。
- **品牌图标专项**：PE 资源校验 `icon.ico` 7/7 帧原样嵌入；托盘空闲 / 已连接（青点）/ 暂停（琥珀点）三态截屏校验；控制面板顶栏、Android 桌面图标与设置页矢量 logo 截屏校验。
- **尚未在真机验证**：物理手机与电脑同 Wi‑Fi 的 UDP 广播自动发现（PC 侧 UDP 响应与 Android 侧协议均已分别验证，模拟器用户态网络不转发 LAN 广播）；真机连续扫码手感与弱光 / 多码制识别。

---

## 版本更新记录

| 版本 | 日期 | 主要更新 |
| --- | --- | --- |
| **v1.0.3**（最新） | 2027-01-01 | **Android 多码冻结选择**：取景框内同时出现多个二维码、条码或混合多码时，自动连拍（最多 3 帧 / 约 450 ms）按「不同码数量优先、识别框总面积其次」选出识别效果最好的一帧，**截图冻结**在取景框内并暂停实时识别；冻结画面上每个码的识别框中心显示 `QR_X.svg` 绿色动态箭头图标，点击选择要录入的那一个，**手机移动不影响选择**。同时优化多码触发：单码帧经确认窗口（至少 2 帧且 ≥120 ms）再上报，避免首帧只解出一个码时抢先录入 / 锁定；相机分析分辨率提升至 4:3 约 1280×960，连拍窗口 450 ms。PC 端同步版本号至 1.0.3，功能与 1.0.2 一致。 |
| v1.0.2 | 2026-12-31 | **更新交互改版**：发现新版本时更新按钮变为绿色边框「**● 发现新版本**」；点击弹出与程序主题一致的更新弹窗展示更新内容（蓝色「更新」/ 红色「取消」）；点击更新后显示绿色进度条与百分比，下载完成并校验 SHA-256 后自动运行安装包（PC 自动替换重启，Android 调起系统安装器）。 |
| v1.0.1 | 2026-12-31 | 安卓端「开始采集」键改为「**扫码**」：单击单个扫码、按住连续扫码、**按住满 5 秒自动锁定连续扫码**（锁定后单击解除）；两端新增**版本检测与在线升级**，升级服务 `https://qr.viclai.top`（HTTPS + Let's Encrypt 自动续期）提供 `/api/version/{pc,android}` 元数据与安装包下载。 |
| v1.0.0 | 2026-12-31 | 首个版本：Android 扫码端（Kotlin / Jetpack Compose）+ Windows 后台接收端（C# / WPF / .NET 10），局域网 UDP 自动发现、6 位配对码 + 令牌认证、ML Kit 离线识别一维码 / 二维码、键盘楔入模拟 USB 扫码枪并自动回车、SQLite 持久化（扫描历史 / 已配对设备 / 设置）。 |

各版本安装包与详细更新说明见 [Releases](https://github.com/vic4728/LanScanBridge/releases)，在线下载与版本检测见 [`https://qr.viclai.top`](https://qr.viclai.top)。

---

## 常见问题

- **手机搜不到电脑**：确认电脑端正在运行、手机与电脑处于同一 Wi‑Fi（未开启 AP 隔离 / 访客网络）；确认防火墙放行 UDP 45678、TCP 45679（运行 `scripts/firewall-allow.ps1`）；或直接手动输入电脑 IP。
- **配对码错误**：配对码每 5 分钟轮换，过期后点击面板「刷新配对码」重新输入；连续错误达到上限后会短暂锁定，请稍候再试。
- **扫到条码但电脑没输入**：查看手机结果卡片——`已键入` 表示电脑已成功键入；`失败` 查看电脑返回原因（常见：前台窗口以管理员权限运行，需以管理员身份运行 LanScan Bridge）；`已暂停` 表示面板开启了暂停接收；`已拦截` 表示在电脑防重窗口内判定为重复扫描。
- **电脑没有弹出主窗口**：这是默认的后台运行行为。双击托盘图标或再次运行 `LanScanBridge.exe --show` 即可打开面板。
- **对准条码手机没有反应**：这是防误扫的默认行为——扫码页默认「采集已关闭」，需要**单击**「扫码」键扫一个条码，或**按住**连续扫码；同时确认顶部已连接电脑。
- **不想一直按住，想持续扫码**：按住「扫码」键不要松手，满 5 秒后按钮变为「连续扫码已锁定」，此时松开手指仍会持续采集；扫完后再**单击**一次「扫码」键即可解除锁定回到待机。
- **检查更新失败 / 想升级到新版本**：确认电脑或手机可访问 `https://qr.viclai.top`（可先用浏览器打开首页核对版本与下载文件）；发现新版本时 PC 顶栏 / Android 设置页的更新按钮会变为绿色「● 发现新版本」，点击即可查看更新内容并更新；也可手动点击「检查更新」。若企业网络拦截 443 端口或使用自签代理，请放行该域名后重试。
- **同一条码想连续扫两次**：把手机移开条码超过「防重复扫描间隔」（默认 1 秒）再对准即可，可在手机「设置」中调为 0.5 秒。
- 更多步骤与界面说明见 [`docs/USER-GUIDE.md`](docs/USER-GUIDE.md)。

---

## 目录结构

```
LanScanBridge
├─ pc/                              Windows 接收端（.NET 10 解决方案 LanScanBridge.slnx）
│  ├─ src/LanScanBridge.Core/       协议、SQLite 仓库、配对、UDP 发现、扫描协调、TCP 服务
│  ├─ src/LanScanBridge.App/        WPF 控制面板 + 托盘 + SendInput 键盘注入 + 焦点跟踪
│  └─ tests/LanScanBridge.Tests/    xUnit 单元测试（42 项）
├─ android/                         Android 扫码端（Kotlin 2.0.21 + Compose + Room + CameraX + ML Kit）
│  └─ app/src/main/java/com/lanscan/bridge/
│     ├─ data/                      设置、反馈、Room 数据库（Entities / Daos / AppDatabase）
│     ├─ net/                       Protocol、JsonLineReader、BridgeClient、DiscoveryManager、UpdateChecker
│     ├─ scanner/                   BarcodeAnalyzer、CameraPreview、ScanDebounce、CaptureController
│     ├─ ui/                        Theme、Components、AppRoot、Scan / Connect / History / Settings
│     ├─ LanScanApp.kt              应用级单例容器
│     ├─ MainViewModel.kt           状态与业务编排
│     └─ MainActivity.kt            入口
├─ docs/                            PROTOCOL.md、USER-GUIDE.md、TEST-REPORT.md（含实拍截图）
│  ├─ screenshots/                  界面实拍截图（PC 控制面板 + Android 各页面）
│  └─ assets/                       README 横幅图
├─ scripts/                         build-pc.ps1、build-android.ps1、firewall-allow.ps1
├─ 服务端（qr.viclai.top）            Nginx 站点 /www/server/panel/vhost/nginx/qr.viclai.top.conf，静态目录 /www/wwwroot/qr.viclai.top
├─ img/                             品牌图标源文件（icon.svg / icon.png / icon.ico）
├─ LICENSE                          MIT 开源许可证
└─ README.md
```

---

## 相关文档

| 文档 | 内容 |
| --- | --- |
| [`docs/PROTOCOL.md`](docs/PROTOCOL.md) | 通信协议完整定义：消息字段、约束、错误码与示例 |
| [`docs/USER-GUIDE.md`](docs/USER-GUIDE.md) | 安装、配对、采集键、托盘、控制面板与模拟器联调步骤 |
| [`docs/TEST-REPORT.md`](docs/TEST-REPORT.md) | 单元测试清单、模拟器联调记录、专项验证与已知限制 |

---

## 开源许可

本项目以 **MIT License** 开源，许可证全文见 [`LICENSE`](LICENSE)。

- **允许**：免费使用（含商业用途）、复制、修改、合并、发布、分发、再许可和销售软件副本。
- **条件**：在软件及副本中保留版权声明与许可声明（即 `LICENSE` 中的版权与许可文本）。
- **免责**：软件按「现状」提供，不附带任何明示或暗示的担保；作者或版权持有人不对使用或其他行为产生的任何索赔、损害或其他责任负责。

> 说明：Android 端使用的 CameraX、ML Kit、Jetpack Compose 等第三方组件遵循其各自的许可协议（如 Apache License 2.0），本项目不改变这些组件的许可条款。
