"""The chat file shared by the game, the advisor and the MCP server: the only code that reads or writes it."""
import json
import os
import time
from pathlib import Path

import sscodex

CHAT = Path(sscodex.COMMON) / "claude_chat.json.data"
REPLIES = Path(sscodex.COMMON) / "claude_replies.json.data"
MAX_MESSAGES = 300


def load():
    c = sscodex.load_json(str(CHAT))
    if not isinstance(c, dict):
        c = {"messages": []}
    c.setdefault("messages", [])
    return c


def save(chat):
    chat["messages"] = chat["messages"][-MAX_MESSAGES:]
    tmp = CHAT.with_suffix(f".tmp{os.getpid()}")
    tmp.write_text(json.dumps(chat, ensure_ascii=False), encoding="utf-8")
    os.replace(tmp, CHAT)


def add(chat, role, kind, date, lines, **extra):
    mid = int(time.time() * 1000)
    if chat["messages"] and chat["messages"][-1]["id"] >= mid:
        mid = chat["messages"][-1]["id"] + 1
    msg = {"id": mid, "role": role, "kind": kind, "date": date or "", "lines": lines}
    msg.update({k: v for k, v in extra.items() if v is not None and v != []})
    chat["messages"].append(msg)
    return mid


def deliver(date, lines, timeout=8.0, **extra):
    """Sends an MCP message and waits for the game's receipt: its lines, or None if the game did not take it."""
    chat = load()
    mid = add(chat, "claude", "answer", date, lines, source="mcp", **extra)
    save(chat)
    end = time.time() + timeout
    while time.time() < end:
        time.sleep(0.2)
        got = (sscodex.load_json(str(REPLIES)) or {}).get(str(mid))
        if got is not None:
            return got
    chat = load()
    chat["messages"] = [m for m in chat["messages"] if m["id"] != mid]
    save(chat)
    return None
