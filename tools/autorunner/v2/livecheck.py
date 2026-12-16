"""GitHub Live Checklist cho Issue MASTER CONTROL.

Nguồn duy nhất: MASTER_TASK_LANE.md (agent trong phiên Runner không được sửa, xem Scope Guard).
Chỉ hiển thị dòng checklist và khóa trạng thái đã định dạng; lọc secret, @mention và liên kết.
"""
from pathlib import Path
import re
import sys

ITEM = re.compile(r"^\s*- \[( |x|X)\] (.+)$")
HEAD = re.compile(r"^(##+) (.+)$")
FIELD = re.compile(r"^- ([^:]{1,40}): (.{0,200})$")
STATUSES = ("DONE", "RUNNING", "WAITING", "BLOCKED", "LOCKED", "TESTING", "APK READY")
SECRET = re.compile(r"(gh[pousr]_[A-Za-z0-9]{20,}|sk-[A-Za-z0-9_-]{20,}|AIza[0-9A-Za-z_-]{30,}|"
                    r"-----BEGIN [A-Z ]*PRIVATE KEY|password\s*[=:]|token\s*[=:])", re.I)
ZWSP = chr(0x200B)
AUTO = re.compile(r"\s*\[auto:([a-z0-9]+)\]")


def clean(text, limit=160):
    text = text.replace("@", "@" + ZWSP).replace("<", "&lt;").replace(">", "&gt;")
    text = re.sub(r"https?://\S+", "[link]", text)
    return text[:limit]


def parse(text, evidence=frozenset()):
    sections, status, current = [], [], None
    in_status = False
    for line in text.splitlines():
        h = HEAD.match(line)
        if h:
            title = h.group(2).strip()
            in_status = title.lower().startswith("trạng thái hiện tại")
            current = None if in_status else dict(title=title, items=[])
            if current:
                sections.append(current)
            continue
        if in_status:
            f = FIELD.match(line.strip())
            if f and not SECRET.search(line):
                status.append((clean(f.group(1), 40), clean(f.group(2), 200)))
            continue
        m = ITEM.match(line)
        if m and current is not None and not SECRET.search(line):
            body = m.group(2).strip()
            auto = AUTO.search(body)
            done = m.group(1) != " " or bool(auto and auto.group(1) in evidence)
            if done and auto and m.group(1) == " ":
                body = re.sub(r"^(WAITING|LOCKED|TESTING|RUNNING|BLOCKED) ·", "DONE ·", body)
            current["items"].append((done, clean(AUTO.sub("", body))))
    return status, [s for s in sections if s["items"]]


def render(text, evidence=frozenset()):
    status, sections = parse(text, evidence)
    done = sum(d for s in sections for d, _ in s["items"])
    total = sum(len(s["items"]) for s in sections)
    pct = round(100 * done / total) if total else 0
    out = [f"### Live Checklist · {done}/{total} mục ({pct}%)", ""]
    if status:
        out += [f"- **{k}**: {v}" for k, v in status] + [""]
    for s in sections:
        d = sum(x for x, _ in s["items"])
        n = len(s["items"])
        opened = " open" if d < n and s["title"].startswith(("R0", "Thiết lập")) else ""
        out.append(f"<details{opened}><summary><b>{clean(s['title'], 80)}</b> · {d}/{n} "
                   f"({round(100 * d / n)}%)</summary>\n")
        out += [f"- [{'x' if x else ' '}] {t}" for x, t in s["items"]]
        out.append("\n</details>")
    out.append("")
    out.append("Trạng thái: " + " · ".join(STATUSES) + ". Checklist chỉ tick khi có bằng chứng checkpoint/kiểm thử; "
               "nghiệm thu thực địa do chủ dự án xác nhận.")
    return "\n".join(out)


def checklist(repo, evidence=frozenset()):
    path = Path(repo) / "MASTER_TASK_LANE.md"
    try:
        return render(path.read_text(encoding="utf-8"), evidence)[:50000]
    except OSError:
        return "### Live Checklist · thiếu MASTER_TASK_LANE.md"


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    print(checklist(sys.argv[1] if len(sys.argv) > 1 else Path(__file__).resolve().parents[3]))
