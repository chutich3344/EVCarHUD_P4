"""Offline tests. No live state, gh, CLI, device or scheduler."""
from concurrent.futures import Future
from pathlib import Path
from types import SimpleNamespace
from unittest import TestCase
from unittest.mock import Mock, patch
import tempfile

from control import Controller
from remote import Github, MARK, RateLimited, response, report


class Reporting(TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tick = 1000
        self.task = dict(status="running", visible=True, doc=42, published="running")
        state = dict(tasks={"8": self.task}, issue="8", active="8", agent="codex",
                     phase="running", next="codex", gate="develop", audit={},
                     checkpoint="a"*32, head="b"*40, apk="LANE-R1.1-123-test.apk")
        w = SimpleNamespace(home=Path(tmp.name), cfg={"bridge": {}})
        self.api = Mock()
        self.api.poll.return_value = ({"8": dict(doc=42, title="", body="", url="", no_code=False)}, [])
        self.api.publish.return_value = 42
        for name in ("time", "monotonic"):
            self.enterContext(patch("control.time." + name, lambda: self.tick))
        with patch("control.load", return_value=state):
            self.c = Controller(w, self.api)
        self.addCleanup(self.c.pool.shutdown)
        self.c.pool.submit = self.submit
        self.c.save = Mock()
        self.c.s["online"] = True
        self.c.poll_at = self.tick + 45

    @staticmethod
    def submit(fn, *args):
        f = Future()
        try:
            value = fn(*args)
            if isinstance(value, Future):
                return value
            f.set_result(value)
        except Exception as exc:
            f.set_exception(exc)
        return f

    def test_long_build_and_slow_poll(self):
        cli, poll = Future(), Future()
        self.api.poll.return_value = poll
        self.c.signals.put(("start", "build"))
        times = []

        def publish(n, doc, body, label):
            times.append(self.tick)
            return 42

        def advance(_):
            self.tick += 5
            self.c.signals.put(("progress", ""))
            if self.tick >= 2900:
                cli.set_result("done")

        self.api.publish.side_effect = publish
        with patch("control.time.sleep", advance):
            self.assertEqual(self.c.wait(lambda: cli), "done")
        for call in self.api.publish.call_args_list:
            n, doc, body, label = call.args
            self.assertEqual((n, doc, label), ("8", 42, None))
            self.assertIn("build đang chạy", body)
        self.assertGreaterEqual(len(times), 10)
        self.assertLessEqual(max(b-a for a, b in zip(times, times[1:] + [self.tick])), 190)
        self.assertEqual(self.c.s["milestone"]["at"], 1000)
        poll.set_result(({"8": dict(doc=42, title="", body="", url="", no_code=False)}, []))
        self.c.pulse()
        self.c.event("finish", "build")
        self.c.pulse()
        self.assertIn("build xong", self.api.publish.call_args.args[2])

    def test_transition_during_write(self):
        first = Future()
        self.api.publish.side_effect = [first, 42]
        self.c.pulse()
        self.c.event("fail", "test")
        first.set_result(42)
        self.c.pulse()
        body = self.api.publish.call_args.args[2]
        for field in ("kiểm thử lỗi", "a"*32, "b"*12, "#8", "codex", "LANE-R1.1-123-test.apk"):
            self.assertIn(field, body)
        self.assertEqual(self.api.publish.call_count, 2)

    def test_backoff_and_rediscovery(self):
        self.task["doc"] = None
        self.api.publish.side_effect = [ConnectionError(), ConnectionError(), 42]
        for delay in (15, 30):
            self.c.network()
            self.c.network()
            self.assertEqual(self.c.retry_at, self.tick + delay)
            self.tick += delay - 1
            self.c.network(force=True)
            self.assertIsNone(self.c.net)
            self.tick += 1
            self.c.network()
        self.c.network()
        self.c.network()
        self.assertEqual([x.args[1] for x in self.api.publish.call_args_list], [None, 42, 42])
        self.assertEqual(self.c.write_failures, 0)

    def test_backoff_cap(self):
        self.api.poll.side_effect = ConnectionError()
        for delay in (15, 30, 60, 120, 240, 300, 300):
            self.c.network(force=True)
            self.c.network()
            self.assertEqual(self.c.retry_at - self.tick, delay)
            self.tick += delay

    def test_rate_limit(self):
        self.api.publish.side_effect = RateLimited(901)
        self.c.network()
        self.c.network()
        self.tick += 900
        self.assertFalse(self.c.sync())
        self.api.poll.assert_not_called()
        self.assertEqual(self.c.s["retry_epoch"], 1901)

    def test_headers(self):
        r = SimpleNamespace(returncode=0, stdout="HTTP/2.0 200 OK\r\nLink: x\r\n\r\n[1]")
        self.assertEqual(response(r), [1])
        r.returncode = 1
        r.stdout = "HTTP/2 403 Forbidden\nRetry-After: 120\nX-RateLimit-Remaining: 0\nX-RateLimit-Reset: 1500\n\n{}"
        with self.assertRaises(RateLimited) as err:
            response(r)
        self.assertEqual(err.exception.delay, 501)

    @patch("remote.bounded")
    def test_pages_and_rate_limit(self, bounded):
        gh = Github("owner/lane", None)
        bounded.side_effect = [
            SimpleNamespace(returncode=0, stdout="HTTP/2 200 OK\nServer: gh\n\n" + str(list(range(100)))),
            SimpleNamespace(returncode=1, stdout="HTTP/2 429 Slow\nRetry-After: 300\n\n{}")]
        with self.assertRaises(RateLimited):
            gh.api("/issues?per_page=100", pages=True)
        self.assertIn("repos/owner/lane/issues?per_page=100&page=2", bounded.call_args.args[0])
        with self.assertRaises(RateLimited):
            gh.api("")
        self.assertEqual(bounded.call_count, 2)

    def test_label_deferred_once(self):
        self.task.update(published="queued", notify=True)
        poll = Future()
        self.c.net = (poll, None, None)
        self.c.network()
        self.c.network()
        self.tick += 20
        self.c.network()
        self.assertEqual(self.api.publish.call_count, 1)
        poll.set_result(self.api.poll.return_value)
        self.c.network()
        self.assertEqual(self.api.publish.call_args.args[-1], "running")

    def test_owner_only_and_patch(self):
        gh = Github("owner/lane", None)
        owner = dict(id=1, login="owner")
        comments = [dict(id=42, user=owner, body=MARK),
                    dict(id=43, user=dict(id=2), body=MARK),
                    dict(id=44, user=dict(id=2), body="/stop")]
        gh.api = Mock(side_effect=[dict(owner=owner, full_name="owner/lane"),
                                   [dict(number=8, user=owner, title="", body="", labels=[], html_url="")],
                                   comments, dict(id=42)])
        items, commands = gh.poll()
        self.assertEqual(commands, [])
        gh.publish(8, items["8"]["doc"], "ok", None)
        gh.api.assert_called_with("/issues/comments/42", "PATCH", {"body": MARK + "\nok"})

    def test_no_raw_activity(self):
        self.c.s.update(progress=123, checkpoint="sensitive", apk="sensitive", reason="sensitive")
        body = report(self.c.s, self.tick)
        self.assertNotIn("sensitive", body)
        self.assertIn("chưa ghi nhận", body)
