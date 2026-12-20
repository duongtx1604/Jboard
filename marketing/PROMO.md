# Jboard: ready-to-post copy

Use these as they are, or trim them. Every number comes from the published benchmark
(`benchmarks/`, Galaxy S20+, 2026-12-20). Keep the "measured on one phone" caveat in longer posts.

- **Links:** download https://github.com/duongtx1604/Jboard/releases/latest · repo https://github.com/duongtx1604/Jboard · report: the HTML attached to https://github.com/duongtx1604/Jboard/releases/tag/jboard-v2.3.2 (also `benchmarks/index.html`)
- **Website:** `site/` is ready (bilingual, `?lang=vi`) but not online yet: the GitHub Pages URL inherits the account's `kapydo.me` domain. Add the website link once it has its own domain.
- **Images:** `docs/images/jboard-hero.png` (3 languages), plus `jboard-vi.png`, `jboard-en.png` and `jboard-ko.png`

---

## Tagline
- **EN:** *The private keyboard for English, Vietnamese & Korean. 100% offline.*
- **VI:** *Bàn phím riêng tư cho tiếng Việt, Anh & Hàn. Hoàn toàn offline.*

## Short (status / tweet)

**VI**
> Jboard: bàn phím Android gõ tiếng Việt chuẩn nhất trong các bàn phím mình đã đo. Telex đúng 100% khi gõ chuẩn, 91,8% khi gõ ẩu (Gboard 83,7%, Samsung 79,6%). Không cần mạng, miễn phí, không quảng cáo. 👉 https://github.com/duongtx1604/Jboard/releases/latest

**EN**
> Jboard: a free, 100% offline Android keyboard for English, Vietnamese & Korean. No internet permission at all, iOS-inspired look, Rust engine, ~57 MB RAM. 👉 https://github.com/duongtx1604/Jboard

## Medium (Facebook groups / Zalo / forum)

**VI**
> **Chia sẻ bàn phím Jboard: gõ tiếng Việt chuẩn và riêng tư 🇻🇳⌨️**
>
> Mình làm Jboard vì muốn có một bàn phím gõ Telex thật chuẩn mà không gửi chữ mình gõ đi đâu cả.
>
> ✅ **Telex chuẩn:** w→ư, dd→đ, ươ, gi/qu, đặt dấu kiểu mới hoặc kiểu cũ, gõ chữ tiếng Anh vẫn giữ nguyên.
> ✅ **3 ngôn ngữ trong 1:** tiếng Việt, tiếng Anh, tiếng Hàn (có cả Hán tự).
> ✅ **Không có quyền truy cập mạng:** chữ bạn gõ không bao giờ rời khỏi máy.
> ✅ **Nhẹ:** khoảng 57 MB RAM khi gõ, APK 36 MB.
> ✅ Gõ tắt, clipboard, giao diện kiểu iOS, chế độ một tay, bàn phím nổi, nhiều theme.
>
> 📊 **Đo thật trên Galaxy S20+**, cùng câu, cùng cách chạm: Telex gõ ẩu vẫn đúng **91,8%** số từ (Gboard 83,7%, Samsung 79,6%). Báo cáo công khai: https://github.com/duongtx1604/Jboard/releases/tag/jboard-v2.3.2
>
> Tải miễn phí (Android 8+): https://github.com/duongtx1604/Jboard/releases/latest
> Mã nguồn mở, góp ý cứ để lại bình luận nhé!

**EN**
> **Jboard: a private keyboard for English, Vietnamese & Korean**
>
> - 100% offline: the app has **no internet permission**.
> - Vietnamese Telex/VNI, Korean 2-beolsik/Cheonjiin with Hanja, and English, all in one keyboard.
> - Measured on a Galaxy S20+: 55/58 common typos fixed (Samsung 49), 20/20 rare words left alone, touch → letter p90 of 7.2 ms (Samsung 14.5 ms), ~57 MB RAM.
> - Text replacement, clipboard, themes, one-handed and floating modes, iOS-inspired look.
>
> Free and open source (Apache-2.0): https://github.com/duongtx1604/Jboard

## Reddit (r/androidapps · r/Android "self-promo Saturday" · r/vietnam)

**Title:** *I made Jboard, a 100% offline keyboard for English, Vietnamese & Korean (open source, with a public benchmark vs Gboard/Samsung)*

> Most keyboards want network access. Jboard has **no internet permission at all**, so nothing you type can leave the phone.
>
> **What it is**
> - Android 8+, an iOS-inspired look, and a Rust typing engine with memory-mapped dictionaries.
> - English, Vietnamese (Telex/VNI) and Korean (2-beolsik/Cheonjiin, Hanja suggestions).
> - Autocorrect with 1-tap undo, predictions, text replacement, clipboard, themes, one-handed and floating modes.
>
> **I measured it instead of guessing.** I built a small open-source tool (imebench) that drives any keyboard over ADB and records latency, accuracy, autocorrect, frames, CPU/RAM and device temperature. On a Galaxy S20+:
> - Vietnamese, sloppy taps: 91.8% words right (Gboard 83.7%, Samsung 79.6%).
> - English vs Samsung: 55/58 typos fixed vs 49; p90 touch→letter 7.2 ms vs 14.5 ms; ~57 MB RAM vs ~250 MB.
>
> One phone and injected touches, so treat the numbers as relative. The full report and raw data are public.
> Download: https://github.com/duongtx1604/Jboard/releases/latest · Report: https://github.com/duongtx1604/Jboard/releases/tag/jboard-v2.3.2

## What not to say
- **No Apple branding:** don't call it "the iOS keyboard" or use Apple logos. Say "iOS-inspired". Jboard is independent (see `DISCLAIMER.md`).
- **No "best keyboard" claim without the condition:** say "most accurate Vietnamese in our tests on a Galaxy S20+".
- **Gboard's English accuracy wasn't measured** (it was set to VI+KO only on the test phone). Don't compare English accuracy with Gboard.
