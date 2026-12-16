"""Auto Release LANE P4: build APK kiểm thử từ commit đã checkpoint, ký lan-test, đưa vào Drive riêng tư.

- Build trong git worktree tạm (detached) ngoài repo, không chạm working tree của agent.
- Model openpilot lấy từ cache cục bộ, kiểm SHA256 trước khi chép (CI tải từ Drive và đổi fp32).
- Ký lại APK debug bằng android-adas/app/lan-test.jks của chính commit đó; chỉ chấp nhận khi fingerprint
  chứng chỉ trùng release.cert_sha256 (trùng V219/V228) để cài đè không cần gỡ app.
- Không ghi đè thư mục/APK đã có, không upload APK build lỗi hoặc sai chữ ký, không AAB/Store.
"""
import datetime as dt
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sys
import time
import zipfile

from owned import bounded

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from runner import Runner, secret_problems, sha256  # noqa: E402

NAME = re.compile(r"LANE-(R\d+\.\d+)-(\d{14})-test\.apk")


class ReleaseError(RuntimeError):
    pass


def tz7(epoch=None):
    return dt.datetime.fromtimestamp(epoch or time.time(), dt.timezone(dt.timedelta(hours=7))).isoformat(timespec="seconds")


class Release:
    def __init__(self, w):
        self.w = w
        self.cfg = w.cfg["release"]
        self.path = w.home / "releases_p4.json"

    # ------------------------------------------------------------ trạng thái
    def load(self):
        return json.loads(self.path.read_text(encoding="utf-8")) if self.path.exists() else {}

    def save(self, data):
        from workspace import atomic
        atomic(self.path, data)

    def next_version(self):
        series = self.cfg.get("series", "R0")
        minors = [int(v["version"].split(".")[1]) for v in self.load().values()
                  if v["version"].split(".")[0] == series]
        return f"{series}.{max(minors, default=0) + 1}"

    def last_released_head(self):
        done = [v for v in self.load().values() if v.get("status") in ("uploaded", "ready")]
        return max(done, key=lambda v: v["build"])["commit"] if done else None

    def app_changed(self, head):
        last = self.last_released_head() or self.cfg.get("baseline_commit")
        if not last:
            return True
        names = self.w.git("diff", "--name-only", last, head, "--", "android-adas", check=False)
        return bool(names.strip())

    # ------------------------------------------------------------ build
    def tool(self, *parts):
        sdk = Path(os.path.expandvars(self.w.cfg["emulator"]["sdk"]))
        bt = sorted((sdk / "build-tools").iterdir())[-1]
        return bt.joinpath(*parts)

    def env(self):
        e = self.w.env()
        sdk = os.path.expandvars(self.w.cfg["emulator"]["sdk"])
        e.update(JAVA_HOME=self.w.cfg["java_home"], ANDROID_HOME=sdk, ANDROID_SDK_ROOT=sdk,
                 GITHUB_RUN_NUMBER=str(self.cfg.get("run_number", 228)))
        return e

    def java(self):
        return str(Path(self.w.cfg["java_home"]) / "bin" / "java.exe")

    def models(self):
        cache = Path(os.path.expandvars(self.cfg["model_cache"]))
        out = {}
        for name, digest in self.cfg["models"].items():
            p = cache / name
            if not p.is_file() or sha256(p) != digest:
                raise ReleaseError(f"model {name} thiếu hoặc sai SHA256 trong cache")
            out[name] = p
        return out

    def verify(self, apk):
        """Chữ ký v2 hợp lệ, đúng chứng chỉ lan-test, đúng package, có đủ model."""
        r = bounded([self.java(), "-jar", str(self.tool("lib", "apksigner.jar")), "verify", "--verbose",
                     "--print-certs", str(apk)], self.w.repo, self.env(), 300)
        cert = re.search(r"Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})", r.stdout)
        if r.returncode or "Verified using v2 scheme (APK Signature Scheme v2): true" not in r.stdout:
            raise ReleaseError("apksigner verify thất bại")
        if not cert or cert.group(1) != self.cfg["cert_sha256"]:
            raise ReleaseError("chứng chỉ ký khác lan-test (không cài đè được)")
        b = bounded([str(self.tool("aapt2.exe")), "dump", "badging", str(apk)], self.w.repo, self.env(), 120)
        m = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", b.stdout)
        if not m or m.group(1) != self.cfg["package"]:
            raise ReleaseError("sai package")
        with zipfile.ZipFile(apk) as z:
            for name, digest in self.cfg["models"].items():
                if hashlib.sha256(z.read("assets/" + name)).hexdigest() != digest:
                    raise ReleaseError(f"APK thiếu model {name}")
        return dict(cert_sha256=cert.group(1), package=m.group(1), version_code=int(m.group(2)),
                    version_name=m.group(3))

    def password(self, gradle):
        m = re.search(r'storePassword\s*=\s*"([^"]+)"', gradle.read_text(encoding="utf-8"))
        if not m:
            raise ReleaseError("không đọc được cấu hình khóa lan-test")
        return m.group(1)

    def build(self, ref, version=None, log=lambda *_: None):
        version = version or self.next_version()
        stamp = time.strftime("%Y%m%d%H%M%S")
        name = f"LANE-{version}-{stamp}-test.apk"
        commit = self.w.git("rev-parse", ref + "^{commit}")
        branch = (ref if self.w.git("show-ref", "--verify", "--quiet", "refs/heads/" + ref, check=False) is not None
                  and self.w.ref_sha("refs/heads/" + ref) else self.w.git("rev-parse", "--abbrev-ref", "HEAD"))
        out_dir = self.w.repo / "artifacts" / "builds"
        out_dir.mkdir(parents=True, exist_ok=True)
        apk = self.w.repo / "artifacts" / name
        if apk.exists():
            raise ReleaseError("APK cùng tên đã tồn tại")
        wt = Path(os.path.expandvars(self.cfg["build_root"])) / stamp
        log_path = out_dir / f"{stamp}.log"
        self.w.git("worktree", "add", "--detach", str(wt), commit)
        meta = dict(version=version, build=stamp, file=name, commit=commit, branch=branch, status="building",
                    started=tz7())
        try:
            assets = wt / "android-adas/app/src/main/assets"
            assets.mkdir(parents=True, exist_ok=True)
            for n, p in self.models().items():
                shutil.copyfile(p, assets / n)
            gradle_dir = wt / "android-adas"
            log("start", "build")
            t0 = time.time()
            r = bounded(["cmd.exe", "/d", "/c", str(gradle_dir / "gradlew.bat"), "--no-daemon", "assembleDebug"], gradle_dir,
                        self.env(), int(self.cfg.get("build_timeout_s", 3600)))
            log_path.write_text(r.stdout + "\n" + r.stderr, encoding="utf-8", errors="replace")
            meta["build_seconds"] = int(time.time() - t0)
            if r.returncode or "BUILD SUCCESSFUL" not in r.stdout:
                raise ReleaseError(f"Gradle lỗi (exit {r.returncode}), xem artifacts/builds/{stamp}.log")
            log("finish", "build")
            raw = gradle_dir / "app/build/outputs/apk/debug/app-debug.apk"
            jks = gradle_dir / "app/lan-test.jks"
            env = {**self.env(), "LANE_KS_PASS": self.password(gradle_dir / "app/build.gradle.kts")}
            s = bounded([self.java(), "-jar", str(self.tool("lib", "apksigner.jar")), "sign", "--ks", str(jks),
                         "--ks-key-alias", "lan", "--ks-pass", "env:LANE_KS_PASS", "--key-pass", "env:LANE_KS_PASS",
                         "--v1-signing-enabled", "true", "--v2-signing-enabled", "true", "--out", str(apk), str(raw)],
                        gradle_dir, env, 600)
            if s.returncode:
                raise ReleaseError("apksigner sign thất bại")
            meta.update(self.verify(apk), sha256=sha256(apk), size=apk.stat().st_size, status="built",
                        finished=tz7())
            return apk, meta
        except Exception:
            if apk.exists():
                bad = apk.with_suffix(".apk.failed")
                apk.replace(bad)
            raise
        finally:
            r = self.w.git("worktree", "remove", "--force", str(wt), check=False)
            if wt.exists():
                shutil.rmtree(wt, ignore_errors=True)
                self.w.git("worktree", "prune", check=False)

    # ------------------------------------------------------------ Drive
    def root(self):
        backend, folder = self.w.backend()
        if backend != "folder" or not folder:
            raise ReleaseError("chưa thấy Google Drive for Desktop")
        root = Path(folder) / self.cfg["root"]
        if not root.is_dir() or not (self.w.home / "private-drive.confirmed").exists():
            raise ReleaseError("thư mục Drive riêng tư chưa xác minh")
        return root

    def docs(self, meta, tests):
        log = self.w.git("log", "--format=%h %ad %s", "--date=short", "-30", meta["commit"], "--", "android-adas")
        changelog = (f"# {meta['version']} · build {meta['build']}\n\nCommit {meta['commit']} · nhánh {meta['branch']}\n\n"
                     "## Thay đổi android-adas (30 commit gần nhất)\n\n" + "\n".join("- " + l for l in log.splitlines()) + "\n")
        report = "\n".join([
            f"# BUILD REPORT {meta['version']} (build {meta['build']})", "",
            f"- Repo: {self.w.cfg['bridge']['repo']} · module android-adas · commit {meta['commit']}",
            f"- Build: assembleDebug · {meta.get('build_seconds', '?')} s · bắt đầu {meta['started']} · xong {meta['finished']}",
            f"- Package {meta['package']} · versionCode {meta['version_code']} · versionName {meta['version_name']}",
            f"- Ký: lan-test (cài đè V219/V228), SHA-256 chứng chỉ {meta['cert_sha256']}",
            f"- APK SHA-256 {meta['sha256']} · {meta['size']} byte",
            "- Model openpilot: driving_vision.onnx, driving_policy.onnx (fp32, trùng bản CI V219/V228)",
            "- Không AAB, không Store, không production signing.", ""])
        test = "\n".join([f"# Kết quả kiểm thử {meta['version']}", "", tests or "NOT TESTED", "",
                          "Chưa thử thực địa. Nghiệm thu trên xe do chủ dự án xác nhận.", ""])
        install = "\n".join([
            f"# Cài đặt {meta['file']}", "",
            "1. Tải APK từ thư mục này trên Google Drive về điện thoại.",
            "2. Mở file, cho phép cài từ nguồn này nếu được hỏi. Cài đè lên bản LANE hiện tại, không cần gỡ app.",
            f"3. Kiểm tra Cài đặt > Thông tin: versionName {meta['version_name']} (số dựng cố định), đối chiếu SHA256.txt.",
            "4. Nếu báo xung đột chữ ký: dừng, không gỡ app, báo lại trên Issue #41.", ""])
        sha = f"{meta['sha256']}  {meta['file']}\n{meta['size']} byte\nChứng chỉ ký SHA-256 {meta['cert_sha256']}\n"
        return {"CHANGELOG.md": changelog, "BUILD_REPORT.md": report, "TEST_REPORT.md": test,
                "INSTALL.md": install, "SHA256.txt": sha}

    def upload(self, apk, meta, tests=""):
        root = self.root()
        dest = root / f"{meta['version']} ({meta['build']})"
        dest.mkdir()  # FileExistsError: không bao giờ ghi đè bản cũ
        docs = self.docs(meta, tests)
        stage = self.w.home / "stage" / meta["build"]
        stage.mkdir(parents=True, exist_ok=True)
        files = []
        for n, text in docs.items():
            (stage / n).write_text(text, encoding="utf-8")
            files.append(stage / n)
        bad = secret_problems(files, [self.password(self.w.repo / "android-adas/app/build.gradle.kts")]
                              if (self.w.repo / "android-adas/app/build.gradle.kts").exists() else [])
        if bad:
            raise ReleaseError("chặn upload: " + "; ".join(bad))
        for f in files:
            shutil.copyfile(f, dest / f.name)
        with (dest / meta["file"]).open("xb") as out, apk.open("rb") as src:
            shutil.copyfileobj(src, out)
        if sha256(dest / meta["file"]) != meta["sha256"]:
            raise ReleaseError("SHA256 bản trên Drive không khớp")
        meta.update(status="uploaded", folder=f"{self.cfg['root']}/{dest.name}", uploaded=tz7())
        data = self.load()
        data[meta["file"]] = meta
        self.save(data)
        return meta

    def refresh(self, wait_s=0):
        """Chờ DriveFS đồng bộ: có ID Drive thật mới coi là APK READY và cập nhật LATEST_RELEASE.md."""
        from workspace import drive_match
        data = self.load()
        end = time.time() + wait_s
        changed = False
        while True:
            for k, m in data.items():
                if m.get("status") != "uploaded":
                    continue
                path = self.root() / f"{m['version']} ({m['build']})" / m["file"]
                with path.open("rb") as f:
                    fid = drive_match(path, hashlib.file_digest(f, "md5").hexdigest())
                if fid:
                    m.update(status="ready", link=f"https://drive.google.com/file/d/{fid}/view", ready=tz7())
                    changed = True
            if changed or time.time() >= end or not any(m.get("status") == "uploaded" for m in data.values()):
                break
            time.sleep(20)
        if changed:
            self.save(data)
            self.write_latest(data)
        return data

    def write_latest(self, data):
        ready = sorted((m for m in data.values() if m.get("status") == "ready"), key=lambda m: m["build"])
        if not ready:
            return
        m = ready[-1]
        lines = ["# EVCarHUD LANE P4 · APK kiểm thử mới nhất", "",
                 f"- Phiên bản: **{m['version']}** (build {m['build']}) · trạng thái APK READY (build + chữ ký đã xác minh)",
                 f"- APK: [{m['file']}]({m['link']})",
                 f"- Thư mục: `{m['folder']}` (APK, CHANGELOG, BUILD_REPORT, TEST_REPORT, INSTALL, SHA256)",
                 f"- Repo EVCarHUD_P4 · android-adas · commit `{m['commit'][:12]}` · nhánh {m['branch']}",
                 f"- SHA-256 `{m['sha256']}` · {m['size']} byte · ký lan-test (cài đè, không cần gỡ app)",
                 f"- Upload: {m['uploaded']} · xác minh Drive: {m['ready']}",
                 "- Chưa nghiệm thu thực địa. File riêng tư trong Drive của chủ dự án, không chia sẻ công khai.",
                 "- Thư mục LEGACY – WRONG REPOSITORY: bản R1.0/R1.1 cũ build từ EVCarHUD_Android, KHÔNG cài.",
                 "", "## Các bản trước", ""]
        lines += [f"- {x['version']} ({x['build']}): {x['link']}" for x in reversed(ready[:-1][-10:])]
        text = "\n".join(lines) + "\n"
        local = self.w.home / "LATEST_RELEASE.md"
        local.write_text(text, encoding="utf-8")
        shutil.copyfile(local, self.root() / "LATEST_RELEASE.md")

    def build_and_publish(self, ref, version=None, tests="", log=lambda *_: None, wait_s=900):
        apk, meta = self.build(ref, version, log)
        self.upload(apk, meta, tests)
        data = self.refresh(wait_s)
        return data[meta["file"]]


if __name__ == "__main__":
    # Dùng thủ công dưới giám sát: python -B release.py <ref> [version]
    sys.stdout.reconfigure(encoding="utf-8")
    from workspace import Workspace
    w = Workspace(Path(__file__).resolve().parents[3])
    rel = Release(w)
    m = rel.build_and_publish(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None,
                              tests=sys.argv[3] if len(sys.argv) > 3 else "",
                              log=lambda *a: print(*a, flush=True))
    print(json.dumps({k: m.get(k) for k in ("version", "build", "file", "status", "sha256", "folder", "version_code")},
                     ensure_ascii=False))
