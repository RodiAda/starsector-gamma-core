"""Model backends for ss-advisor: Claude Code, OpenAI Codex CLI, Gemini CLI and any OpenAI-compatible API (OpenRouter by default).

Every backend answers run() with the same Result, so the advisor does not care which one is behind it.
The agentic backends read the advisor's data folder themselves; for the API backend this module gives the model
three read-only tools (read_file, grep, list_files) confined to that folder."""
import fnmatch
import json
import os
import re
import shutil
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
from pathlib import Path

NO_WINDOW = 0x08000000 if os.name == "nt" else 0
PROVIDERS = ("claude", "codex", "gemini", "openrouter")
DEFAULT_MODELS = {
    "claude": ("sonnet", "opus", "haiku"),
    "codex": ("", "", ""),
    "gemini": ("", "", ""),
    "openrouter": ("openrouter/auto", "openrouter/auto", "openrouter/auto"),
}


def provider():
    p = (os.environ.get("SS_ADVISOR_PROVIDER") or "claude").strip().lower().replace(" ", "")
    aliases = {"claudecode": "claude", "chatgpt": "codex", "openai": "codex", "codexcli": "codex",
               "geminicli": "gemini", "api": "openrouter", "openai-compatible": "openrouter"}
    p = aliases.get(p, p)
    return p if p in PROVIDERS else "claude"


def models():
    """(advice model for F9, answer model for F10 questions, quick model for routing); empty = the CLI's default."""
    fast, smart, quick = DEFAULT_MODELS[provider()]
    fast = os.environ.get("SS_ADVISOR_MODEL", "").strip() or fast
    smart = os.environ.get("SS_ADVISOR_QA_MODEL", "").strip() or smart
    quick = os.environ.get("SS_ADVISOR_ROUTER_MODEL", "").strip() or (quick if provider() == "claude" else fast)
    return fast, smart, quick


class Result:
    def __init__(self, text="", subtype="success", turns=0, api_seconds=0.0, reads=None, found=None):
        self.text = text or ""
        self.subtype = subtype
        self.turns = turns
        self.api_seconds = api_seconds
        self.reads = reads or []
        self.found = found or []

    @property
    def ok(self):
        return self.subtype == "success" and bool(self.text.strip())


def _find(name, env, extra=()):
    if os.environ.get(env, "").strip():
        return os.environ[env].strip()
    hit = shutil.which(name)
    if hit:
        return hit
    home = Path.home()
    cands = [home / ".local/bin" / name, home / ".local/bin" / (name + ".exe"),
             Path(os.environ.get("APPDATA", home)) / "npm" / (name + ".cmd"),
             Path("/opt/homebrew/bin") / name, Path("/usr/local/bin") / name] + [Path(e) for e in extra]
    for c in cands:
        if c.is_file():
            return str(c)
    return name


def executable():
    p = provider()
    if p == "claude":
        home = Path.home()
        return _find("claude", "SS_CLAUDE", (home / ".claude/local/claude", home / ".claude/local/claude.exe"))
    if p == "codex":
        return _find("codex", "SS_CODEX")
    if p == "gemini":
        return _find("gemini", "SS_GEMINI")
    return os.environ.get("SS_ADVISOR_API_BASE", "").strip() or "https://openrouter.ai/api/v1"


def _proc(cmd, prompt, cwd, timeout):
    return subprocess.run(cmd, input=prompt, capture_output=True, text=True, encoding="utf-8", errors="replace",
                          cwd=str(cwd), timeout=timeout, creationflags=NO_WINDOW)


NO_TOOLS_NOTE = "\n\nAnswer from the text above only: do not open files or run commands."


def run(prompt, system, model, workdir, max_turns=None, tools=True, timeout=420):
    p = provider()
    t0 = time.time()
    if p == "claude":
        r = _claude(prompt, system, model, workdir, max_turns, tools, timeout)
    elif p == "codex":
        r = _codex(prompt, system, model, workdir, tools, timeout)
    elif p == "gemini":
        r = _gemini(prompt, system, model, workdir, tools, timeout)
    else:
        r = _api(prompt, system, model, workdir, max_turns, tools, timeout)
    if not r.api_seconds:
        r.api_seconds = time.time() - t0
    return r


def quick(prompt, model, workdir, timeout=60):
    """A short call without tools, for routing."""
    return run(prompt, "You answer with exactly what is asked, nothing else.", model, workdir, None, False, timeout).text


def _claude(prompt, system, model, workdir, max_turns, tools, timeout):
    toolset = "Read,Grep,Glob" if tools else ""
    cmd = [executable(), "-p", "--tools", toolset, "--no-session-persistence", "--strict-mcp-config",
           "--output-format", "stream-json", "--verbose", "--system-prompt", system]
    if model:
        cmd[2:2] = ["--model", model]
    if toolset:
        cmd += ["--allowedTools", toolset]
    if max_turns:
        cmd += ["--max-turns", str(max_turns)]
    r = _proc(cmd, prompt, workdir, timeout)
    reads, found, result = [], [], None
    for line in r.stdout.splitlines():
        try:
            ev = json.loads(line)
        except ValueError:
            continue
        if ev.get("type") == "assistant":
            for c in (ev.get("message") or {}).get("content") or []:
                if c.get("type") == "tool_use":
                    inp = c.get("input") or {}
                    what = inp.get("file_path") or inp.get("pattern") or inp.get("path") or ""
                    reads.append(f'{c.get("name")} {str(what).replace(str(workdir) + os.sep, "")}'.strip())
        elif ev.get("type") == "user":
            for c in (ev.get("message") or {}).get("content") or []:
                if isinstance(c, dict) and c.get("type") == "tool_result":
                    body = c.get("content")
                    if isinstance(body, list):
                        body = "\n".join(str(x.get("text", "")) for x in body if isinstance(x, dict))
                    if body:
                        found.append(str(body))
        elif ev.get("type") == "result":
            result = ev
    if result is None:
        raise RuntimeError((r.stderr or r.stdout).strip()[:300] or "no result from claude")
    return Result(result.get("result") or "", result.get("subtype") or "error", result.get("num_turns") or 0,
                  (result.get("duration_api_ms") or 0) / 1000, reads, found)


def _codex(prompt, system, model, workdir, tools, timeout):
    fd, last = tempfile.mkstemp(prefix="codex-", suffix=".txt")
    os.close(fd)
    try:
        cmd = [executable(), "exec", "--sandbox", "read-only", "--skip-git-repo-check", "--ephemeral",
               "--color", "never", "--json", "-C", str(workdir), "-o", last]
        if model:
            cmd += ["-m", model]
        cmd.append("-")
        text = system + "\n\n" + prompt + ("" if tools else NO_TOOLS_NOTE)
        r = _proc(cmd, text, workdir, timeout)
        reads, found, turns = [], [], 0
        for line in r.stdout.splitlines():
            try:
                ev = json.loads(line)
            except ValueError:
                continue
            item = ev.get("item") if isinstance(ev.get("item"), dict) else {}
            if ev.get("type") == "item.completed" and item.get("type") == "command_execution":
                reads.append(str(item.get("command", ""))[:120])
                if item.get("aggregated_output"):
                    found.append(str(item["aggregated_output"]))
            elif ev.get("type") == "turn.completed":
                turns += 1
        answer = Path(last).read_text(encoding="utf-8", errors="replace").strip() if os.path.exists(last) else ""
        if not answer and r.returncode != 0:
            raise RuntimeError((r.stderr or r.stdout).strip()[-300:] or "codex failed")
        return Result(answer, "success" if answer else "error", turns, 0.0, reads, found)
    finally:
        try:
            os.remove(last)
        except OSError:
            pass


def _gemini(prompt, system, model, workdir, tools, timeout):
    cmd = [executable(), "-p", "Follow the instructions and use the game data given above.",
           "--approval-mode", "plan", "--skip-trust", "-o", "json"]
    if model:
        cmd += ["-m", model]
    text = system + "\n\n" + prompt + ("" if tools else NO_TOOLS_NOTE)
    r = _proc(cmd, text, workdir, timeout)
    m = re.search(r"\{.*\}", r.stdout, re.S)
    data = None
    if m:
        try:
            data = json.loads(m.group(0))
        except ValueError:
            data = None
    if not isinstance(data, dict):
        if r.returncode != 0 or not r.stdout.strip():
            msg = re.search(r'"message":\s*"((?:[^"\\]|\\.)*)"', r.stderr or "")
            raise RuntimeError(msg.group(1) if msg else (r.stderr or r.stdout).strip()[-300:] or "gemini failed")
        return Result(r.stdout.strip())
    if data.get("error"):
        raise RuntimeError(str(data["error"])[:300])
    reads = []
    by_name = (((data.get("stats") or {}).get("tools") or {}).get("byName") or {})
    for name, st in by_name.items():
        reads.append(f"{name} x{(st or {}).get('count', '?')}")
    return Result(str(data.get("response") or ""), "success", 0, 0.0, reads, [])


API_TOOLS = [
    {"type": "function", "function": {
        "name": "read_file", "description": "Read a text file from the data folder, by lines.",
        "parameters": {"type": "object", "properties": {
            "path": {"type": "string", "description": "Path relative to the data folder, as listed in FILES."},
            "offset": {"type": "integer", "description": "First line, from 1."},
            "limit": {"type": "integer", "description": "Number of lines, at most 600."}}, "required": ["path"]}}},
    {"type": "function", "function": {
        "name": "grep", "description": "Search files in the data folder with a regular expression; returns file:line: text.",
        "parameters": {"type": "object", "properties": {
            "pattern": {"type": "string"},
            "glob": {"type": "string", "description": "Which files, e.g. reference/*.md; default all."}}, "required": ["pattern"]}}},
    {"type": "function", "function": {
        "name": "list_files", "description": "List files in the data folder matching a glob pattern.",
        "parameters": {"type": "object", "properties": {"pattern": {"type": "string"}}, "required": ["pattern"]}}},
]


def _inside(root, rel):
    p = (root / str(rel).lstrip("/\\")).resolve()
    return p if p == root or root in p.parents else None


def _tool(root, name, args):
    root = root.resolve()
    if name == "read_file":
        p = _inside(root, args.get("path", ""))
        if not p or not p.is_file():
            return "no such file"
        lines = p.read_text(encoding="utf-8", errors="replace").splitlines()
        start = max(1, int(args.get("offset") or 1))
        n = max(1, min(600, int(args.get("limit") or 400)))
        return "\n".join(f"{i}: {lines[i - 1]}" for i in range(start, min(len(lines), start + n - 1) + 1))[:40000] or "(empty)"
    if name == "grep":
        try:
            rx = re.compile(args.get("pattern", ""))
        except re.error as e:
            return f"bad pattern: {e}"
        pat = args.get("glob") or "**/*"
        out = []
        for p in sorted(root.glob(pat)):
            if not p.is_file() or not _inside(root, p.relative_to(root)):
                continue
            try:
                for i, line in enumerate(p.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
                    if rx.search(line):
                        out.append(f"{p.relative_to(root).as_posix()}:{i}: {line[:300]}")
                        if len(out) >= 120:
                            return "\n".join(out) + "\n(cut at 120 matches)"
            except OSError:
                continue
        return "\n".join(out) or "no matches"
    if name == "list_files":
        pat = args.get("pattern") or "*"
        hits = [p.relative_to(root).as_posix() for p in sorted(root.glob(pat)) if p.is_file()]
        hits += [p.relative_to(root).as_posix() for p in sorted(root.rglob("*"))
                 if p.is_file() and fnmatch.fnmatch(p.name, pat) and p.relative_to(root).as_posix() not in hits][:300]
        return "\n".join(hits[:300]) or "no files"
    return "unknown tool"


def _post(url, key, body, timeout):
    req = urllib.request.Request(url, data=json.dumps(body).encode("utf-8"), method="POST", headers={
        "Content-Type": "application/json", "Authorization": "Bearer " + key,
        "HTTP-Referer": "https://github.com/", "X-Title": "Starsector State Dump advisor"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raise RuntimeError(f"HTTP {e.code}: {e.read().decode('utf-8', 'replace')[:300]}")


def _api(prompt, system, model, workdir, max_turns, tools, timeout):
    key = (os.environ.get("SS_ADVISOR_API_KEY") or os.environ.get("OPENROUTER_API_KEY") or "").strip()
    base = executable().rstrip("/")
    if not key and "openrouter.ai" in base:
        raise RuntimeError("no API key: set it in LunaLib, Gamma Core, Advisor, or in OPENROUTER_API_KEY")
    msgs = [{"role": "system", "content": system}, {"role": "user", "content": prompt}]
    reads, found, turns, api = [], [], 0, 0.0
    limit = max_turns or 12
    deadline = time.time() + timeout
    while True:
        body = {"model": model or "openrouter/auto", "messages": msgs}
        if tools:
            body["tools"] = API_TOOLS
        t0 = time.time()
        data = _post(base + "/chat/completions", key, body, max(10, deadline - time.time()))
        api += time.time() - t0
        turns += 1
        if data.get("error"):
            raise RuntimeError(str(data["error"])[:300])
        msg = ((data.get("choices") or [{}])[0].get("message")) or {}
        calls = msg.get("tool_calls") or []
        if not calls:
            return Result(msg.get("content") or "", "success", turns, api, reads, found)
        if turns >= limit or time.time() > deadline:
            return Result(msg.get("content") or "", "error_max_turns", turns, api, reads, found)
        msgs.append({"role": "assistant", "content": msg.get("content") or "", "tool_calls": calls})
        for c in calls:
            fn = c.get("function") or {}
            try:
                args = json.loads(fn.get("arguments") or "{}")
            except ValueError:
                args = {}
            out = _tool(Path(workdir), fn.get("name"), args)
            reads.append(f"{fn.get('name')} {args.get('path') or args.get('pattern') or ''}".strip())
            found.append(out)
            msgs.append({"role": "tool", "tool_call_id": c.get("id"), "content": out})
