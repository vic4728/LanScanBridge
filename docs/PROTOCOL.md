# LanScan Bridge 通信协议（版本 1）

两端（C# `LanScanBridge.Core` 与 Kotlin `com.lanscan.bridge.net.Protocol`）实现同一份协议；
`protocol` 字段均为 `1`，任一端收到不支持的版本都会拒绝（TCP 以 `error` 回应或在发现阶段忽略）。

- 编码：UTF‑8，无 BOM。
- TCP 帧格式：**一行一个 JSON 对象**，以单个 `\n` 结尾；读取端兼容 `\r\n`；单行上限 **65 536 字节**（含换行前内容），超限即断开连接。
- 端口：发现 **UDP 45678**，数据 **TCP 45679**（`offer` 中会携带实际端口）。
- 魔术字：发现报文使用 `"magic":"LSB1"`，TCP 消息不带该字段。

---

## 1. 局域网发现（UDP 45678）

### 1.1 手机 → 广播：`discover`

每 1.5 秒向 `255.255.255.255:45678` 以及每个已启用非回环网卡的广播地址发送；不期待回复即丢弃（UDP）。

```json
{"magic":"LSB1","type":"discover","protocol":1,"deviceId":"2aed9a1c-...","deviceName":"Pixel 10"}
```

| 字段 | 说明 |
| --- | --- |
| `magic` | 固定 `LSB1` |
| `type` | `discover` |
| `protocol` | `1` |
| `deviceId` | 手机设备 ID（1–64 字符，`A–Z a–z 0–9 - _ . :`） |
| `deviceName` | 手机显示名（≤64 字符） |

### 1.2 电脑 → 单播：`offer`

电脑收到合法 `discover` 后向来源地址与来源端口单播回复：

```json
{"magic":"LSB1","type":"offer","protocol":1,"instanceId":"6b67914f5ef94541b558adae53e6b2d3","name":"VIC-AMD","port":45679,"paired":true}
```

| 字段 | 说明 |
| --- | --- |
| `instanceId` | 电脑端实例 ID（32 位十六进制，持久化在 SQLite） |
| `name` | 电脑名 |
| `port` | TCP 数据端口 |
| `paired` | 该 `deviceId` 是否已在本机配对（用于界面提示） |

**安全约束**：`offer` 以及任何广播/单播发现报文都不包含配对码或访问令牌。

手机侧对 `offer` 的处理：校验 `magic/type/protocol/instanceId/port`；以 `instanceId` 去重；6 秒未再收到该实例的
`offer` 则从列表移除；列表按名称、地址排序。

---

## 2. TCP 会话（默认 45679）

### 2.1 状态机

```
连接建立
   │  客户端必须先发送 hello（10 秒内）
   ▼
ExpectHello ──(hello 携带有效 token)──► Authenticated ──► hello_ok
   │
   ├──(hello 无 token / token 无效)──► AwaitingPair ──► pair_required
   │                                         │
   │                                         ├─ pair(正确) ──► pair_ok ──► Authenticated
   │                                         ├─ pair(错误) ──► pair_error（累计 5 次失败断开）
   │                                         └─ 6 分钟无有效配对 ──► 断开
   ▼
已认证后：scan / ping；空闲 75 秒断开；心跳异常/写超时 10 秒断开
```

### 2.2 客户端 → 服务端

| `type` | 字段 | 说明 |
| --- | --- | --- |
| `hello` | `protocol`(1), `deviceId`, `deviceName`, `appVersion`, 可选 `token` | 首条消息，必须在 10 秒内发送 |
| `pair` | `code`（6 位数字字符串） | 仅在 `pair_required` 后有效 |
| `scan` | `scanId`（≤64）, `code`（1–4096 字符）, `format`（≤32，规范化为大写字母/数字/`_`/`-`，否则 `UNKNOWN`）, 可选 `scannedAt`（Unix 毫秒，扫描时刻） | 仅在已认证会话中有效 |
| `ping` | 无 | 心跳，每 15 秒；服务端回复 `pong` |

示例：

```json
{"type":"hello","protocol":1,"deviceId":"2aed9a1c-...","deviceName":"Pixel 10","appVersion":"1.0.0","token":"<base64url>"}
{"type":"pair","code":"123456"}
{"type":"scan","scanId":"9d8b6f8d-...","code":"DS-1704ZJ","format":"CODE_128","scannedAt":1798656396000}
{"type":"ping"}
```

### 2.3 服务端 → 客户端

| `type` | 字段 | 触发条件 |
| --- | --- | --- |
| `hello_ok` | `serverName`, `instanceId`, `autoEnter` | `hello` 携带的令牌有效 |
| `pair_required` | `serverName`, `instanceId` | 需要配对（无令牌、令牌无效/已被吊销） |
| `pair_ok` | `serverName`, `instanceId`, `token`, `autoEnter` | 配对码正确；同时更新已配对设备并更换配对码 |
| `pair_error` | `message`, `retryAfterMs`, `attemptsRemaining` | 配对码错误/格式不对/被锁定；`attemptsRemaining` 为当前连接剩余次数 |
| `scan_ack` | `scanId`, `status` ∈ `ok`/`duplicate`/`paused`/`error`, `injected`(bool), 可选 `message` | 对每个 `scan` 的确认 |
| `pong` | 无 | 对 `ping` 的回复 |
| `error` | `code`, `message` | 协议错误（见 2.5） |

`scan_ack.status` 含义：

| 状态 | `injected` | 说明 |
| --- | --- | --- |
| `ok` | `true` | 已成功向当前前台窗口键入（自动回车取决于电脑端开关 `autoEnter`） |
| `duplicate` | `false` | 同一手机同一内容在防重窗口内重复到达且此前已成功键入；例如 `message`：「短时间内重复扫描，已自动抑制。」 |
| `paused` | `false` | 电脑端处于「暂停接收」，扫描已记录但未键入；恢复后不会因此抑制真实扫描 |
| `error` | `false` | 记录或注入失败（如 `SendInput` 被 UIPI 拦截、数据库写入失败），`message` 给出原因 |

示例：

```json
{"type":"hello_ok","serverName":"VIC-AMD","instanceId":"6b67914f...","autoEnter":true}
{"type":"pair_required","serverName":"VIC-AMD","instanceId":"6b67914f..."}
{"type":"pair_ok","serverName":"VIC-AMD","instanceId":"6b67914f...","autoEnter":true,"token":"q8V3..."}
{"type":"pair_error","message":"配对码不正确。","retryAfterMs":0,"attemptsRemaining":4}
{"type":"scan_ack","scanId":"9d8b6f8d-...","status":"ok","injected":true}
{"type":"error","code":"not_authenticated","message":"请先完成配对再发送扫描结果。"}
```

### 2.4 超时与限制

| 项目 | 值 |
| --- | --- |
| TCP 连接超时（手机发起） | 4 秒 |
| 首消息（hello）超时 | 10 秒 |
| 等待配对空闲超时 | 6 分钟 |
| 已认证会话空闲超时 | 75 秒（电脑端无任何入站消息）；手机端以 15 秒 ping 维持 |
| 写超时 | 10 秒 |
| 手机端 pong 等待超时 | 8 秒（超时则主动断开并重连） |
| 单行上限 | 64 KB（超限直接断开，不再发送错误帧以避免与 TCP RST 竞争） |
| 重连退避（手机端） | 1 / 2 / 3 / 5 秒（之后保持 5 秒） |

### 2.5 错误码（`type:"error"`）

| `code` | 说明 |
| --- | --- |
| `bad_json` | 收到的行不是有效的 JSON 对象 |
| `expected_hello` | 连接后首条消息不是 `hello` |
| `bad_hello` | `hello` 字段无效（协议版本不支持、`deviceId` 缺失或格式非法、`token` 过长等） |
| `not_authenticated` | 未认证时发送 `scan` |
| `unexpected_message` | 等待配对时发送了非 `pair` 的消息 |
| `already_authenticated` | 已认证后再次发送 `hello`/`pair` |
| `unknown_type` | 不支持的 `type`（含缺失） |

超长帧（>64 KB）不返回错误帧，服务端直接关闭连接；手机端随后进入重连流程。

---

## 3. 配对与令牌

- 配对码：6 位数字，密码学随机（`RandomNumberGenerator.GetInt32(0, 1_000_000)`），有效期 5 分钟，
  到期自动轮换，配对成功立即更换。
- 令牌：配对成功时生成 256 位随机数（Base64URL 编码）；电脑端 SQLite 只保存 `SHA-256(token)` 十六进制摘要，
  校验时使用恒定时间比较。
- 失败限制：
  - 单连接最多 5 次配对失败，达到后断开该连接；
  - 全局滑动窗口：60 秒内累计 8 次失败 → 锁定 60 秒，锁定期内所有配对请求返回 `pair_error`（含 `retryAfterMs`）。
- 吊销：电脑端控制面板「移除」已配对手机 → 删除 `trusted_devices` 记录并断开该设备当前会话；其令牌立即失效，
  再次连接将回到 `pair_required`。

---

## 4. 字段约束

| 字段 | 约束 |
| --- | --- |
| `deviceId` | 1–64 字符，仅 `A–Z a–z 0–9 - _ . :` |
| `deviceName` | 去除控制字符并裁剪至 64 字符；空则使用「电脑」/「Android 手机」 |
| `instanceId` | 1–64 字符（电脑端为 32 位十六进制 GUID） |
| `token` | 可打印 ASCII，≤256 字符 |
| `code`（配对码） | 6 位数字 |
| `scanId` | 1–64 字符，客户端保证唯一（UUID）；重放的 `scanId` 直接返回 `duplicate` 而不入库 |
| `code`（条码内容） | 1–4096 字符；为空或超长返回 `error` ack 且不入库 |
| `format` | 规范化为大写字母/数字/`_`/`-`（≤32），否则 `UNKNOWN` |

---

## 5. 端到端时序（首次配对 + 扫码）

```
手机                                        电脑
 │ discover (UDP 广播) ──────────────────────►│
 │ ◄──────────────────────────── offer (单播) │
 │ TCP connect 45679                          │
 │ hello (无 token) ─────────────────────────►│
 │ ◄──────────────────────────── pair_required│  （面板高亮配对请求 / 托盘气泡）
 │ pair {code} ──────────────────────────────►│  校验配对码、生成 token、轮换配对码
 │ ◄────── pair_ok {token,...}                │
 │ （手机保存 known_hosts）                    │
 │ scan {scanId, code, format} ──────────────►│  去重 → SQLite 记录 → SendInput 键入+回车
 │ ◄──────── scan_ack {status:"ok",injected}  │
 │ （手机更新本地记录与卡片状态）               │
 │ ping ─────────────────────────────────────►│
 │ ◄──────────────────────────────────── pong │
```

---

## 6. 兼容性约定

- 客户端与电脑端必须 `protocol == 1`；后续不兼容变更将递增版本号。
- 服务端忽略未知字段；客户端忽略未知 `type`（映射为 `Unknown` 继续读取后续行）。
- 手机端在收到 `pair_required` 后会把 `instanceId`、`serverName` 写回连接目标，因此即使通过手动 IP 连接，
  配对成功后也能保存正确的实例 ID 与名称用于后续免密重连。
