# AGV 标准接口文档

> **来源文件**：`/Users/yinan/Desktop/AGV标准接口文档.xlsx`（共 17 个工作表）  
> **通用约定**：除特殊说明外，所有接口均使用 HTTP JSON 通讯，请求头 `Content-Type: application/json`。  
> **通用响应结构**：`code` 为 `0` 表示成功，`1` 表示异常/失败；`message` 为提示信息。

---

## 目录与接口总览

| 分类 | # | 接口名称 | 方法 | 接口地址 | 方向 | 备注 |
| :--- | :-: | :--- | :---: | :--- | :---: | :--- |
| **一、系统说明** | 0 | 系统介绍与通讯逻辑 | - | - | - | 一问二答策略、4 种 AGV 状态 |
| **二、任务与流程控制** | 1 | [复合机器人整体控制](#21-复合机器人整体控制) | `POST` | `/device/agv/control` | 服务端 → AGV | 初始化/运行/暂停/终止/等待/充电 |
| | 2 | [控制 AGV 执行任务](#22-控制-agv-执行任务) | `POST` | `/device/agv/startTask` | 服务端 → AGV | 取放任务（`step1` / `step2` / `step3`） |
| | 3 | [控制 AGV 执行工作流](#23-控制-agv-执行工作流) | `POST` | `/device/agv/runFlow` | 服务端 → AGV | 执行指定工作流 |
| | 4 | [服务端通知 AGV 继续](#24-服务端通知-agv-继续) | `POST` | `/device/agv/startAgain` | 服务端 → AGV | 配合 `waitSignal` 放行下一步 |
| **三、状态与信息查询** | 5 | [查询 AGV 当前状态信息](#31-查询-agv-当前状态信息) | `GET` | `/device/agv/getAgvState` | 服务端 → AGV | 主动查询运行状态 |
| | 6 | [查询 AGV 当前位置信息](#32-查询-agv-当前位置信息) | `GET` | `/device/agv/getAgvStation` | 服务端 → AGV | 主动查询站点/区间 |
| | 7 | [查询 AGV 当前库位状态](#33-查询-agv-当前库位状态) | `GET` | `/device/agv/getSlotState` | 服务端 → AGV | 主动查询车载库位有无 |
| **四、AGV 回调上报** | 8 | [AGV 任务执行状态（回调）](#41-agv-任务执行状态回调) | `POST` | `/device/agv/taskState` | AGV → 服务端 | 任务运行中/完成/失败回传 |
| | 9 | [AGV 通知等待下一步信号（回调）](#42-agv-通知服务端需要等待下一步信号回调) | `POST` | `/device/agv/waitSignal` | AGV → 服务端 | 到达协同点等待服务端放行 |
| | 10 | [上传 AGV 当前状态信息（回调）](#43-上传-agv-当前状态信息回调) | `POST` | `/device/agv/state` | AGV → 服务端 | 定时 5s 上报状态/电量 |
| | 11 | [上传 AGV 当前位置信息（回调）](#44-上传-agv-当前位置信息回调) | `POST` | `/device/agv/station` | AGV → 服务端 | 定时 5s 上报当前位置 |
| | 12 | [上传 AGV 当前库位状态（回调）](#45-上传-agv-当前库位状态回调) | `POST` | `/device/agv/slotState` | AGV → 服务端 | 定时 5s 上报库位状态 |
| **五、原子控制（选配）** | 13 | [控制 AGV 移动（选配）](#51-控制-agv-移动选配) | `POST` | `/device/agv/startMoving` | 服务端 → AGV | 点对点移动 |
| | 14 | [控制机械臂移动（选配）](#52-控制机械臂移动选配) | `POST` | `/device/arm/startMoving` | 服务端 → AGV | 固定点位或空间坐标集合 |
| | 15 | [控制视觉定位及识别有无（选配）](#53-控制视觉定位及识别有无选配) | `GET` | `/device/camera/action` | 服务端 → AGV | 拍照定位 / 识别有无 |
| | 16 | [控制夹爪移动（选配）](#54-控制夹爪移动选配) | `POST` | `/device/claw/startMoving` | 服务端 → AGV | 夹爪开合至目标位置 |

> **说明**：原文档中部分路径未带前导斜杠（如 `device/agv/state`），上表已统一规范为 `/device/...`。

---

## 一、系统介绍与通讯逻辑

### 1.1 AGV 状态枚举

| 状态值 | 中文含义 | 说明 |
| :--- | :--- | :--- |
| `Idle` | 空闲 | 可接受外部任务 |
| `Runing` | 正在运行 | 运行中，不接收外部任务（原文档拼写为 `Runing`） |
| `Error` | 故障 | 有故障，不接收外部任务 |
| `Charging` | 充电中 | 充电中，不接收外部任务 |

### 1.2 外部接口通讯逻辑（一问二答策略）

外部系统给 AGV 发送任务并执行时，遵循**一问二答**策略：
1. **同步受理（第一答）**：AGV 收到指令后先做格式校验；若格式错误立即返回错误原因；若校验通过则同步返回成功并开始执行。
2. **异步回调（第二答）**：指令执行完成或失败时，AGV 通过回调接口（`/device/agv/taskState`）通知外部系统最终结果。

---

## 二、任务与流程控制（服务端 → AGV）

### 2.1 复合机器人整体控制

- **接口方式**：`POST`
- **接口地址**：`/device/agv/control`
- **接口描述**：复合机器人整体控制

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `command` | 指令 | `int` | Y | `1`: 初始化，`2`: 运行，`3`: 暂停，`4`: 终止，`5`: 去等待位置，`6`: 去充电位置 |

**请求示例**
```json
{
  "command": 5
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

### 2.2 控制 AGV 执行任务

- **接口方式**：`POST`
- **接口地址**：`/device/agv/startTask`
- **接口描述**：通知 AGV 执行取放任务（支持盘/管多步骤组合）

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 任务唯一标识 | `string` | Y | 每个任务对应唯一 ID |
| `agvCmdList` | 指令列表 | `List<AgvCommand>` | Y | 复合取放任务指令集合 |
| └─ `taskType` | 任务类型 | `string` | Y | 操作对象：`1`: 盘，`2`: 管 |
| └─ `plateType` | 盘/管类型 | `string` | Y | 根据高度差动态计算抓取位置（标定时以最低为基准） |
| └─ `step1` | 第一步（取到 AGV 上） | `Object` | N | 从源库位抓取放到 AGV |
| &emsp;└─ `taskName` | 任务名称 | `string` | N | AGV 工作流名称（从抓取位置抓取） |
| &emsp;└─ `sourceArea` | 目标库位 | `string` | N | 盘用 / 管用 |
| &emsp;└─ `sourcePos` | 目标位置 | `string` | N | 盘用 / 管用 |
| &emsp;└─ `agvArea` | AGV 库位 | `string` | N | 盘用 / 管用 |
| &emsp;└─ `agvPos` | 位置 | `string` | N | 盘用 / 管用 |
| &emsp;└─ `sourceStartPos` | 起始位置 | `string` | N | 管用 |
| &emsp;└─ `count` | 抓取数量 | `string` | N | 管用 |
| &emsp;└─ `destinationStartPos` | 放置起始位置 | `string` | N | 管用 |
| └─ `step2` | 第二步（AGV 移动） | `Object` | N | AGV 移动到目标站点 |
| &emsp;└─ `taskName` | 任务名称 | `string` | N | AGV 工作流名称 |
| &emsp;└─ `agvStationName` | AGV 站点名称 | `string` | N | AGV 要移动到的站点名称 |
| └─ `step3` | 第三步（从 AGV 放到目标位） | `Object` | N | 从 AGV 抓取放到目标库位 |
| &emsp;└─ `taskName` | 任务名称 | `string` | Y | AGV 工作流名称（从 AGV 上抓取） |
| &emsp;└─ `agvArea` | AGV 库位 | `string` | N | 盘用 / 管用 |
| &emsp;└─ `agvPos` | 位置 | `string` | N | 盘用 / 管用 |
| &emsp;└─ `desArea` | 目标库位 | `string` | N | 盘用 / 管用 |
| &emsp;└─ `desPos` | 目标位置 | `string` | N | 盘用 / 管用 |
| &emsp;└─ `sourceStartPos` | 起始位置 | `string` | N | 管用 |
| &emsp;└─ `count` | 抓取数量 | `string` | N | 管用 |
| &emsp;└─ `destinationStartPos` | 放置起始位置 | `string` | N | 管用 |

**请求示例**
```json
{
  "taskId": "TASK_20260516_001",
  "agvCmdList": [
    {
      "taskType": "1",
      "plateType": "Plate_5",
      "step1": {
        "taskName": "C_2",
        "sourceArea": "C_2",
        "sourcePos": "1",
        "agvArea": "HC_2",
        "agvPos": "1",
        "sourceStartPos": "1",
        "count": "1",
        "destinationStartPos": "1"
      },
      "step2": {
        "taskName": "AgvMove",
        "agvStationName": "AP5"
      },
      "step3": {
        "taskName": "C_1",
        "agvArea": "HC_1",
        "agvPos": "1",
        "desArea": "C_1",
        "desPos": "1",
        "sourceArea": "A区",
        "sourcePos": "A-01",
        "sourceStartPos": "1",
        "count": "10",
        "destinationStartPos": "1"
      }
    }
  ]
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

### 2.3 控制 AGV 执行工作流

- **接口方式**：`POST`
- **接口地址**：`/device/agv/runFlow`
- **接口描述**：通知 AGV 执行指定工作流

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 任务唯一标识 | `string` | Y | 每个任务对应唯一 ID |
| `taskName` | 任务名称 | `string` | N | 工作流名称/编号 |

**请求示例**
```json
{
  "taskId": "TASK_20260516_001",
  "taskName": "1"
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

### 2.4 服务端通知 AGV 继续

- **接口方式**：`POST`
- **接口地址**：`/device/agv/startAgain`
- **接口描述**：服务端通知 AGV 继续执行（配合 `/device/agv/waitSignal` 使用）

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 任务 ID | `string` | Y | 待继续的任务 ID |

**请求示例**
```json
{
  "taskId": "1"
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

## 三、状态与信息查询（服务端 → AGV）

### 3.1 查询 AGV 当前状态信息

- **接口方式**：`GET`
- **接口地址**：`/device/agv/getAgvState`
- **请求参数**：无

**响应参数**

| 参数代码 | 参数名称 | 数据格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `state` | 状态 | `int` | `1`: idle（未运行/空闲中），`2`: runing（运行中），`3`: charging（充电中），`4`: error（错误） |

**响应示例**
```json
{
  "state": 1
}
```

---

### 3.2 查询 AGV 当前位置信息

- **接口方式**：`GET`
- **接口地址**：`/device/agv/getAgvStation`
- **请求参数**：无

**响应参数**

| 参数代码 | 参数名称 | 数据格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `station` | 当前位置 | `string` | `LM1`: 在某一站点未移动；`LM1-LM2`: 在 LM1 与 LM2 间移动 |

**响应示例**
```json
{
  "station": "LM1"
}
```

---

### 3.3 查询 AGV 当前库位状态

- **接口方式**：`GET`
- **接口地址**：`/device/agv/getSlotState`
- **请求参数**：无

**响应参数**

| 参数代码 | 参数名称 | 数据格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `slotState` | AGV 库位状态 | `string` | 分号分隔的库位有无描述 |

**响应示例**
```json
{
  "slotState": "1:有;2:无;3:有;4:无"
}
```

---

## 四、AGV 回调上报（AGV → 服务端）

### 4.1 AGV 任务执行状态（回调）

- **接口方式**：`POST`
- **接口地址**：`/device/agv/taskState`
- **接口功能**：AGV 启动任务后，异步回传任务执行状态

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 任务唯一标识 | `string` | Y | 每个任务对应唯一 ID |
| `runState` | 任务执行状态 | `string` | Y | `1`: RUNING（正在执行），`2`: DONE（执行完成），`255`: ERROR（执行失败） |

> 原文档中 `runState` 的参数名称误写为「样本集合」，实际含义为任务执行状态。

**请求示例**
```json
{
  "taskId": "1",
  "runState": "1"
}
```

**响应示例**（支持标准返回或携带 `data.deviceId`）
```json
{
  "code": 0,
  "message": "接口调用成功",
  "data": {
    "deviceId": "agv1"
  }
}
```

---

### 4.2 AGV 通知服务端需要等待下一步信号（回调）

- **接口方式**：`POST`
- **接口地址**：`/device/agv/waitSignal`
- **接口功能**：AGV 到达协同节点时通知服务端挂起，等待服务端调用 `/device/agv/startAgain` 放行

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 当前任务 ID | `string` | Y | 任务唯一标识 |
| `agvStation` | 当前 AGV 位置 | `string` | Y | 如 `AP1` |

**请求示例**
```json
{
  "taskId": "1",
  "agvStation": "AP1"
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

### 4.3 上传 AGV 当前状态信息（回调）

- **接口方式**：`POST`
- **接口地址**：`/device/agv/state`
- **接口功能**：定时（5s）上传 AGV 运行状态

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `state` | 状态 | `Integer` | Y | `1`: idle，`2`: runing，`3`: charging，`4`: error |
| *(未命名)* | 电量 | `Integer` | Y | **注意**：原 Excel 未填写参数代码，联调时需与厂商确认字段名 |

**请求示例**
```json
{
  "state": 1
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

### 4.4 上传 AGV 当前位置信息（回调）

- **接口方式**：`POST`
- **接口地址**：`/device/agv/station`
- **接口功能**：定时（5s）上传 AGV 位置信息

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `station` | 当前位置 | `string` | Y | `LM1`: 停留在站点；`LM1-LM2`: 在两站点间移动 |

> **注意**：原 Excel 请求示例误写为 `{"state": 1}`，按参数定义应传 `station`。

**请求示例**
```json
{
  "station": "LM1"
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

### 4.5 上传 AGV 当前库位状态（回调）

- **接口方式**：`POST`
- **接口地址**：`/device/agv/slotState`
- **接口功能**：定时（5s）上传 AGV 车载库位状态

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `slotState` | AGV 库位状态 | `string` | Y | 格式如 `1:有;2:无;3:有;4:无` |

**请求示例**
```json
{
  "slotState": "1:有;2:无;3:有;4:无"
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

## 五、原子控制接口（选配，服务端 → AGV）

### 5.1 控制 AGV 移动（选配）

- **接口方式**：`POST`
- **接口地址**：`/device/agv/startMoving`
- **接口描述**：通知 AGV 从当前点移动到下一个站点

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 任务唯一标识 | `string` | Y | 每个任务对应唯一 ID |
| `destination` | 目的地 | `string` | Y | 目标站点编码，如 `LM1` |

**请求示例**
```json
{
  "taskId": "2",
  "destination": "LM1"
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

### 5.2 控制机械臂移动（选配）

- **接口方式**：`POST`
- **接口地址**：`/device/arm/startMoving`
- **接口描述**：通知机械臂移动到固定点位或空间坐标点集合（基座坐标系）

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 任务唯一标识 | `string` | Y | 每个任务对应唯一 ID |
| `destination` | 目的地 | `string` | N | 机械臂固定点位名（与 `points` 二选一） |
| `speed` | 运行速度 | `int` | N | 默认 `15`（即以 15% 速度运行） |
| `points` | 空间坐标点集合 | `List<Point>` | N | 基座坐标系点位集 |
| └─ `x` | x 轴位置 | `string` | - | - |
| └─ `y` | y 轴位置 | `string` | - | - |
| └─ `z` | z 轴位置 | `string` | - | - |
| └─ `rx` | rx 偏转 | `string` | - | - |
| └─ `ry` | ry 偏转 | `string` | - | - |
| └─ `rz` | rz 偏转 | `string` | - | - |

**请求示例（固定点位）**
```json
{
  "taskId": "2",
  "destination": "Toc_get",
  "speed": 20,
  "points": null
}
```

**请求示例（空间坐标）**
```json
{
  "taskId": "2",
  "destination": null,
  "speed": 20,
  "points": [
    {
      "x": "123.46",
      "y": "234.56",
      "z": "345.67",
      "rx": "0",
      "ry": "0",
      "rz": "180"
    }
  ]
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

### 5.3 控制视觉定位及识别有无（选配）

- **接口方式**：`GET`（原文档标注为 `Get` 且带 JSON 请求体，联调时建议确认是 Query 参数还是 `POST` JSON）
- **接口地址**：`/device/camera/action`
- **接口描述**：通知视觉进行拍照定位或者识别有无

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 任务唯一标识 | `string` | Y | 每个任务对应唯一 ID |
| `command` | 指令 | `string` | Y | `1`: 定位，`2`: 识别有无 |
| `point` | 当前点位 | `string` | Y | 拍照点位（已存在本地） |

> **注意**：原 Excel 请求示例将 `command` 误写为 `destination`。

**请求示例**
```json
{
  "taskId": "2",
  "command": "1",
  "point": "Toc_cam"
}
```

**响应参数**

| 参数代码 | 参数名称 | 数据格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `code` | 状态 | `int` | `0` 成功，`1` 异常 |
| `message` | 消息 | `string` | 提示信息 |
| `data` | 返回数据 | `string` | 识别有无返回 `"true"`/`"false"`；定位返回 `"x:15,y:20,rz:0.015"` |

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功",
  "data": "x:15,y:20,rz:0.015"
}
```

---

### 5.4 控制夹爪移动（选配）

- **接口方式**：`POST`
- **接口地址**：`/device/claw/startMoving`
- **接口描述**：通知夹爪开合到某个角度/位置

**请求参数**

| 参数代码 | 参数名称 | 数据格式 | 必填 | 说明 |
| :--- | :--- | :--- | :-: | :--- |
| `taskId` | 任务唯一标识 | `string` | Y | 每个任务对应唯一 ID |
| `deviceId` | 夹爪 | `string` | Y | `1`: 夹爪 1，`2`: 夹爪 2 |
| `position` | 目的地 | `string` | Y | 夹爪需要到达的位置 |

> **注意**：原 Excel 请求示例中 `deviceId` 误写为 `"LM1"`，按参数说明应为 `"1"` 或 `"2"`。

**请求示例**
```json
{
  "taskId": "2",
  "deviceId": "1",
  "position": "80"
}
```

**响应示例**
```json
{
  "code": 0,
  "message": "接口调用成功"
}
```

---

## 六、原文档待与厂商确认清单

整理过程中发现原 Excel 存在以下几处字段/格式不一致，联调前建议向厂商确认：

1. `/device/agv/state`（定时上报状态）：参数表中有一行「电量（Integer, Y）」但缺少参数代码。
2. `/device/agv/station`（定时上报位置）：请求示例误写为 `{"state": 1}`，应确认实际字段为 `station`。
3. `/device/camera/action`（视觉定位）：请求方式标为 `GET` 但附带 JSON Body，且示例中将 `command` 误写为 `destination`。
4. `/device/claw/startMoving`（夹爪控制）：示例中 `deviceId` 误写为 `"LM1"`（参数说明为 `1` / `2`）。
5. 多个接口的数值字段（如 `command`、`speed`、`taskId`）在参数类型与示例之间存在 `int` / `string` 混用。
