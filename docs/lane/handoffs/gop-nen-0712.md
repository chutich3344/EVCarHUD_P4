# Bàn giao: gộp nền LANE + khung quy trình chung (07/12/2026)
AI đang giữ: Claude · Nhánh: `claude/project-thread-fed3lw` → `lane/integration` · Anh Kevin chọn “Dựng khung + gộp nền”.

## 1. Đã làm
- Nền = `claude/project-thread-nem7md` (bản build lan-0.1.219), đã chứa: lane/integration V160 + `chatgpt/lane-core` tới 1999773 (05/12) + #26 (78p874, đèn giàn nhiều bóng) + #28 Android Auto + #32 VietMap widget + #34 bản đồ 3D.
- Gộp thêm #24 CORE 2D (`claude/lane-core2d-v160`). Xung đột AdasService: giữ VehDet của CORE 2D (Fusion), điều kiện vẽ cảnh dùng `showing` (ĐT hoặc màn xe); đổi cam xoá cả vết đèn (`tlTrack`) lẫn Fusion; YOLO toàn khung chạy mọi nguồn cam. Changelog giữ cả hai mục.
- Khung quy trình: AGENTS.md chung 3 AI, CLAUDE.md trỏ AGENTS.md, .gemini/ (hướng dẫn review), docs/QUY_TRINH.md, mẫu bàn giao, mẫu Issue “Phản hồi test”/“Việc mới”, workflow “Đọc log”, ghi chú phát hành tự động + .aab trong bản unified.

## 2. Đang dở / không gộp
- #25 70mai low latency (camera = phần ChatGPT, nhánh ChatGPT đã có engine V166/V167): KHÔNG gộp, đề nghị ChatGPT xem và lấy phần cần.
- #6 / gkxbgj (3D cũ): không gộp; 2 commit đã có tương đương trong nền.

## 3. Bước tiếp theo
1. CI build PR này xanh → ChatGPT review (AdasService chỗ VehDet/Fusion, workflow android-adas) → anh merge.
2. Sau merge: đóng #24, #28, #32, #34 (đã nằm trong lane/integration); ChatGPT làm tiếp trên lane/integration thay vì chatgpt/lane-core.
3. Đưa AGENTS.md + mẫu Issue + workflow Đọc log sang `main` (mẫu Issue và workflow chạy tay chỉ hiện từ nhánh mặc định).

## 4. Cách build / test
- CI `Build app Lan` chạy trên PR. Chưa biên dịch cục bộ. Test xe: so với 0.1.219 thêm CORE 2D (xe trước ổn định hơn, nhắc khoảng cách luật).

## 5. Rủi ro
- AdasService là file chung; phần CORE 2D chưa từng chạy cùng Android Auto/VML. Quay lui: revert merge commit CORE 2D.
