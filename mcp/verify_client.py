"""端到端验证：用真实 MCP 协议启动 server.py，列出工具并逐个调用。

用法：
    mcp\\.venv\\Scripts\\python.exe mcp\\verify_client.py           # 只读
    mcp\\.venv\\Scripts\\python.exe mcp\\verify_client.py --write   # 追加写操作（会改动今日计划）

需要环境变量 VOCAB_BASE_URL / VOCAB_TOKEN，或用 mcp\\config.json。
"""

from __future__ import annotations

import asyncio
import os
import pathlib
import sys

from mcp import ClientSession, StdioServerParameters, stdio_client

SERVER = pathlib.Path(__file__).resolve().parent / "vocab_mcp" / "server.py"

READ_CASES = [
    ("ping", {}),
    ("list_wordbooks", {}),
    ("get_today_plan", {}),
    ("get_due_words", {"limit": 3}),
    ("get_word_detail", {"word_id": 1}),
    ("get_stats", {"days": 7}),
]

WRITE_CASES = [
    ("set_plan", {"word_ids": [8, 9], "note": "自检写入"}),
    ("submit_review", {"word_id": 8, "rating": 2}),
    ("get_today_plan", {}),
]


async def main() -> int:
    params = StdioServerParameters(
        command=sys.executable,
        args=[str(SERVER)],
        env={**os.environ},
    )
    async with stdio_client(params) as (read, write):
        async with ClientSession(read, write) as session:
            info = await session.initialize()
            print(f"server: {info.server_info.name} {info.server_info.version}")
            tools = await session.list_tools()
            print(f"tools ({len(tools.tools)}):")
            for tool in tools.tools:
                print(f"  - {tool.name}: {(tool.description or '').splitlines()[0][:60]}")
            failures = 0
            cases = READ_CASES + (WRITE_CASES if "--write" in sys.argv else [])
            for name, args in cases:
                result = await session.call_tool(name, args)
                text = result.content[0].text if result.content else "<empty>"
                flag = "ERR" if result.is_error else "OK "
                if result.is_error:
                    failures += 1
                preview = text.replace("\n", " ")[:160]
                print(f"[{flag}] {name}{args} -> {preview}")
            return failures


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
