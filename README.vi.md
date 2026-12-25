<div align="center">

# Jboard

**Bàn phím nhanh và riêng tư cho tiếng Việt, tiếng Anh và tiếng Hàn.**
Giao diện kiểu iOS · lõi gõ viết bằng Rust · hoàn toàn offline · không quảng cáo, không theo dõi

[![Bản mới nhất](https://img.shields.io/github/v/release/duongtx1604/Jboard?sort=semver&label=t%E1%BA%A3i%20v%E1%BB%81)](https://github.com/duongtx1604/Jboard/releases/latest)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3ddc84)
![Offline](https://img.shields.io/badge/m%E1%BA%A1ng-kh%C3%B4ng-success)

[**⬇ Tải APK**](https://github.com/duongtx1604/Jboard/releases/latest) · [Trang web](https://jboard.kapydo.me/vi/) · [Báo cáo đo đạc](benchmarks/README.md) · [English](README.md)

<img src="docs/images/jboard-hero.png" alt="Jboard gõ tiếng Anh, tiếng Việt Telex và tiếng Hàn" width="100%">

</div>

---

## Vì sao chọn Jboard

- **Gõ tiếng Việt chuẩn nhất trong các bàn phím đã đo.** Đo trên Galaxy S20+, so với Gboard và Samsung Keyboard trên cùng máy ([báo cáo đầy đủ](benchmarks/README.md)):

  | Telex | Jboard | Gboard | Samsung |
  |---|---|---|---|
  | Số từ đúng khi gõ chuẩn | **100%** | 98,0% | 95,9% |
  | Số từ đúng khi gõ ẩu (chạm lệch) | **91,8%** | 83,7% | 79,6% |

  Gboard và Samsung tự đổi sai *ba* → *bà*; Samsung còn đổi *nay* → *này*. Jboard thì không.
- **3 ngôn ngữ trong 1 bàn phím.** Tiếng Việt (Telex, VNI), tiếng Anh và tiếng Hàn (2-beolsik, Cheonjiin), đổi bằng phím 🌐. Gõ chữ tiếng Anh khi đang ở chế độ tiếng Việt vẫn giữ nguyên (`yes`, `wifi`, `server`).
- **Riêng tư tuyệt đối.** Ứng dụng **không có quyền truy cập mạng**, nên chữ bạn gõ không bao giờ rời khỏi máy. Không học từ trong ô mật khẩu, không lưu mật khẩu được sao chép.
- **Nhẹ và nhanh.** RAM khi gõ khoảng 57 MB (Samsung khoảng 247 MB), APK 36 MB (Gboard 89 MB). Thời gian từ lúc chạm đến lúc chữ hiện (p90) là 7,2 ms, Samsung 14,5 ms.

## Tính năng

- **Gõ:**
  - tự sửa lỗi và học những gì bạn sửa, xoá một chạm để hoàn tác;
  - gợi ý từ và đoán từ tiếp theo;
  - từ điển cá nhân, tự học cách bạn chạm phím;
  - gõ vuốt (tuỳ chọn), kéo phím cách để di con trỏ.
- **Tiếng Việt:** Telex đầy đủ (`w→ư`, `dd→đ`, `ươ`, `gi/qu`), đặt dấu kiểu mới hoặc kiểu cũ, sửa từ bằng phím xoá.
- **Tiếng Hàn:** dokkaebibul, nguyên âm ghép, batchim, xoá từng jamo, gợi ý **Hán tự (Hanja)**, tự thêm dấu cách.
- **Gõ tắt (Text Replacement)** ở mọi ngôn ngữ (`ko` → *không*), nhập/xuất file.
- **Clipboard:** lịch sử và ghim mục; công cụ viết (soát lỗi, viết lại, tóm tắt) chạy ngay trên máy.
- **Giao diện:**
  - sáng/tối, kính mờ, Material You, 44 bộ màu (20 bộ có hình vẽ nét mảnh), ảnh nền, phông chữ riêng cho phím;
  - **4 nút góc trên thanh trên** tự chọn;
  - chế độ một tay, bàn phím nổi, chia đôi, sửa bố cục phím.
- **Chia sẻ & sao lưu:** chia sẻ toàn bộ cài đặt bằng một đường link; sao lưu và khôi phục bằng file do bạn giữ.

## Cài đặt

1. Tải **`Jboard-v*-arm64-release.apk`** ở trang [Releases](https://github.com/duongtx1604/Jboard/releases/latest) (Android 8.0 trở lên).
2. Mở file để cài, mở ứng dụng **Jboard**, bật bàn phím, rồi chọn Jboard làm bàn phím mặc định.
3. Tuỳ chọn: cho phép micro nếu muốn gõ bằng giọng nói.

Bản mới cài đè lên bản cũ, giữ nguyên cài đặt và từ đã học.

## Quyền riêng tư

- **Quyền ứng dụng:** chỉ có rung và micro (micro dùng cho gõ bằng giọng nói). **Không có quyền mạng.**
- **Dữ liệu học:** chỉ nằm trên máy. Chế độ **Ẩn danh** tắt hoàn toàn việc học.
- **Sao lưu:** là file JSON do bạn tự xuất.

## Dành cho lập trình viên

Xem [README tiếng Anh](README.md#for-developers). Công cụ đo bàn phím [`tools/imebench`](tools/imebench/README.md) có dòng lệnh, API Python và **MCP server** để các AI dùng được.

---

## Người làm

Mình là [Duong Truong](https://github.com/duongtx1604). Mình gõ tiếng Việt, Anh và Hàn, và Jboard là bàn phím mình làm cho cả ba. Các dự án khác:

- [Modern Ditto](https://ditto.kapydo.me/vi/) ([mã nguồn](https://github.com/duongtx1604/modern-ditto)): trình quản lý clipboard cho Windows. 10 hình vẽ nét mảnh của app này cũng là theme trong Jboard.
- [Kapydo](https://kapydo.me/vi): luyện nghe và chép chính tả tiếng Hàn.

## Giấy phép

[Apache 2.0](LICENSE), xem thêm [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Jboard là bản fork của [`qxmcu/ios-keyboard-android`](https://github.com/qxmcu/ios-keyboard-android).
