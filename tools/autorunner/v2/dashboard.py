"""MASTER CONTROL Issue #41: một comment Live Status duy nhất, PATCH tại chỗ.

Cập nhật ngay khi đổi pha (tối thiểu cách 30 s) và định kỳ không quá 10 phút khi Runner chạy.
Checklist tự tick mục có [auto:khóa] khi Runner có bằng chứng; mục khác chỉ chủ dự án tick.
"""
import json
import time

from livecheck import checklist
from release import tz7
from remote import WORDS

MARK = "<!-- lane-p4-dashboard -->"
RUNNING = ("running", "probe", "preparing", "checkpoint", "recovered")


def label(s):
    phase = s.get("phase")
    if phase == "blocked":
        return "BLOCKED"
    if phase == "halt":
        return "STOPPED"
    if s.get("paused") or phase == "paused":
        return "PAUSED"
    if phase in RUNNING:
        return "RUNNING"
    if phase == "testing":
        return "TESTING"
    if phase in ("waiting", "guard", "offline"):
        return "WAITING"
    if s.get("gate") == "hold":
        return "HOLD"
    return "DONE" if phase == "done" else "WAITING"


def heartbeat_ok(times, limit=600, slack=30):
    """Có chuỗi cập nhật liên tiếp dài >= 10 phút, mỗi khoảng cách <= 10 phút (+ độ trễ mạng)."""
    start = None
    for a, b in zip(times, times[1:]):
        if b - a <= limit + slack:
            start = a if start is None else start
            if b - start >= limit:
                return True
        else:
            start = None
    return False


class Dashboard:
    def __init__(self, w, gh, releases=lambda: {}):
        self.w = w
        self.gh = gh
        self.releases = releases
        self.n = int(w.cfg["dashboard"]["issue"])
        self.path = w.home / "dashboard.json"

    def state(self):
        try:
            return json.loads(self.path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return {}

    def evidence(self, s, st):
        keys = {"activated"} if st.get("times") else set()
        if heartbeat_ok(st.get("times", [])):
            keys.add("heartbeat10")
        if s.get("handoff_ok"):
            keys.add("handoff")
        if any(m.get("status") == "ready" for m in self.releases().values()):
            keys.add("apk")
        return keys | set(st.get("evidence", []))

    def body(self, s, st, now):
        def word(k):
            return WORDS.get(s.get(k), "—")
        rel = sorted(self.releases().values(), key=lambda m: m.get("build", ""))
        apk = rel[-1] if rel else None
        head = s.get("head") or ""
        cp = s.get("checkpoint") or "—"
        if s.get("supervised"):
            last = st.get("times", [])
            beat = (f"cập nhật bởi phiên giám sát {tz7(now)} (GMT+7) · heartbeat Runner cuối: "
                    f"{tz7(last[-1]) if last else 'chưa có (Runner chưa chạy)'}")
        else:
            beat = f"heartbeat Runner {tz7(now)} (GMT+7)"
        lines = [MARK, "## EVCarHUD LANE P4 · MASTER CONTROL · Live Status", "",
                 f"**{label(s)}** · {beat}",
                 f"- Runner: {word('phase')} · lý do {word('reason')} · cổng {word('gate')} · "
                 f"tạm dừng {'có' if s.get('paused') else 'không'}",
                 f"- Agent đang chạy: {s.get('agent') if s.get('active') else '—'} · AI kế tiếp {s.get('next') or '—'}",
                 f"- Issue đang xử lý: #{int(s.get('active') or s.get('issue') or 0)}",
                 f"- Nhánh `{self.w.cfg['work_branch']}` · commit `{head[:12] or '—'}` · checkpoint `{cp[:12]}`",
                 f"- Build {word('build')} · kiểm thử {word('test')} (phân loại theo lệnh; PASS cần bằng chứng)"]
        if apk:
            tag = {"ready": "APK READY", "uploaded": "đang đồng bộ Drive"}.get(apk.get("status"), apk.get("status"))
            lines.append(f"- APK mới nhất: **{apk['version']}** build {apk['build']} · {tag} · "
                         f"`{apk.get('folder', '—')}` · SHA256 `{apk.get('sha256', '—')}`")
        blockers = []
        if s.get("scope_violations"):
            blockers.append(f"vi phạm phạm vi {len(s['scope_violations'])} file (xem máy)")
        if s.get("resource_wait"):
            blockers.append("tài nguyên bận: " + str(s["resource_wait"])[:120])
        if s.get("release_error"):
            blockers.append("build/release: " + str(s["release_error"])[:160])
        if s.get("unsafe"):
            blockers.append("checkpoint không an toàn")
        lines.append("- Blocker: " + ("; ".join(blockers) or "không"))
        lines += [f"- {k}: {v}" for k, v in s.get("notes", [])][:12]
        lines += ["", "Nếu heartbeat cũ hơn 10 phút: Runner đã dừng hoặc mất kết nối, dữ liệu trên là của lần cuối.", "",
                  checklist(self.w.repo, self.evidence(s, st))]
        return "\n".join(lines)

    def find(self, st):
        if st.get("comment"):
            return st["comment"]
        owner = self.gh.api("")["owner"]["id"]
        for c in self.gh.api(f"/issues/{self.n}/comments?per_page=100", pages=True):
            if c["user"]["id"] == owner and (c["body"] or "").startswith(MARK):
                return int(c["id"])
        return None

    def update(self, s):
        st = self.state()
        now = time.time()
        body = self.body(s, st, now)
        cid = self.find(st)
        if cid:
            saved = self.gh.api(f"/issues/comments/{cid}", "PATCH", {"body": body})
        else:
            saved = self.gh.api(f"/issues/{self.n}/comments", "POST", {"body": body})
        st["comment"] = int(saved["id"])
        if not s.get("supervised"):  # chỉ nhịp tim thật của Runner mới là bằng chứng
            st["times"] = (st.get("times", []) + [now])[-200:]
            st["evidence"] = sorted(self.evidence(s, st))
        from workspace import atomic
        atomic(self.path, st)
        return st["comment"]
