<p align="center">
  <img src="docs/assets/banner.png" alt="LanScan Bridge — 把 Android 手机变成局域网扫码枪" width="100%">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Windows%20%7C%20Android-0F172A?style=flat-square&logo=android&logoColor=3DDC84" alt="Platform">
  <img src="https://img.shields.io/badge/PC-C%23%20%C2%B7%20WPF%20%C2%B7%20.NET%2010-512BD4?style=flat-square&logo=dotnet&logoColor=white" alt="PC">
  <img src="https://img.shields.io/badge/Android-Kotlin%20%C2%B7%20Compose%20%C2%B7%20Room-3DDC84?style=flat-square&logo=kotlin&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Storage-SQLite-003B57?style=flat-square&logo=sqlite&logoColor=white" alt="SQLite">
  <img src="https://img.shields.io/badge/Protocol-JSON%20Lines%20v1-0EA5E9?style=flat-square" alt="Protocol">
  <img src="https://img.shields.io/badge/Version-1.0.0-14B8A6?style=flat-square" alt="Version">
</p>

<p align="center">
  <a href="https://github.com/vic4728/LanScanBridge/releases/download/v1.0.0/LanScanBridge.exe"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-PC%20%E7%AB%AF%20%C2%B7%20LanScanBridge.exe-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Download PC"></a>
  <a href="https://github.com/vic4728/LanScanBridge/releases/download/v1.0.0/LanScanBridge-1.0.0-debug.apk"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-Android%20%E7%AB%AF%20%C2%B7%20APK-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Download Android"></a>
  <a href="https://github.com/vic4728/LanScanBridge/releases"><img src="https://img.shields.io/badge/Releases-v1.0.0-334155?style=flat-square&logo=github&logoColor=white" alt="Releases"></a>
</p>

**LanScan Bridge** 是一套「Android 扫码端 + Windows 后台接收端」的局域网扫码方案，使用 **C#（WPF / .NET 10）+ Kotlin（Jetpack Compose）+ SQLite** 实现。手机与电脑处于同一 Wi‑Fi 时自动发现、配对连接，扫码后把条码实时发送给电脑，由后台进程逐字符键入当前焦点窗口并自动回车——使用体验与 USB 扫码枪的键盘模式（HID Keyboard Wedge）一致。

- **手机端**：CameraX + ML Kit 离线识别常见一维码与二维码；取景框下方设**采集键**避免误扫——默认待机，单击扫一个，按住连续扫，松开即停。
- **电脑端**：默认**后台运行**、托盘常驻；收到条码后通过 Win32 `SendInput` 键入前台窗口并回车；控制面板实时显示配对码、统计、扫描记录与已配对手机。
- **本地持久化**：两端均使用 SQLite——电脑保存设置、已配对设备与扫描历史，手机保存扫描历史与配对凭据。

<p align="center">
  <img src="docs/screenshots/pc-dashboard.png" alt="Windows 控制面板" width="800">
  <br>
  <sub>Windows 控制面板：后台服务状态、6 位配对码、USB 扫码枪模拟设置、今日统计、扫描记录与已配对手机一屏可见</sub>
</p>

## 目录

- [核心功能图解](#核心功能图解)
  - [1. 采集键：默认待机，单击单扫，按住连扫](#1-采集键默认待机单击单扫按住连扫)
  - [2. 自动发现与安全配对](#2-自动发现与安全配对)
  - [3. 离线识别、实时回执与历史记录](#3-离线识别实时回执与历史记录)
  - [4. 设置、关于与品牌图标](#4-设置关于与品牌图标)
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
- [常见问题](#常见问题)
- [目录结构](#目录结构)

---

## 核心功能图解

### 1. 采集键：默认待机，单击单扫，按住连扫

手机扫码页**不会一打开就自动发送条码**。默认处于待机状态，相机只预览不解码；取景框下方的大号采集键控制采集：

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/android-scan-idle.png" width="230" alt="待机状态">
      <br><b>待机（默认）</b>
      <br><sub>只预览不解码，采集已关闭，避免误扫</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/android-scan-single.png" width="230" alt="单次采集">
      <br><b>单击 · 单次采集</b>
      <br><sub>对准一个条码，识别发送后自动回到待机</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/android-scan-continuous.png" width="230" alt="连续采集">
      <br><b>按住 · 连续采集</b>
      <br><sub>按住期间逐个扫码，松开采集键立即停止</sub>
    </td>
  </tr>
</table>

| 状态 | 触发方式 | 取景框 / 状态胶囊 | 行为 | 退出条件 |
| --- | --- | --- | --- | --- |
| 待机 | 启动应用、离开扫码页、退到后台或断开连接 | 灰色 | 仅预览，不解码、不发送 | 单击或按住采集键 |
| 单次采集 | 单击采集键 | 琥珀色 | 识别到第一个条码并发送后自动回到待机 | 识别成功 / 再次单击取消 |
| 连续采集 | 按住采集键（约 350 ms 长按阈值） | 青色 | 按住期间持续识别并逐条发送 | 松开采集键 / 单击停止 |

- 取景框、状态胶囊与按钮配色随状态同步切换，并有轻微缩放与触感反馈。
- **帧级防重复**：同一条码持续停留在画面中只发送一次；只有连续多帧离开画面并超过「防重复扫描间隔」（0.5 / 1 / 2 秒）后才重新允许扫描，连续扫同款商品时把商品移开再对准即可。
- 离开扫码页、应用退到后台或连接断开时，采集状态自动复位。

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
    <td align="center" width="45%">
      <img src="docs/screenshots/android-settings.png" width="270" alt="设置页">
      <br><b>设置页</b>
      <br><sub>设备名、提示音、振动、防重复间隔、自动连接与关于信息</sub>
    </td>
    <td align="center" width="55%">
      <img src="docs/screenshots/android-about.png" width="400" alt="关于页矢量 logo">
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
| 控制面板 | 连接状态胶囊、大号配对码 + 有效期进度条 + 刷新 / 复制、USB 扫码枪模拟设置、今日统计、最近 200 条扫描记录、已配对手机管理（移除即吊销令牌并断开）、网络摘要、开机自启开关、隐藏到托盘 / 退出 |
| 托盘菜单 | 打开控制面板、复制当前配对码、暂停 / 恢复注入、退出；配对请求、手机连接与后台运行均有气泡提示；空闲 / 已连接（青点）/ 暂停注入（琥珀点）三态图标 |
| 品牌与存储 | EXE 图标与 7 档帧 `app.ico`；400×400 窗口 / 任务栏图标；顶栏以 XAML 矢量重绘 `icon.svg`；SQLite 数据库 `%LOCALAPPDATA%\LanScanBridge\bridge.db`（WAL） |

### Android 扫码端（Kotlin / Jetpack Compose / Room）

| 模块 | 能力 |
| --- | --- |
| 采集键 | `CaptureController` 状态机（待机 / 单次 / 连续）：默认待机，单击单扫、再次单击取消，识别成功后自动回待机；按住连续扫、松开停止；离开页面 / 退后台 / 断连自动取消 |
| 扫码识别 | CameraX `PreviewView` + `ImageAnalysis`（`KEEP_ONLY_LATEST`）+ ML Kit `barcode-scanning:17.3.0`（`FORMAT_ALL_FORMATS`，离线）；待机时跳过解码以省电；带取景框覆盖层、状态胶囊、结果卡片与手动输入框 |
| 防重复 | `ScanDebounce` 帧级判定：持续在画面中的条码只发一次；移开超过设定间隔（0.5 / 1 / 2 s）后才允许再次扫描；同帧多码只取一个 |
| 连接与发现 | `DiscoveryManager` 1.5 s 探测 / 6 s TTL；`BridgeClient` 负责配对、令牌认证、15 s 心跳（8 s pong 超时）、指数退避重连（1 / 2 / 3 / 5 s）、已配对电脑自动重连；支持手动 IP / 端口 |
| 页面 | 扫码、连接、记录、设置四个标签页；记录页展示最近 300 条（Room）；设置页含设备名、提示音、振动、防重间隔、自动连接与关于 |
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
3. 回到扫码页，**单击**采集键扫单个条码，或**按住**采集键连续扫描。
4. 条码经 TCP 发送到电脑，电脑去重并写入 SQLite，再键入当前焦点窗口并回车；手机收到回执并展示状态。

---

## 快速开始

### 电脑端（Windows 10 / 11 x64）

1. 从 [Releases](https://github.com/vic4728/LanScanBridge/releases/latest) 下载 `LanScanBridge.exe` 并双击运行。默认**后台启动**，托盘常驻扫描枪图标，不弹主窗口。
2. 双击托盘图标（或再次运行 `LanScanBridge.exe --show`）打开控制面板，查看左上角的 **6 位配对码**。
3. 防火墙首次询问时选择**允许**（专用网络）；若未弹窗，以管理员身份运行一次 `scripts/firewall-allow.ps1` 放行 UDP 45678 与 TCP 45679。
4. 保持电脑端运行即可；后续连接与扫码无需再操作电脑。

### 手机端（Android 8.0+）

1. 从 [Releases](https://github.com/vic4728/LanScanBridge/releases/latest) 下载 `LanScanBridge-1.0.0-debug.apk` 并安装（需允许「安装未知来源应用」）。
2. 打开应用并授予**相机权限**，默认进入「扫码」页。
3. 切到「连接」页，稍候片刻，同一 Wi‑Fi 下的电脑会出现在「局域网中的电脑」列表，点击连接/配对并输入 6 位配对码。路由器禁用广播或跨网段时，点击「手动输入 IP 地址连接」（端口默认 `45679`）。
4. 连接成功后回到「扫码」页：默认待机，对准条码后**单击**采集键扫一个，或**按住**采集键连续扫码，松开即停。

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
| PC | `pc/src/LanScanBridge.Core` | 协议编解码、SQLite 仓库、配对与令牌、UDP 发现应答、扫描协调、TCP 服务（无 UI 依赖） |
| PC | `pc/src/LanScanBridge.App` | WPF 控制面板、托盘图标、`SendInput` 键盘注入、前台窗口跟踪、开机自启、品牌图标 |
| PC | `pc/tests/LanScanBridge.Tests` | xUnit 单元测试（36 项） |
| Android | `android/app/src/main/java/com/lanscan/bridge` | `data`（Room / 设置 / 反馈）、`net`（协议 / 客户端 / 发现）、`scanner`（相机 / 识别 / 防重 / 采集键）、`ui`（Compose 页面） |
| Android | `android/app/src/test/...` | JVM 单元测试（19 项） |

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

# Android：JVM 单元测试 + Debug APK（输出 dist\android\LanScanBridge-1.0.0-debug.apk）
.\scripts\build-android.ps1

# 或直接使用原始命令
dotnet test pc\tests\LanScanBridge.Tests\LanScanBridge.Tests.csproj -c Release
cd android; .\gradlew.bat testDebugUnitTest assembleDebug
```

> PC 发布包为 Windows x64 自包含单文件（无需安装 .NET）；Android 发布包为 debug 签名，可直接侧载安装。如需正式签名，请在 `android/app/build.gradle.kts` 中配置自己的 release keystore 后执行 `assembleRelease`。

---

## 测试与验证

详见 [`docs/TEST-REPORT.md`](docs/TEST-REPORT.md)。摘要：

- **PC 单元测试（xUnit）**：**36 项全部通过**——协议读写（分块流、CRLF、超长行）、仓库与设置持久化、配对码 / 令牌 / 限流 / 锁定期、去重与暂停、时间窗口统计、TCP 服务全流程（发现 offer、hello / 配对 / 令牌重连、重放重复、无效令牌、尝试次数限制、非法首消息、超长帧后服务仍健康、配对事件通知）。
- **Android 单元测试（JUnit4，JVM）**：**19 项全部通过**——协议消息构造与解析、`JsonLineReader`、帧级防重、码制 / 状态标签（`ProtocolTest` 11 项），以及采集键状态机 `CaptureControllerTest` 8 项（初始待机、单击单扫与取消、单扫后自动待机、按住连续、单击停止残留连续、松手回待机、单次切连续、重置）。
- **PC 端实测**：使用脚本模拟手机完成配对、令牌重连、二维码 / 中文条码注入记事本并自动回车、焦点自动回退、重复扫描拦截、暂停接收、UDP offer、单实例唤醒、关闭面板后继续服务；发布版单文件独立启动与端口监听。
- **Android 模拟器联调（Pixel_10，Android 16，x86_64）**：安装与相机授权、手动 `10.0.2.2` 连接、首次配对、令牌免密重连（重启电脑端后自动恢复）、虚拟场景识别 Code 128 条码 `DS-1704ZJ` 并键入电脑记事本、手动输入条码、历史记录与设置页。
- **采集键专项（模拟器）**：待机 8 秒内画面中有条码但电脑端 0 条记录；单击产生 1 条后自动回待机；按住约 7 秒持续处于连续采集并产生 3 条（记事本键入 3 行）；松开后 10 秒无新增记录。
- **品牌图标专项**：PE 资源校验 `icon.ico` 7/7 帧原样嵌入；托盘空闲 / 已连接（青点）/ 暂停（琥珀点）三态截屏校验；控制面板顶栏、Android 桌面图标与设置页矢量 logo 截屏校验。
- **尚未在真机验证**：物理手机与电脑同 Wi‑Fi 的 UDP 广播自动发现（PC 侧 UDP 响应与 Android 侧协议均已分别验证，模拟器用户态网络不转发 LAN 广播）；真机连续扫码手感与弱光 / 多码制识别。

---

## 常见问题

- **手机搜不到电脑**：确认电脑端正在运行、手机与电脑处于同一 Wi‑Fi（未开启 AP 隔离 / 访客网络）；确认防火墙放行 UDP 45678、TCP 45679（运行 `scripts/firewall-allow.ps1`）；或直接手动输入电脑 IP。
- **配对码错误**：配对码每 5 分钟轮换，过期后点击面板「刷新配对码」重新输入；连续错误达到上限后会短暂锁定，请稍候再试。
- **扫到条码但电脑没输入**：查看手机结果卡片——`已键入` 表示电脑已成功键入；`失败` 查看电脑返回原因（常见：前台窗口以管理员权限运行，需以管理员身份运行 LanScan Bridge）；`已暂停` 表示面板开启了暂停接收；`已拦截` 表示在电脑防重窗口内判定为重复扫描。
- **电脑没有弹出主窗口**：这是默认的后台运行行为。双击托盘图标或再次运行 `LanScanBridge.exe --show` 即可打开面板。
- **对准条码手机没有反应**：这是防误扫的默认行为——扫码页默认「采集已关闭」，需要**单击**采集键扫一个条码，或**按住**采集键连续扫码；同时确认顶部已连接电脑。
- **同一条码想连续扫两次**：把手机移开条码超过「防重复扫描间隔」（默认 1 秒）再对准即可，可在手机「设置」中调为 0.5 秒。
- 更多步骤与界面说明见 [`docs/USER-GUIDE.md`](docs/USER-GUIDE.md)。

---

## 目录结构

```
LanScanBridge
├─ pc/                              Windows 接收端（.NET 10 解决方案 LanScanBridge.slnx）
│  ├─ src/LanScanBridge.Core/       协议、SQLite 仓库、配对、UDP 发现、扫描协调、TCP 服务
│  ├─ src/LanScanBridge.App/        WPF 控制面板 + 托盘 + SendInput 键盘注入 + 焦点跟踪
│  └─ tests/LanScanBridge.Tests/    xUnit 单元测试（36 项）
├─ android/                         Android 扫码端（Kotlin 2.0.21 + Compose + Room + CameraX + ML Kit）
│  └─ app/src/main/java/com/lanscan/bridge/
│     ├─ data/                      设置、反馈、Room 数据库（Entities / Daos / AppDatabase）
│     ├─ net/                       Protocol、JsonLineReader、BridgeClient、DiscoveryManager
│     ├─ scanner/                   BarcodeAnalyzer、CameraPreview、ScanDebounce、CaptureController
│     ├─ ui/                        Theme、Components、AppRoot、Scan / Connect / History / Settings
│     ├─ LanScanApp.kt              应用级单例容器
│     ├─ MainViewModel.kt           状态与业务编排
│     └─ MainActivity.kt            入口
├─ docs/                            PROTOCOL.md、USER-GUIDE.md、TEST-REPORT.md
│  ├─ screenshots/                  界面实拍截图（PC 控制面板 + Android 各页面）
│  └─ assets/                       README 横幅图
├─ scripts/                         build-pc.ps1、build-android.ps1、firewall-allow.ps1
├─ img/                             品牌图标源文件（icon.svg / icon.png / icon.ico）
└─ README.md
```

---

## 相关文档

| 文档 | 内容 |
| --- | --- |
| [`docs/PROTOCOL.md`](docs/PROTOCOL.md) | 通信协议完整定义：消息字段、约束、错误码与示例 |
| [`docs/USER-GUIDE.md`](docs/USER-GUIDE.md) | 安装、配对、采集键、托盘、控制面板与模拟器联调步骤 |
| [`docs/TEST-REPORT.md`](docs/TEST-REPORT.md) | 单元测试清单、模拟器联调记录、专项验证与已知限制 |
