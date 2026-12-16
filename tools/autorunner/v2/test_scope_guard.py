"""Scope Guard và Publish Guard: kiểm thử offline trên repo Git tạm. Không gh, CLI, thiết bị hay scheduler."""
from concurrent.futures import Future
import json
import os
from pathlib import Path
import subprocess
import tempfile
from types import SimpleNamespace
from unittest import TestCase
from unittest.mock import Mock, patch

from control import Controller
from livecheck import render
from remote import apply_poll
from workspace import Workspace

CFG = json.loads((Path(__file__).resolve().parents[1] / "config.json").read_text(encoding="utf-8"))


def sh(repo, *args):
    subprocess.run(["git", "-C", str(repo), *args], check=True, capture_output=True)


class ScopeGuard(TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.repo = Path(tmp.name)
        sh(self.repo, "init", "-q", "-b", CFG["work_branch"])
        sh(self.repo, "config", "user.email", "t@example.invalid")
        sh(self.repo, "config", "user.name", "t")
        sh(self.repo, "config", "core.autocrlf", "false")
        self.put(".gitignore", "local.properties\nmain/private.cfg\nbuild/\n")
        for f in ("android-adas/app/A.kt", "docs/lane/X.md", "main/main.c", "c6/c6.c",
                  ".github/workflows/ci.yml", "tools/autorunner/v2/workspace.py", "MASTER_TASK_LANE.md",
                  "AUTO_PROGRESS.md", "models/m.txt"):
            self.put(f, "v1\n")
        sh(self.repo, "add", "-A")
        sh(self.repo, "commit", "-qm", "base")
        sh(self.repo, "branch", CFG["main_branch"])
        self.w = Workspace.__new__(Workspace)
        self.w.repo = self.repo
        self.w.cfg = CFG
        self.w.env_git = {**os.environ, "GIT_TERMINAL_PROMPT": "0"}
        self.base = self.w.git("rev-parse", "HEAD")

    def put(self, name, text):
        p = self.repo / name
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text, encoding="utf-8")

    def commit(self):
        sh(self.repo, "add", "-A")
        sh(self.repo, "commit", "-qm", "x")

    def bad(self, fp=None):
        return self.w.lane_scope_violations(self.base, fp)

    def test_allowed_committed_and_uncommitted(self):
        self.put("android-adas/app/B.kt", "x")
        self.put("docs/lane/handoffs/issue-41.md", "x")
        self.put("AUTO_PROGRESS.md", "x")
        self.put("HANDOFF_R1.0.md", "x")
        self.assertEqual(self.bad(), [])
        self.commit()
        self.assertEqual(self.bad(), [])

    def test_committed_protected(self):
        self.put("main/main.c", "v2")
        self.commit()
        self.assertEqual(self.bad(), ["main/main.c"])

    def test_uncommitted_and_untracked_protected(self):
        self.put("c6/c6.c", "v2")
        self.put("models/new.onnx", "x")
        self.assertEqual(self.bad(), ["c6/c6.c", "models/new.onnx"])
        self.assertEqual(self.w.pre_session_violations(), ["c6/c6.c", "models/new.onnx"])

    def test_rename_out_of_scope_and_delete(self):
        sh(self.repo, "mv", "android-adas/app/A.kt", "main/A.kt")
        sh(self.repo, "rm", "-q", ".github/workflows/ci.yml")
        self.commit()
        self.assertEqual(self.bad(), [".github/workflows/ci.yml", "main/A.kt"])

    def test_rename_inside_scope(self):
        sh(self.repo, "mv", "android-adas/app/A.kt", "android-adas/app/B.kt")
        self.commit()
        self.assertEqual(self.bad(), [])

    def test_ignored_protected_files(self):
        self.put("android-adas/local.properties", "sdk.dir=a")
        self.put("main/private.cfg", "a")
        fp = self.w.protected_fingerprint()
        self.assertEqual(self.bad(fp), [])
        self.put("android-adas/local.properties", "sdk.dir=bb")
        self.put("main/private.cfg", "changed")
        self.put("main/build/out.bin", "ignored build output")
        self.assertEqual(self.bad(), [])  # Git không thấy file bị ignore
        self.assertEqual(self.bad(fp), ["protected:android-adas/local.properties", "protected:main/private.cfg"])

    def test_cannot_edit_guard_or_master_checklist(self):
        self.put("tools/autorunner/v2/workspace.py", "return []")
        self.put("MASTER_TASK_LANE.md", "- [x] tự tick")
        self.assertEqual(self.bad(), ["MASTER_TASK_LANE.md", "tools/autorunner/v2/workspace.py"])

    def test_apk_and_secret_names_blocked(self):
        self.put("android-adas/app/x.apk", "x")
        self.put("android-adas/app/k.jks", "x")
        self.assertEqual(self.bad(), ["android-adas/app/k.jks", "android-adas/app/x.apk"])

    def test_v1_violations_lane_override(self):
        self.assertEqual(self.w.violations(None), [])  # main/, c6/ có sẵn không bị coi là vi phạm
        self.put("keystore.properties", "x")
        self.commit()
        self.assertTrue(self.w.violations(None))
        sh(self.repo, "checkout", "-q", "-b", "other")
        self.assertIn("nhánh hiện tại other", self.w.violations(None)[0])


class PublishGuard(TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.task = dict(number=8, status="testing", visible=True, doc=None, cycles=1, no_code=False, stop=False)
        state = dict(tasks={"8": self.task}, issue="8", active=None, agent="codex", phase="idle", next="codex",
                     gate="develop", audit={}, agents={a: dict(until=0, runs=[]) for a in ("codex", "claude")},
                     publish=dict(issue="8", head="h" * 40, apks=[], base="b" * 40))
        self.w = SimpleNamespace(home=Path(tmp.name), cfg={**CFG, "bridge": {}}, claim=Mock(return_value=False),
                                 violations=Mock(return_value=[]), guard=Mock(return_value=False),
                                 pre_session_violations=Mock(return_value=[]),
                                 lane_scope_violations=Mock(return_value=[]),
                                 git=Mock(return_value="h" * 40), publish_git=Mock(return_value=True),
                                 publish_apk=Mock(return_value=True))
        with patch("control.load", return_value=state):
            self.c = Controller(self.w, Mock())
        self.addCleanup(self.c.pool.shutdown)
        self.c.pool.submit = self.submit
        self.c.save = Mock()
        self.c.run_cli = Mock(return_value="pong")
        self.c.sync = Mock(return_value=True)

    @staticmethod
    def submit(fn, *args):
        f = Future()
        f.set_result(fn(*args))
        return f

    def test_backlog_publish_ok(self):
        self.assertTrue(self.c.publish())
        self.w.publish_git.assert_called_once_with("h" * 40)
        self.assertIsNone(self.c.s["publish"])

    def test_backlog_publish_held_by_gate_pause_claim(self):
        for key, value in (("gate", "hold"), ("paused", True), ("unsafe", True)):
            with self.subTest(key):
                old = self.c.s[key] if key in self.c.s else None
                self.c.s[key] = value
                self.assertFalse(self.c.publish())
                self.c.s[key] = old
        self.w.claim.return_value = True
        self.assertFalse(self.c.publish())
        self.w.publish_git.assert_not_called()
        self.assertIsNotNone(self.c.s["publish"])  # giữ nguyên, không xóa

    def test_backlog_publish_blocked_on_violation(self):
        self.w.lane_scope_violations.return_value = ["main/main.c"]
        self.assertFalse(self.c.publish())
        self.w.publish_git.assert_not_called()
        self.assertEqual((self.c.s["gate"], self.c.s["paused"], self.c.s["phase"]), ("hold", True, "blocked"))

    def test_backlog_publish_blocked_when_head_moved(self):
        self.w.git.return_value = "z" * 40
        self.assertFalse(self.c.publish())
        self.w.publish_git.assert_not_called()

    def test_pre_session_violation_blocks_without_agent_switch(self):
        self.c.s["publish"] = None
        self.task["status"] = "queued"
        self.w.pre_session_violations.return_value = ["c6/c6.c"]
        self.assertFalse(self.c.cycle())
        self.c.run_cli.assert_not_called()
        self.assertEqual(self.c.s["next"], "codex")
        self.assertEqual((self.c.s["gate"], self.c.s["paused"], self.c.s["reason"]), ("hold", True, "scope"))
        # Sau khi gỡ vi phạm, vẫn giữ HOLD/PAUSED đến khi chủ repo ra lệnh.
        self.w.pre_session_violations.return_value = []
        self.assertFalse(self.c.cycle())
        self.c.run_cli.assert_not_called()
        apply_poll(self.c.s, {"8": dict(number=8, title="", body="", url="", no_code=False, doc=None)},
                   [(1, "8", "resume"), (2, "8", "develop")])
        self.assertEqual((self.c.s["gate"], self.c.s["paused"]), ("develop", False))

    def test_unsafe_tree_no_probe_no_switch(self):
        self.c.s.update(unsafe=True, publish=None)
        self.task["status"] = "queued"
        self.assertFalse(self.c.cycle())
        self.c.run_cli.assert_not_called()
        self.w.publish_git.assert_not_called()

    def test_unsafe_checkpoint_creates_no_publish(self):
        self.c.s.update(publish=None, active="8", before=dict(head="b" * 40, main="m"), no_code=False, head="h" * 40)
        self.task["status"] = "running"
        self.w.checkpoint = Mock(return_value=(False, ["LANE-R1.0-1-test.apk"]))
        self.w.committed_apk = Mock(return_value=True)
        self.c.finish("done")
        self.assertIsNone(self.c.s.get("publish"))
        self.assertEqual((self.c.s["gate"], self.c.s["paused"], self.c.s["unsafe"]), ("hold", True, True))


class LiveChecklist(TestCase):
    def test_render_counts_and_sanitizes(self):
        text = ("## Trạng thái hiện tại\n- Agent: claude\n- Token: ghp_" + "a" * 30 + "\n"
                "## R0 – Baseline\n- [x] DONE · xong @someone\n- [ ] WAITING · chờ https://x.y/z\n"
                "- [ ] password=abc\n## R1\n- [ ] LOCKED · đo trễ\n")
        out = render(text)
        self.assertIn("1/3 mục (33%)", out)
        self.assertIn("**Agent**: claude", out)
        self.assertNotIn("ghp_", out)
        self.assertNotIn("password", out)
        self.assertNotIn("@someone", out)
        self.assertNotIn("https://", out)
