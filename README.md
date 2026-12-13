# Vocabulary（背单词）

一个跑在 Android 上的背单词 App，同时对外开放局域网 HTTP API 和 MCP 服务。

不只是"能用"的背单词工具——它的核心想法是：**把背诵数据交出去，让 Agent 来决定今天背什么。**

- 你在手机上看卡、评分，数据存在本机 SQLite
- Agent（Claude Code、Trae 等任何支持 MCP 的客户端）通过局域网读取你的进度
- Agent 可以覆盖今天的复习计划：挑哪些词、按什么顺序、背多少

## 功能

**导入**
- CSV 词书导入，自动识别中英文表头
- 兼容 UTF-8 / UTF-8 BOM / GBK 编码，逗号与分号分隔
- 正确处理引号内的逗号、换行、转义双引号
- 音标自动剥离首尾斜杠

**背诵**
- 翻卡式：先回想，翻面看释义与例句
- 四档评分，按档位推进下次复习时间
- Agent 写入的计划优先于内置兜底队列

**Agent 接入**
- Bearer token 鉴权的局域网 REST API（8 个端点）
- Python MCP 代理，把接口翻译成 Agent 可直接调用的工具
- 前台服务保活，通知栏可一键停止，30 分钟无请求自动关闭

## 架构

```
┌─────────────────────────────────────────────┐
│ Android App                                 │
│  Compose UI ── ViewModel ── Repository      │
│                    │                        │
│                 Room (SQLite, 7 表)         │
│                    │                        │
│            LocalApiServer (Ktor CIO)        │
│              /api/*  Bearer token           │
└────────────────────┬────────────────────────┘
                     │ HTTP (局域网)
┌────────────────────▼────────────────────────┐
│ Python MCP 代理 (mcp/vocab_mcp/server.py)   │
│  8 个工具，stdio 传输                        │
└────────────────────┬────────────────────────┘
                     │ MCP
              ┌──────▼──────┐
              │  Agent 客户端 │
              └─────────────┘
```

## 目录结构

```
app/src/main/java/com/vocabulary/app/
├── api/                    Ktor 服务、DTO、局域网地址探测
├── data/
│   ├── csv/                CSV 解析与导入
│   ├── db/                 Room 实体、DAO、数据库
│   ├── study/              队列组装、评分落库、兜底排程
│   └── SettingsStore.kt    令牌与端口持久化
├── service/                前台服务 + 空闲看门狗
└── ui/                     词书列表、学习页、Agent 接入设置页
mcp/
├── vocab_mcp/server.py     MCP 服务（8 个工具）
├── verify_client.py        端到端自检脚本
├── config.example.json     连接配置模板
└── trae-mcp.example.json   MCP 客户端注册模板
sample/example-wordbook.csv 20 词示例词书
```

## 快速开始

**环境要求**：JDK 17、Android SDK（compileSdk 37）、minSdk 26

```bash
# 构建
./gradlew :app:assembleDebug

# 单元测试
./gradlew :app:test
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`，安装到手机后：

1. 点「导入词书」，选择 CSV 文件（可用 `sample/example-wordbook.csv` 试）
2. 点右上角齿轮 →「Agent 接入」→ 打开「允许电脑连接」
3. 记下页面上显示的地址与令牌

## CSV 格式

首行表头，支持中英文列名，顺序不限：

```csv
单词,音标,释义,例句
abandon,əˈbændən,v. 放弃；抛弃,They had to abandon the car.
```

| 列 | 可用表头 | 必填 |
|---|---|---|
| 单词 | `单词` `word` `term` | 是 |
| 释义 | `释义` `meaning` `definition` | 是 |
| 音标 | `音标` `phonetic` | 否 |
| 例句 | `例句` `example` `sentence` | 否 |

没有表头时按列位置推断。同一本词书内单词去重。

## HTTP API

所有 `/api` 路由都需要：

```
Authorization: Bearer <令牌>
Content-Type: application/json; charset=UTF-8
```

### 读

| 方法 | 路径 | 参数 | 说明 |
|---|---|---|---|
| GET | `/api/health` | - | 连通性、词书数、词条数、版本 |
| GET | `/api/wordbooks` | - | 词书列表 |
| GET | `/api/plan/today` | `date` 可选 | 某天的计划，省略为今天 |
| GET | `/api/due` | `limit`、`wordbookId` 可选 | 待复习或未学过的词 |
| GET | `/api/words/{id}` | - | 单词详情 + 复习状态 |
| GET | `/api/stats` | `days` 可选，默认 7 | 复习统计 |

### 写

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/review` | 提交一次评分 |
| POST | `/api/plan` | 整体覆盖某天的计划 |

**评分**

```bash
curl -X POST http://192.168.1.10:8721/api/review \
  -H "Authorization: Bearer <令牌>" \
  -H "Content-Type: application/json" \
  -d '{"wordId":1,"rating":3,"elapsedMs":4200}'
```

```json
{ "wordId": 1, "dueAt": 1797533762655, "intervalDays": 4,
  "reps": 1, "lapses": 0, "lastRating": 3 }
```

`rating` 取值：`1` 忘记 / `2` 困难 / `3` 一般 / `4` 简单。若该词在当天计划内，会同时标记计划项完成。

**计划**

```bash
curl -X POST http://192.168.1.10:8721/api/plan \
  -H "Authorization: Bearer <令牌>" \
  -H "Content-Type: application/json" \
  -d '{"wordIds":[1,2,3],"note":"考前来一遍"}'
```

覆盖语义：清掉当天原有计划项后按传入顺序重建。已经背过的词如果仍在列表里，完成状态会保留。`wordIds` 不能为空，不能包含不存在的词。

### 状态码

| 码 | 含义 |
|---|---|
| 200 | 成功 |
| 400 | 请求体非法 / 评分档位越界 / 日期格式错 / 未知词 ID / 空计划 |
| 401 | 缺少或错误的令牌 |
| 404 | 单词不存在 |

## MCP 接入

安装依赖：

```bash
python -m venv mcp/.venv
mcp/.venv/Scripts/pip install mcp httpx    # Windows
# mcp/.venv/bin/pip install mcp httpx      # macOS / Linux
```

在 MCP 客户端里注册（以 Trae 的 `.trae/mcp.json` 为例，见 `mcp/trae-mcp.example.json`）：

```json
{
  "mcpServers": {
    "vocabulary": {
      "command": "<项目路径>/mcp/.venv/Scripts/python.exe",
      "args": ["<项目路径>/mcp/vocab_mcp/server.py"],
      "env": {
        "VOCAB_BASE_URL": "http://192.168.1.10:8721",
        "VOCAB_TOKEN": "<令牌>"
      }
    }
  }
}
```

也可以用 `mcp/config.json` 代替环境变量（该文件已在 `.gitignore` 中）。

提供的工具：

| 工具 | 作用 |
|---|---|
| `ping` | 检查连通性 |
| `list_wordbooks` | 词书列表 |
| `get_today_plan` | 某天计划 |
| `get_due_words` | 待复习词 |
| `get_word_detail` | 单词详情 |
| `get_stats` | 复习统计 |
| `submit_review` | 提交评分 |
| `set_plan` | 覆盖某天计划 |

自检（不依赖任何 Agent 客户端，直接用 MCP 协议跑一遍）：

```bash
VOCAB_BASE_URL=http://127.0.0.1:8721 VOCAB_TOKEN=<令牌> \
  mcp/.venv/Scripts/python.exe mcp/verify_client.py

# 追加写操作测试（会改动今日计划）
mcp/.venv/Scripts/python.exe mcp/verify_client.py --write
```

## 数据模型

| 表 | 说明 |
|---|---|
| `wordbook` | 词书，一次导入对应一本 |
| `word` | 词条，同书内单词唯一 |
| `review_state` | 每个词的当前排程：下次复习时间、复习次数、遗忘次数、末次评分 |
| `review_log` | 评分流水，只追加不覆盖 |
| `daily_plan` | 某天的计划头，记录来源是 `app` 还是 `agent` |
| `plan_item` | 计划内的词，带顺序与完成标记 |
| `note` | 笔记（表已建，接口未暴露） |

状态与流水分开：`review_state` 回答"现在怎么样"，`review_log` 回答"发生过什么"，后者不会被覆盖。

## 评分间隔规则

| 档位 | 下次间隔 |
|---|---|
| 1 忘记 | 1 天 |
| 2 困难 | 2 天 |
| 3 一般 | max(4, 上次间隔 × 2)，上限 60 天 |
| 4 简单 | max(7, 上次间隔 × 3)，上限 120 天 |

这是简化规则，作为 App 离线时的兜底；Agent 写入计划后以计划为准。

## 已知限制

- 接口只提供 `http://`，无 TLS，同网络内可被嗅探
- 令牌读写不分级，也没有频率限制
- **没有新增单词的接口**，词只能通过 CSV 导入
- 不能取消当天计划（空列表会被拒绝），只能替换成别的词
- 没有全量词条列表接口，只能拿到期队列 + 逐个查详情
- 无备份/导出功能，数据只在手机本地
- 每日上限写死 20，且只对兜底队列生效
- 无应用图标（当前为系统默认）

## 路线图

1. 备份与导出
2. HTTPS（自签证书 + 指纹固定）与令牌权限分级
3. `POST /api/words` 等写接口，让 Agent 能直接加词
4. 换用 SM-2 / FSRS 排程，并允许 Agent 直接写入 `dueAt`
5. Anki `.apkg`、xlsx 导入与同名词书合并
6. 选择 / 拼写 / 听写模式

## 技术栈

Android：Kotlin 2.4.10、AGP 9.3.2、Jetpack Compose（BOM 2026.08.00）、Room 2.8.4、Ktor 3.6.2、Coroutines 1.11.0

MCP 代理：Python 3.12、`mcp` SDK 2.3.0、httpx
