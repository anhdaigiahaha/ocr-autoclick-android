# AutoClick OCR (Android)

Ứng dụng Android kết hợp **AutoClick (Accessibility Service)**, **PaddleOCR chạy offline trên thiết bị (ONNX Runtime)** và **Tìm hình ảnh mẫu (OpenCV)**.

## Tính năng chính
- **Click theo tọa độ & kịch bản (macro nhiều bước):** Click, nhấn giữ, vuốt, tạm nghỉ, Back/Home, kéo-thả sắp xếp bước, lặp theo số vòng hoặc lặp vô hạn, lệch ngẫu nhiên (`randomOffsetPx`) và xử lý khi thất bại (`CONTINUE`, `STOP`, `SKIP_NEXT`, `JUMP_TO`).
- **OCR tiếng Việt offline (PaddleOCR ONNX Runtime):**
  - Tích hợp sẵn trong `app/src/main/assets/models/`:
    - `det.onnx` (`PP-OCRv5_mobile_det_infer.onnx`, 4.6 MB)
    - `rec_vi.onnx` (`PP-OCRv6-small-rec-vi`, 21 MB, hỗ trợ đầy đủ 100% chữ cái tiếng Việt có dấu + EN/ZH/JA)
    - `dict_vi.txt` (18,796 ký tự)
  - Chế độ so khớp thông minh (`FUZZY_NO_DIACRITICS`): bỏ dấu & khoảng trắng để khắc phục tình trạng model từ đơn bỏ dấu cách trên câu dài, hỗ trợ toán tử `|` (ví dụ: `Bỏ qua|Đóng|Skip`) và `REGEX`.
  - Hỗ trợ **nhập model ONNX tùy chỉnh** (`det.onnx`, `rec.onnx`, `dict.txt`) ngay trong tab **Nhật ký & Cài đặt**.
- **Tìm hình ảnh mẫu (OpenCV `TM_CCOEFF_NORMED`):** Cắt ảnh mẫu trực tiếp trên màn hình qua thanh công cụ nổi, hỗ trợ vùng quét ROI và tìm đa tỉ lệ (`0.8x–1.2x`).
- **Chụp màn hình kép:** Ưu tiên `MediaProjection` tốc độ cao (Android 8–15), tự động fallback sang `AccessibilityService.takeScreenshot()` (Android 11+).
- **Thanh công cụ nổi (Floating Overlay):** Chạy/Tạm dừng/Dừng, quét OCR trực tiếp (chạm khung chữ để thêm ngay `OCR_CLICK`), chọn tọa độ bằng tâm ngắm, cắt ảnh mẫu nhanh.
- **Dừng khẩn cấp:** Nhấn nút **Giảm âm lượng** để dừng kịch bản tức thì.
- **Nhập/Xuất JSON:** Chia sẻ và sao lưu kịch bản dễ dàng.

## Cách build APK
```bash
cd OcrAutoClick
gradle testDebugUnitTest assembleDebug
```
File APK đầu ra: `app/build/outputs/apk/debug/app-debug.apk`.
