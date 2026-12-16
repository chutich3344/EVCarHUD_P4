"""GitHub REST qua gh. Chỉ trao đổi trạng thái dựa trên các trường đã định kiểu."""
import datetime as dt
import json
import os
import re
import shutil
import time
from email.utils import parsedate_to_datetime

from owned import bounded

MARK = "<!-- evcarhud-autorunner-v2 -->"
COMMANDS = ("status", "live", "pause", "resume", "run", "switch", "stop", "hold", "develop")
WORDS = {
    "idle": "đợi nhiệm vụ", "queued": "đã xếp hàng", "running": "đang chạy",
    "probe": "kiểm tra thuê bao", "preparing": "chuẩn bị VF7", "checkpoint": "bàn giao",
    "testing": "kiểm tra phát hành", "done": "đã xong", "blocked": "cần kiểm tra",
    "paused": "tạm dừng", "offline": "mất liên lạc GitHub", "waiting": "chờ thử lại",
    "guard": "có hoạt động trên máy", "recovered": "đã phục hồi", "halt": "đã dừng",
    "quota": "hết hạn mức", "permission": "thiếu quyền", "transient": "lỗi tạm thời",
    "timeout": "quá thời gian", "timeout_tool": "công cụ quá giờ", "timeout_shell": "shell quá giờ",
    "timeout_test": "kiểm thử quá giờ", "timeout_build": "build quá giờ",
    "foreground_emulator": "shell đợi emulator", "crash": "tiến trình lỗi", "protocol": "sai định dạng",
    "continue": "còn việc", "boundary": "gần hết phiên", "switch": "chuyển theo lệnh",
    "fallback": "AI ưu tiên chưa sẵn sàng", "stop": "dừng theo lệnh", "policy": "kiểm tra an toàn",
    "emulator": "emulator", "release": "chờ xác minh Drive", "restart": "khôi phục sau gián đoạn",
    "push": "chờ xác minh Git", "cap": "đạt giới hạn chu kỳ", "hold": "đóng cổng",
    "build": "build", "test": "kiểm thử", "tool": "công cụ", "shell": "shell",
    "start": "đang chạy", "finish": "xong", "fail": "lỗi", "pause": "tạm dừng sau phiên",
    "run": "chạy", "resume": "tiếp tục", "live": "trực tiếp", "status": "báo cáo",
    "develop": "mở phát triển", "open": "đã nghiệm thu", "interrupted": "phiên gián đoạn",
    "scope": "vi phạm phạm vi (HOLD)", "publish_hold": "publish tồn đọng bị giữ",
    "resources": "tài nguyên dùng chung đang bận",
}


def stamp(epoch):
    return dt.datetime.fromtimestamp(epoch).astimezone().isoformat(timespec="seconds") if epoch else "—"


def report(s, now):
    """Không nội suy tên tệp tùy ý, tiêu đề, log, tên nhánh, link hay văn bản CLI."""
    def word(key):
        return WORDS.get(s.get(key), "—")

    def yes(v):
        return "có" if v else "không"

    def agent(key):
        v = s.get(key)
        return v if v in ("claude", "codex") else "—"

    stopping = bool(s.get("tasks", {}).get(s.get("active"), {}).get("stop"))
    milestone = s.get("milestone") or {}
    detail = " · ".join(WORDS[k] for k in milestone.get("keys", []) if k in WORDS)
    checkpoint = s.get("checkpoint") or ""
    if not re.fullmatch("[0-9a-f]{32}", checkpoint):
        checkpoint = "—"
    lines = ["## EVCarHUD · Auto Runner V2.0", "",
             f"**{word('phase')}** · #{int(s.get('issue') or 0)} · {agent('agent')}",
             f"- Nhịp tim {stamp(now)} (không xác nhận tiến triển)",
             f"- Mốc công việc gần nhất {stamp(milestone.get('at'))} · {detail or 'chưa ghi nhận'}",
             f"- Checkpoint gần nhất `{checkpoint}` · lý do / trở ngại {word('reason')}",
             f"- Công cụ (phân loại theo lệnh, xong chưa xác nhận PASS) {word('tool')} · build {word('build')} · kiểm thử {word('test')}",
             f"- Cổng {word('gate')} · tạm dừng {yes(s.get('paused'))} · đổi AI {yes(s.get('switch'))} · dừng Issue {yes(stopping)}",
             f"- Tiếp theo {agent('next')} · {word('switch_reason')} · lệnh gần nhất {word('command')}"]
    for a in ("codex", "claude"):
        q = s.get("agents", {}).get(a, {})
        scope = q.get("info", {}).get("scope")
        weekly = " · tuần" if str(scope).startswith("seven_day") else ""
        hint = stamp(q.get("info", {}).get("reset"))
        lines.append(f"- {a} · {WORDS.get(q.get('error'), '—')}{weekly} · mốc CLI {hint} · thử lại {stamp(q.get('until'))}")
    pending = [f"#{int(n)}" for n, t in s.get("tasks", {}).items() if t["status"] in ("queued", "running", "testing")]
    lines.append("- Hàng đợi " + (", ".join(pending[:15]) or "trống"))
    if re.fullmatch("[0-9a-f]{40}", s.get("head") or ""):
        lines.append(f"- Commit `{s['head'][:12]}`")
    if re.fullmatch(r"LANE-R\d+\.\d+-\d+-test\.apk", s.get("apk") or ""):
        lines.append("- APK riêng tư gần nhất " + s["apk"] + " · xem LATEST_RELEASE.md trên Drive")
    return "\n".join(lines) + "\n\nNếu nhịp tim cũ quá 10 phút, kiểm tra máy và mạng."


class RateLimited(ConnectionError):
    def __init__(self, delay):
        super().__init__("GitHub rate limit")
        self.delay = max(1, delay)


def response(r):
    status, _, payload = r.stdout.replace("\r\n", "\n").partition("\n")
    if not status.startswith("HTTP/"):
        raise ConnectionError("Missing HTTP status")
    code = status.partition(" ")[2][:3]
    headers, _, body = payload.partition("\n\n")
    fields = {k.lower(): v.strip() for k, _, v in
              (line.partition(":") for line in headers.splitlines())}
    if code in ("403", "429"):
        retry = fields.get("retry-after", "")
        delay = 60
        if retry.isdigit():
            delay = int(retry)
        elif retry:
            try:
                delay = parsedate_to_datetime(retry).timestamp() - time.time()
            except (ValueError, TypeError, OverflowError):
                pass
        reset = fields.get("x-ratelimit-reset", "")
        if fields.get("x-ratelimit-remaining") == "0" and reset.isdigit():
            delay = max(delay, int(reset) - time.time() + 1)
        raise RateLimited(delay)
    if not code.startswith("2"):
        raise ConnectionError("GitHub")
    if r.returncode:
        raise ConnectionError("GitHub")
    return json.loads(body)


class Github:
    def __init__(self, repo, cwd):
        self.repo, self.cwd = repo, cwd
        self.base = "repos/" + repo
        self.exe = shutil.which("gh") or "gh"

    def api(self, endpoint, method="GET", data=None, pages=False):
        if pages:
            # Both list endpoints request 100 entries. Read one HTTP response
            # per call so a rate limit on a later page is also observed.
            items = []
            page = 1
            while True:
                batch = self.api(f"{endpoint}&page={page}")
                if not isinstance(batch, list):
                    raise ValueError("GitHub list expected")
                items.extend(batch)
                if len(batch) < 100:
                    return items
                page += 1
        remaining = getattr(self, "limited_until", 0) - time.monotonic()
        if remaining > 0:
            raise RateLimited(remaining)
        cmd = [self.exe, "api", "--hostname", "github.com", self.base + endpoint, "-X", method, "--include"]
        if data:
            cmd += ["--input", "-"]
        r = bounded(cmd, self.cwd, {**os.environ, "GH_PROMPT_DISABLED": "1", "GH_NO_UPDATE_NOTIFIER": "1"},
                    40, json.dumps(data).encode() if data else b"")
        try:
            return response(r)
        except RateLimited as exc:
            self.limited_until = max(getattr(self, "limited_until", 0), time.monotonic() + exc.delay)
            raise

    def poll(self):
        repo = self.api("")
        owner = repo["owner"]
        if repo["full_name"].lower() != self.repo.lower() or owner["login"].lower() != self.repo.split("/")[0].lower():
            raise PermissionError("Sai chủ repo")
        issues = self.api("/issues?labels=auto-dev&state=open&per_page=100&direction=asc", pages=True)
        result, commands = {}, []
        for i in issues:
            if "pull_request" in i or i["user"]["id"] != owner["id"]:
                continue
            n = str(int(i["number"]))
            labels = {x["name"] for x in i["labels"]}
            comments = self.api(f"/issues/{n}/comments?per_page=100", pages=True)
            doc = None
            for c in comments:
                if c["user"]["id"] != owner["id"]:
                    continue
                body = (c["body"] or "").strip()
                if body.startswith(MARK):
                    doc = int(c["id"])
                    continue
                cmd = body.split("\n")[0].strip().lower()
                if cmd.startswith("/") and cmd[1:] in COMMANDS:
                    commands.append((int(c["id"]), n, cmd[1:]))
            result[n] = dict(number=int(n), title=i["title"], body=i["body"] or "", url=i["html_url"],
                             no_code="no-code" in labels, doc=doc,
                             status="done" if "status:done" in labels else
                             "blocked" if "status:blocked" in labels else "queued")
        return result, sorted(commands)

    def publish(self, n, doc, body, status):
        # Update the same issue comment. A retry re-discovers it via poll.
        path = f"/issues/comments/{doc}" if doc else f"/issues/{int(n)}/comments"
        saved = self.api(path, "PATCH" if doc else "POST", {"body": MARK + "\n" + body})
        if status:
            issue = self.api(f"/issues/{int(n)}")
            labels = [l["name"] for l in issue["labels"] if not l["name"].startswith("status:")]
            self.api(f"/issues/{int(n)}/labels", "PUT", {"labels": labels + ["status:" + status]})
        return int(saved["id"])


def apply_poll(s, items, commands):
    tasks = s["tasks"]
    for n, t in tasks.items():
        t["visible"] = n in items
    for n, item in items.items():
        if n not in tasks:
            tasks[n] = dict(item, cycles=0, notify=True)
        t = tasks[n]
        t.update(visible=True, doc=item["doc"])
        if t["status"] in ("queued", "running"):
            for k in ("title", "body", "url", "no_code"):
                t[k] = item[k]
    for cid, n, cmd in commands:
        if str(cid) in s["audit"]:
            continue
        s["audit"][str(cid)] = [int(n), cmd, int(time.time())]
        s["command"] = cmd
        t = tasks[n]
        if cmd == "pause":
            s["paused"] = True
        if cmd in ("run", "resume"):
            s["paused"] = False
            if t["status"] == "blocked" and not t.get("unsafe"):
                t.update(status="queued", stop=False, cycles=0)
        if cmd in ("run", "develop", "hold"):
            s["gate"] = "hold" if cmd == "hold" else "develop"
        if cmd == "switch":
            s["switch"] = True
        if cmd == "stop" and t["status"] not in ("done", "blocked"):
            t["stop"] = True
            if n != s.get("active"):
                t["status"] = "blocked"
        if cmd == "live":
            t["live_until"] = time.time() + 3600
        t["notify"] = True
