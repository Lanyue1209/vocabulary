"""背单词 App 的 MCP 服务。

把手机端 App 的局域网 REST 接口封装成 Agent 可直接调用的工具。
读：词书、今日计划、到期单词、单词详情、复习统计。
写：提交评分、覆盖今日计划。
"""

from __future__ import annotations

import json
import logging
import os
import pathlib
import sys

import httpx
from mcp.server.mcpserver import MCPServer

if getattr(sys, "frozen", False):
    # 打包成单文件 exe 后 __file__ 指向临时解包目录，配置要读 exe 同目录的 config.json
    CONFIG_PATH = pathlib.Path(sys.executable).resolve().parent / "config.json"
else:
    CONFIG_PATH = pathlib.Path(__file__).resolve().parent.parent / "config.json"

DEFAULT_BASE_URL = "http://127.0.0.1:8721"
REQUEST_TIMEOUT = 10.0

# 每次请求都打一行日志会污染 Agent 的调试输出，这里降噪
logging.getLogger("httpx").setLevel(logging.WARNING)


def _setting(key: str) -> str | None:
    """优先取环境变量，其次取 config.json。"""
    value = os.environ.get(key)
    if value:
        return value
    if CONFIG_PATH.exists():
        try:
            data = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            return None
        value = data.get(key)
        if isinstance(value, str) and value:
            return value
    return None


BASE_URL = (_setting("VOCAB_BASE_URL") or DEFAULT_BASE_URL).rstrip("/")
TOKEN = _setting("VOCAB_TOKEN") or ""

mcp = MCPServer(
    name="vocabulary",
    instructions=(
        "读取用户在手机端背单词 App 的数据。所有工具均为只读。\n"
        "典型用法：先 ping 确认连通，再用 list_wordbooks 看有哪些词书，"
        "get_due_words 取当前待背单词，get_stats 了解近期掌握情况。\n"
        "get_today_plan 返回 source 为 null 时表示当天还没有被安排的计划。"
    ),
)

_NOT_CONFIGURED = (
    "未配置令牌。请设置环境变量 VOCAB_TOKEN，"
    "或在本目录的 config.json 中填写 {\"VOCAB_BASE_URL\": \"...\", \"VOCAB_TOKEN\": \"...\"}。"
    "令牌可在手机 App 的「Agent 接入」页复制。"
)


def _handle(resp: httpx.Response) -> str:
    if resp.status_code == 401:
        return "令牌无效（401）。请在 App 的「Agent 接入」页复制最新令牌，或点「重置」后更新配置。"
    if resp.status_code >= 400:
        try:
            detail = resp.json().get("error", "")
        except ValueError:
            detail = resp.text[:300]
        return f"接口返回 {resp.status_code}：{detail}"
    try:
        return json.dumps(resp.json(), ensure_ascii=False, indent=2)
    except ValueError:
        return resp.text


_CONNECT_FAILED = (
    "连接失败：{url}。请确认手机端「允许电脑连接」已开启，"
    "且电脑与手机网络可达。原始错误：{kind}: {detail}"
)


async def _get(path: str, params: dict | None = None) -> str:
    if not TOKEN:
        return _NOT_CONFIGURED
    try:
        async with httpx.AsyncClient(timeout=REQUEST_TIMEOUT) as client:
            resp = await client.get(
                f"{BASE_URL}{path}",
                params=params,
                headers={"Authorization": f"Bearer {TOKEN}"},
            )
    except httpx.HTTPError as exc:
        return _CONNECT_FAILED.format(
            url=BASE_URL, kind=type(exc).__name__, detail=exc
        )
    return _handle(resp)


async def _post(path: str, payload: dict) -> str:
    if not TOKEN:
        return _NOT_CONFIGURED
    try:
        async with httpx.AsyncClient(timeout=REQUEST_TIMEOUT) as client:
            resp = await client.post(
                f"{BASE_URL}{path}",
                json=payload,
                headers={"Authorization": f"Bearer {TOKEN}"},
            )
    except httpx.HTTPError as exc:
        return _CONNECT_FAILED.format(
            url=BASE_URL, kind=type(exc).__name__, detail=exc
        )
    return _handle(resp)


@mcp.tool(description="检查与手机 App 的连通性，返回今天日期、词书数、词条数和版本号")
async def ping() -> str:
    return await _get("/api/health")


@mcp.tool(description="列出用户所有词书，含每本词书的词条数量")
async def list_wordbooks() -> str:
    return await _get("/api/wordbooks")


@mcp.tool(
    description=(
        "获取某一天的复习计划。date 省略表示今天，格式 YYYY-MM-DD。"
        "返回的 source 为 null 表示当天没有安排计划，items 为空数组"
    )
)
async def get_today_plan(date: str | None = None) -> str:
    params = {"date": date} if date else None
    return await _get("/api/plan/today", params)


@mcp.tool(
    description=(
        "取出待复习或从未学过的单词，按到期时间排序。"
        "limit 为返回条数（默认 20）。wordbook_id 可选，用于只看某本词书"
    )
)
async def get_due_words(limit: int = 20, wordbook_id: int | None = None) -> str:
    params: dict = {"limit": limit}
    if wordbook_id is not None:
        params["wordbookId"] = wordbook_id
    return await _get("/api/due", params)


@mcp.tool(
    description=(
        "提交一次单词评分，写入 App 的复习记录并推进下次复习时间。"
        "rating 取值：1 忘记 / 2 困难 / 3 一般 / 4 简单。"
        "elapsed_ms 可选，表示这次思考用了多少毫秒"
    )
)
async def submit_review(
    word_id: int, rating: int, elapsed_ms: int | None = None
) -> str:
    payload: dict = {"wordId": word_id, "rating": rating}
    if elapsed_ms is not None:
        payload["elapsedMs"] = elapsed_ms
    return await _post("/api/review", payload)


@mcp.tool(
    description=(
        "把某一天的复习计划整体覆盖为给定的单词列表，顺序即背诵顺序。"
        "date 省略表示今天，格式 YYYY-MM-DD。注意这是覆盖操作，会清掉当天原有计划项"
    )
)
async def set_plan(
    word_ids: list[int], date: str | None = None, note: str | None = None
) -> str:
    payload: dict = {"wordIds": word_ids}
    if date:
        payload["date"] = date
    if note:
        payload["note"] = note
    return await _post("/api/plan", payload)


@mcp.tool(description="查看单个单词的完整信息，含音标、释义、例句和复习状态")
async def get_word_detail(word_id: int) -> str:
    return await _get(f"/api/words/{word_id}")


@mcp.tool(description="查看最近 days 天（默认 7）的复习统计：总次数、各评分档分布、非「忘记」占比")
async def get_stats(days: int = 7) -> str:
    return await _get("/api/stats", {"days": days})


if __name__ == "__main__":
    mcp.run()
