"""Auto Release, Live Status #41 và kiểm tra tài nguyên. Offline: không gh, Gradle, Drive thật."""
from concurrent.futures import Future
import hashlib
import json
import os
from pathlib import Path
import tempfile
from types import SimpleNamespace
from unittest import TestCase, skipUnless
from unittest.mock import Mock, patch

from control import Controller
from dashboard import MARK, Dashboard, heartbeat_ok, label
from livecheck import render
from release import Release, ReleaseError
from workspace import Workspace

CFG = json.loads((Path(__file__).resolve().parents[1] / "config.json").read_text(encoding="utf-8"))
DEBUG_APK = Path(r"H:/Projects/EVCarHUD_LANE_wt/v228/android-adas/app/build/outputs/apk/debug/app-debug.apk")


def tmpdir(case):
    t = tempfile.TemporaryDirectory()
    case.addCleanup(t.cleanup)
    return Path(t.name)


class LiveStatus(TestCase):
    def test_labels(self):
        self.assertEqual(label(dict(phase="blocked")), "BLOCKED")
        self.assertEqual(label(dict(phase="running", paused=True)), "PAUSED")
        self.assertEqual(label(dict(phase="running")), "RUNNING")
        self.assertEqual(label(dict(phase="testing")), "TESTING")
        self.assertEqual(label(dict(phase="waiting", gate="hold")), "WAITING")
        self.assertEqual(label(dict(phase="idle", gate="hold")), "HOLD")
        self.assertEqual(label(dict(phase="halt")), "STOPPED")

    def test_heartbeat_evidence(self):
        self.assertTrue(heartbeat_ok([0, 300, 600]))
        self.assertTrue(heartbeat_ok([0, 590, 1180]))
        self.assertFalse(heartbeat_ok([0, 300]))
        self.assertFalse(heartbeat_ok([0, 700, 1400]))  # khoảng cách > 10 phút không tính

    def test_auto_tick_only_with_evidence(self):
        text = "## R0\n- [ ] WAITING · báo cáo 10 phút [auto:heartbeat10]\n- [ ] WAITING · khác\n"
        self.assertIn("0/2", render(text))
        out = render(text, {"heartbeat10"})
        self.assertIn("1/2", out)
        self.assertIn("- [x] DONE · báo cáo 10 phút", out)
        self.assertNotIn("[auto:", out)

    def test_update_patches_single_comment(self):
        home = tmpdir(self)
        repo = tmpdir(self)
        (repo / "MASTER_TASK_LANE.md").write_text("## R0\n- [ ] WAITING · x [auto:activated]\n", encoding="utf-8")
        w = SimpleNamespace(home=home, repo=repo, cfg=CFG)
        gh = Mock()
        calls = []

        def api(endpoint, method="GET", data=None, pages=False):
            calls.append((endpoint, method))
            if endpoint == "":
                return {"owner": {"id": 1}}
            if endpoint.endswith("/comments?per_page=100"):
                return [{"id": 5, "user": {"id": 2}, "body": MARK}, {"id": 9, "user": {"id": 1}, "body": MARK + "x"}]
            return {"id": 9}
        gh.api.side_effect = api
        s = dict(phase="waiting", reason="resources", gate="hold", resource_wait="3D Map: đang giữ khóa",
                 next="codex", head="a" * 40)
        d = Dashboard(w, gh)
        self.assertEqual(d.update(s), 9)
        self.assertEqual(d.update(s), 9)
        patches = [c for c in calls if c[1] == "PATCH"]
        self.assertEqual(patches, [("/issues/comments/9", "PATCH")] * 2)
        self.assertFalse([c for c in calls if c[1] == "POST"])
        body = gh.api.call_args.args[2]["body"]
        self.assertTrue(body.startswith(MARK))
        self.assertIn("**WAITING**", body)
        self.assertIn("tài nguyên bận: 3D Map", body)
        self.assertIn("- [x] DONE · x", body)  # đã gửi Live Status → activated

    def test_supervised_update_is_not_heartbeat(self):
        home, repo = tmpdir(self), tmpdir(self)
        (repo / "MASTER_TASK_LANE.md").write_text("## R0\n- [ ] WAITING · x [auto:activated]\n", encoding="utf-8")
        (home / "dashboard.json").write_text(json.dumps({"comment": 9}))
        gh = Mock()
        gh.api.return_value = {"id": 9}
        Dashboard(SimpleNamespace(home=home, repo=repo, cfg=CFG), gh).update(dict(phase="idle", gate="hold",
                                                                                   supervised=True))
        body = gh.api.call_args.args[2]["body"]
        self.assertIn("chưa có (Runner chưa chạy)", body)
        self.assertIn("- [ ] WAITING · x", body)
        self.assertNotIn("times", json.loads((home / "dashboard.json").read_text()))


class Resources(TestCase):
    def ws(self, homes):
        w = Workspace.__new__(Workspace)
        w.repo = tmpdir(self)
        w.cfg = {**CFG, "isolation": {"foreign_homes": [str(h) for h in homes]}}
        w.env_git = dict(os.environ)
        w.foreign_processes = Mock(return_value=None)
        return w

    def test_foreign_runner_states(self):
        h = tmpdir(self) / "evcarhud-3d-map" / ".autorunner"
        h.mkdir(parents=True)
        w = self.ws([h])
        self.assertIsNone(w.resources_busy())
        (h / "lock").write_text("1")
        self.assertIn("evcarhud-3d-map", w.resources_busy())
        (h / "lock").unlink()
        (h / "state.json").write_text(json.dumps({"runs": [{"outcome": "running"}]}))
        self.assertIn("phiên AI", w.resources_busy())
        (h / "state.json").write_text(json.dumps({"runs": [{"outcome": "ok"}]}))
        (h / "v2").mkdir()
        (h / "v2" / "control.json").write_text(json.dumps({"active": "8", "phase": "running"}))
        self.assertIn("V2", w.resources_busy())


class ControllerRelease(TestCase):
    def setUp(self):
        self.task = dict(number=8, status="queued", visible=True, doc=None, cycles=1, no_code=False, stop=False)
        state = dict(tasks={"8": self.task}, issue="8", active=None, agent="codex", phase="idle", next="codex",
                     gate="develop", audit={}, agents={a: dict(until=0, runs=[]) for a in ("codex", "claude")})
        self.w = SimpleNamespace(home=tmpdir(self), cfg=CFG, claim=Mock(return_value=False),
                                 violations=Mock(return_value=[]), guard=Mock(return_value=False),
                                 pre_session_violations=Mock(return_value=[]),
                                 lane_scope_violations=Mock(return_value=[]), resources_busy=Mock(return_value=None),
                                 git=Mock(return_value="h" * 40), publish_git=Mock(return_value=True),
                                 publish_apk=Mock(return_value=True), committed_apk=Mock(return_value=False))
        with patch("control.load", return_value=state):
            self.c = Controller(self.w, Mock())
        self.addCleanup(self.c.pool.shutdown)
        self.c.pool.submit = lambda fn, *a: self.done(fn, *a)
        self.c.save = Mock()
        self.c.run_cli = Mock(return_value="pong")
        self.c.sync = Mock(return_value=True)
        self.c._rel = Mock()

    @staticmethod
    def done(fn, *args):
        f = Future()
        try:
            f.set_result(fn(*args))
        except Exception as exc:  # noqa: BLE001
            f.set_exception(exc)
        return f

    def test_busy_resources_wait_without_session(self):
        self.w.resources_busy.return_value = "evcarhud-3d-map: đang giữ khóa"
        self.assertFalse(self.c.cycle())
        self.c.run_cli.assert_not_called()
        self.assertEqual((self.c.s["phase"], self.c.s["reason"]), ("waiting", "resources"))
        self.assertIn("3d-map", self.c.s["resource_wait"])

    def test_checkpoint_requests_build_and_records_handoff(self):
        self.c._rel.app_changed.return_value = True
        for agent in ("codex", "claude"):
            self.c.s.update(active="8", agent=agent, before=dict(head="b" * 40, main="m", apks={}),
                            no_code=False, head="h" * 40, publish=None)
            self.task["status"] = "running"
            self.w.checkpoint = Mock(return_value=(True, []))
            self.c.finish("continue")
        self.assertTrue(self.c.s["publish"]["build"])
        self.assertTrue(self.c.s["handoff_ok"])

    def test_failed_build_is_not_uploaded_or_retried(self):
        self.c.s["publish"] = dict(issue="8", head="h" * 40, apks=[], base="b" * 40, build=True)
        self.c._rel.build_and_publish.side_effect = ReleaseError("Gradle lỗi")
        self.assertTrue(self.c.publish())
        self.assertEqual(self.c._rel.build_and_publish.call_count, 1)
        self.assertEqual(self.c.s["build"], "fail")
        self.assertIsNone(self.c.s["publish"])
        self.assertNotIn("apk", self.c.s)

    def test_successful_build_records_apk(self):
        self.c.s["publish"] = dict(issue="8", head="h" * 40, apks=[], base="b" * 40, build=True)
        self.c._rel.build_and_publish.return_value = dict(file="LANE-R0.2-20261216230000-test.apk", status="ready")
        self.assertTrue(self.c.publish())
        self.assertEqual(self.c.s["apk"], "LANE-R0.2-20261216230000-test.apk")

    def test_build_blocked_while_hold(self):
        self.c.s.update(gate="hold", publish=dict(issue="8", head="h" * 40, apks=[], base="b" * 40, build=True))
        self.assertFalse(self.c.publish())
        self.c._rel.build_and_publish.assert_not_called()


class Upload(TestCase):
    def setUp(self):
        self.drive = tmpdir(self)
        (self.drive / CFG["release"]["root"]).mkdir(parents=True)
        home = tmpdir(self)
        (home / "private-drive.confirmed").write_text("x")
        self.w = SimpleNamespace(cfg=CFG, home=home, repo=tmpdir(self), backend=lambda: ("folder", str(self.drive)),
                                 git=Mock(return_value="abc 2026-12-16 thay đổi"))
        self.apk = tmpdir(self) / "LANE-R0.1-20261216220000-test.apk"
        self.apk.write_bytes(b"apk")
        self.meta = dict(version="R0.1", build="20261216220000", file=self.apk.name, commit="c" * 40, branch="b",
                         started="s", finished="f", package="com.evcarhud.adas", version_code=328,
                         version_name="0.1.228", cert_sha256=CFG["release"]["cert_sha256"],
                         sha256=hashlib.sha256(b"apk").hexdigest(), size=3)

    def test_upload_layout_and_no_overwrite(self):
        r = Release(self.w)
        m = r.upload(self.apk, dict(self.meta), "unit test PASS")
        dest = self.drive / CFG["release"]["root"] / "R0.1 (20261216220000)"
        self.assertEqual(sorted(p.name for p in dest.iterdir()), sorted(
            ["BUILD_REPORT.md", "CHANGELOG.md", "INSTALL.md", "SHA256.txt", "TEST_REPORT.md", self.apk.name]))
        self.assertEqual(m["status"], "uploaded")
        self.assertFalse((self.drive / CFG["release"]["root"] / "LATEST_RELEASE.md").exists())  # chưa READY
        with self.assertRaises(FileExistsError):
            r.upload(self.apk, dict(self.meta))
        self.assertEqual(r.next_version(), "R0.2")

    def test_requires_confirmed_private_drive(self):
        (self.w.home / "private-drive.confirmed").unlink()
        with self.assertRaises(ReleaseError):
            Release(self.w).upload(self.apk, dict(self.meta))

    @skipUnless(DEBUG_APK.is_file(), "cần APK debug cục bộ")
    def test_debug_key_rejected(self):
        w = Workspace.__new__(Workspace)
        w.repo, w.cfg, w.env_git, w.home = Path(__file__).resolve().parents[3], CFG, dict(os.environ), tmpdir(self)
        with self.assertRaisesRegex(ReleaseError, "chứng chỉ ký khác lan-test"):
            Release(w).verify(DEBUG_APK)
