# HANDOFF – Issue #41 R0 Auto Runner

- Trạng thái: READY_FOR_HANDOFF (R0 thiết lập xong; Runner cũ đã Drain; APK R0.1 READY trên Drive; chờ chủ dự án thử và kích hoạt)
- Agent: Claude Code · nhánh lane/auto-development · base 067b4b71e224 (lane/integration)
- Chi tiết, bằng chứng và lệnh: AUTO_PROGRESS.md (checkpoint 2026-12-16 22:50 GMT+7)
- Auto Release thủ công: `python -B tools/autorunner/v2/release.py <ref> [Rx.y] [ghi chú kiểm thử]`
- Checklist: MASTER_TASK_LANE.md → Live Status trên Issue #41

## Lệnh kiểm tra
- `python -B -m unittest discover -s tools/autorunner/v2 -p "test_*.py"` (41 test)
- `.\AUTO_RUNNER_LANE.ps1 -Action Check` · `-Action Isolation` · `-Action Status`

## Kích hoạt (chỉ chủ dự án, sau khi R0 đạt)
1. Runner cũ đã Drain và thoát; `-Action Isolation` không báo lỗi.
2. `.\AUTO_RUNNER_LANE.ps1 -Action Activate -PrivateDriveConfirmed` (task đang Disabled). Gate vẫn HOLD.
3. Runner chỉ nhận Issue có nhãn `auto-dev` do chủ repo tạo; mở phát triển bằng comment `/develop`.

## Rollback
- `-Action Drain`, chờ task rời Running, rồi `-Action Rollback` (Disable + export + gỡ task).
- Hoặc `Unregister-ScheduledTask -TaskName 'LANE P4 Auto Runner V2'` khi task chưa từng chạy.
- Nhánh/worktree thử: `git worktree remove H:/Projects/EVCarHUD_LANE_wt/v228`, `git branch -D lane/candidate-v228`.
- Code: revert commit hạ tầng trên lane/auto-development; không đụng lane/integration.
