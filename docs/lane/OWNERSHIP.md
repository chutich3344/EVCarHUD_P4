# Module ownership
| Module | Lead | Review |
|---|---|---|
| MirrorCam, CameraWifi, StartupCheck, preview | ChatGPT | Claude |
| Overlay, HudLink, BLE T1/T2, build | ChatGPT | Claude |
| TLight, VehDet, YOLO, Openpilot, 3D, vision tests | Claude | ChatGPT |
| map3d/ (lớp tích hợp bản đồ 3D trong app; Map Core do Gemini làm ở repo evcarhud-3d-map, xem TEAM_WORKFLOW.md) | Claude | ChatGPT |
| car/ (màn xe Android Auto, remote) | Claude | ChatGPT |
| AdasService | Shared, claim specific functions | Other agent |
| Field acceptance / stable promotion | Owner | Both |
No AI can rely on GitHub identity to distinguish agents if same account. Claims are coordination records, not atomic locks. Shared changes require explicit review. No firmware edits here.

## Map Core và phối hợp liên repo
Gemini lead Map Core tại evcarhud-3d-map; Claude lead Route/Android Auto và tích hợp map Android; ChatGPT review hiệu năng, GPS/network/Cam/HUD boundaries. 3D Vision vẫn thuộc Claude. Claim cụ thể khi thay đổi AdasService hoặc giao diện dùng chung. Xem TEAM_WORKFLOW.md.
