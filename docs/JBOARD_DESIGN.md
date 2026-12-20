# JBOARD — BẢN THIẾT KẾ KỸ THUẬT CUỐI CÙNG (FINAL DESIGN BLUEPRINT)

> [!IMPORTANT]
> Tài liệu này được biên soạn sau khi **đọc và kiểm chứng trực tiếp mã nguồn thực tế** của `qxmcu/ios-keyboard-android` (v1.6.3, Apache-2.0) và `bamboo-core` (v0.6.1, MIT), kết hợp đầy đủ mọi yêu cầu bạn đã chốt. Mục tiêu: **không bỏ sót edge case nào, không phải đập đi xây lại về sau**.

---

## 1. Quy hoạch hạ tầng & Lưu trữ trên Server T8 (Đẩy toàn bộ ra HDD)

Ổ SSD `/` của T8 hiện chỉ còn **14 GB trống (88% full)**, trong khi **`/mnt/hdd` còn 221 GB trống**. Toàn bộ mã nguồn, SDK, NDK và cache build sẽ đặt trên `/mnt/hdd`:

```text
/mnt/hdd/jboard-workspace/
├── Jboard/                     # Repo chính thức của Jboard (symlink → /home/jack/Documents/Jboard)
│   ├── app/                    # Android Kotlin IME (fork tinh gọn từ qxmcu, bỏ 220MB marketing/ & 73MB packs/)
│   └── rust/jboard-core/       # Rust Native Core crate → biên dịch ra libjboard_core.so (arm64-v8a)
├── android-sdk/                # ANDROID_HOME (cmdline-tools, platforms;android-35, build-tools;35.0.0, ndk)
├── gradle-home/                # GRADLE_USER_HOME (toàn bộ cache Gradle)
├── cargo-target/               # CARGO_TARGET_DIR (toàn bộ artifacts biên dịch Rust)
└── ref/ios-keyboard-android/   # Bản tham chiếu read-only (xóa sau khi hoàn tất Jboard)
```

- **Kỷ luật RAM T8 (7.55 GiB RAM):** Mọi lệnh nặng (`cargo ndk`, `./gradlew`) chạy qua `t8-run heavy 120 600 ...`, giới hạn `org.gradle.jvmargs=-Xmx2g`, `org.gradle.workers.max=2`, `kotlin.daemon.jvm.options=-Xmx1536m`.
- **Keystore ổn định:** Tạo 1 file `jboard-release.jks` lưu riêng tại `/home/jack/.secrets/jboard-release.jks` (không commit vào git) để mọi bản cập nhật APK sau này đều cài đè trực tiếp không mất dữ liệu/cài đặt.

---

## 2. Kiến trúc tổng thể: Kotlin Direct Canvas + Rust Native Core

```mermaid
flowchart TD
    subgraph UI["Kotlin Layer — Direct Canvas UI (<8.3ms @ 120Hz)"]
        Touch["onTouchEvent (x, y, time)"] --> View["JboardKeyboardView\n(iOS 17–18 Classic / Liquid Glass)"]
        View --> Audio["AudioHapticFeedback\n(SoundPool PCM + Taptic OneShot)"]
        Strip["SuggestionStripView\n(3 cột chuẩn iOS + Quick Paste/OTP Chip)"]
        Tools["Gboard Tools\n(ClipboardDrawer + VoiceDictation EN/VI/KO + Glide + NumberRow)"]
        IME["JboardInputMethodService\n(InputConnection, AutoCap, Space-Hug Punct, Trackpad)"]
    end

    subgraph Rust["Rust Native Core — libjboard_core.so (Zero GC, <0.2ms, arm64-v8a)"]
        JNI["jni_bridge.rs"]
        Spatial["spatial_model.rs\n2D Gaussian + Adaptive Offset (EMA) + Dynamic Hit-Target"]
        Vi["vi_telex.rs\nbamboo-core v0.6.1 DFA\n(w→ư, gi/qu, uô/ươ, EN passthrough, raw_buffer)"]
        Ko["ko_hangul.rs\n2-beolsik FSM\n(Dokkaebibul, 7 복모음, 11 겹받침, Jamo Backspace, koWordBuffer)"]
        En["en_decoder.rs\nNoisyChannel Stack-Alloc + Weighted Damerau-Levenshtein"]
        FST["lexicon_fst.rs\nBurntSushi/fst + memmap2 (<2MB RAM cho EN/VI/KO)"]
        TR["text_replacement.rs\nKhớp song song (raw, composed)\nSpace/Punct + 1-tap Undo + Option Instant Expand"]

        JNI --> Spatial
        JNI --> Vi
        JNI --> Ko
        JNI --> En
        JNI --> TR
        Spatial <--> FST
        Vi <--> FST
        Ko <--> FST
        En <--> FST
    end

    View <-->|JNI <0.1ms| JNI
    IME <-->|JNI <0.1ms| JNI
    IME <--> Strip
    IME <--> Tools
    IME <-->|BatchEdit / Composing| Host["Host Android App"]
```

### Tại sao tách ranh giới Kotlin vs Rust như trên?
- **Kotlin** chỉ xử lý giao diện Direct Canvas (`JboardKeyboardView`), cảm giác bấm (`AudioHapticFeedback`), Android `InputConnection`, Clipboard, Voice-to-Text và màn hình Settings.
- **Rust (`libjboard_core.so`)** gánh toàn bộ đường nóng (hot path) và cấu trúc dữ liệu lớn:
  - **Zero GC pause:** Thay thế `NoisyChannel.cost()` gốc (đang cấp phát mảng 2D `Array<DoubleArray>` + `Normalizer.normalize()` trên Java Heap hàng trăm lần mỗi phím) bằng stack buffer `[f64; 64]` không cấp phát Heap.
  - **Tiết kiệm ~30–50 MB RAM:** Thay thế 16 MB text thuần trong `assets/dictionaries/` (đang parse thành Java `Trie`/`HashMap`) bằng file nhị phân `.fst` nén chặt nạp qua **`memmap2` (`mmap`) zero-copy** $\rightarrow$ khởi động `<2ms`, tốn `<2 MB` RAM thực.
  - **Kích thước siêu gọn:** Biên dịch chỉ `arm64-v8a` với `opt-level = "z"`, `lto = true`, `codegen-units = 1`, `strip = true`, `panic = "unwind"` (để mọi hàm JNI bắt được panic bằng `catch_unwind`) $\rightarrow$ `libjboard_core.so` dự kiến **~400 KB – 1.1 MB**.

---

## 3. Đặc tả chi tiết từng Module trong Rust Core (`rust/jboard-core`)

### 3.1. `vi_telex.rs` — Bộ gõ Tiếng Việt Telex chuẩn iOS (dùng `bamboo-core` v0.6.1)
Dùng trực tiếp crate `bamboo-core = { version = "0.6.1", default-features = false }` (MIT, `<1 µs / keystroke`, DFA cache biên dịch sẵn):

- **Cấu hình mặc định chuẩn iOS Telex:**
  - `InputMethod::telex()`
  - `w2u_mode(W2uMode::Everywhere)` $\rightarrow$ gõ `w` đứng một mình thành `ư`, `W` $\rightarrow$ `Ư`, `ww` $\rightarrow$ `w`.
  - `free_tone_marking(true)` $\rightarrow$ bỏ dấu tự do ở cuối từ (`tiengs` $\rightarrow$ `tiếng`, `duocw` $\rightarrow$ `được`).
  - `auto_correct(true)` + `extended_onsets(false)` $\rightarrow$ tự kiểm tra luật âm tiết CVC tiếng Việt; các từ tiếng Anh như `yes`, `word`, `just`, `ferry`, `browser`, `server`, `focus`, `wifi` tự động hoàn tác về raw ASCII.
  - **CẢNH BÁO QUAN TRỌNG VỀ TÊN FLAG ĐẶT DẤU (đã kiểm chứng trong `bamboo-core/src/config.rs`):**
    - Trong `bamboo-core`: `ToneStyle::Traditional` cho ra **`hoà`, `khoẻ`, `thuỷ`** (kiểu mới chuẩn iOS/Bộ GD!).
    - Còn `ToneStyle::Modern` cho ra **`hòa`, `khỏe`, `thủy`** (kiểu cũ/cổ điển!).
    - Do đó trong Jboard:
      - Setting **"Kiểu đặt dấu mới chuẩn iOS (`hoà`, `thuỷ`)"** (Mặc định `true`) $\rightarrow$ map tới `ToneStyle::Traditional`.
      - Setting **"Kiểu đặt dấu cũ (`hòa`, `thủy`)"** (`false`) $\rightarrow$ map tới `ToneStyle::Modern`.
- **Các hàm nghiệp vụ cung cấp:**
  - `vi_push_char(c)` $\rightarrow$ cập nhật `raw_buffer` + `bamboo.process_key(c, Mode::Vietnamese)` $\rightarrow$ trả về `(composed_text, raw_text, is_valid_vn)`.
  - `vi_backspace()` $\rightarrow$ gọi `bamboo.remove_last_output_char()` (xóa ký tự cuối nhưng **giữ dấu** trên phần còn lại, vd `tiếng` $\rightarrow$ `tiến`) và đồng bộ `raw_buffer`.
  - `vi_rebuild_from_text(word)` $\rightarrow$ gọi `bamboo.rebuild_from_text(word)` khi người dùng nhấn Backspace xóa dấu cách để mở lại từ tiếng Việt trước con trỏ và sửa dấu tiếp!
  - `vi_reset()` $\rightarrow$ gọi `bamboo.clear()` + xóa `raw_buffer`.

### 3.2. `ko_hangul.rs` — Bộ gõ Tiếng Hàn 2-beolsik chuẩn iOS
FSM zero-allocation đầy đủ mọi quy tắc 2-beolsik (두벌식):
- **Bảng Unicode:** 19 초성 (`ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ`), 21 중성, 28 종성, 7 복모음 (`ㅘㅙㅚㅝㅞㅟㅢ`), 11 겹받침 (`ㄳㄵㄶㄺㄻㄼㄽㄾㄿㅀㅄ`).
- **Dokkaebibul (도깨비불):** `시`+`ㄹ`=`실`, thêm `ㅏ` $\rightarrow$ commit `시`, composing `라`; tách 겹받침 `닭`+`ㅏ` $\rightarrow$ commit `달`, composing `가`.
- **Backspace từng nét (Jamo-level):** `닭` $\rightarrow$ `달` $\rightarrow$ `다` $\rightarrow$ `ㄷ` $\rightarrow$ rỗng (ưu tiên tách 겹받침 $\rightarrow$ xóa 종성 $\rightarrow$ tách 복모음 $\rightarrow$ xóa 중성 $\rightarrow$ xóa 초성).
- **Sửa lỗ hổng thiếu từ hoàn chỉnh của bản gốc:** Duy trì `committed_word_prefix: String` (tích lũy các âm tiết đã commit kể từ dấu cách gần nhất, ví dụ `안` + composing `녕` $\rightarrow$ `full_word = "안녕"`). Khi nhấn Space/dấu câu, gửi trọn vẹn `full_word` qua **`TextReplacementManager`** và cập nhật gợi ý từ Tiếng Hàn trên `SuggestionStripView`!

### 3.3. `spatial_model.rs` — Thuật toán Độ chính xác chuẩn iOS
1. **2D Gaussian bất đối xứng cho từng phím $K_i$:**
   $$d_M^2(\mathbf{x}, K_i) = \frac{(x - (\mu_{x,i} + \delta_{x,i}))^2}{\sigma_{x,i}^2} + \frac{(y - (\mu_{y,i} + \delta_{y,i}))^2}{\sigma_{y,i}^2}$$
   - Khởi tạo mặc định: $\sigma_x = 0.48 \cdot W_{\text{key}}$, $\sigma_y = 0.56 \cdot H_{\text{key}}$ (độ lệch dọc ngón cái lớn hơn độ lệch ngang).
2. **Adaptive Touch Offset Learning (EMA cá nhân hóa):**
   - Mỗi khi người dùng commit một từ hợp lệ (không bị sửa lại), với từng cặp `(touch_x, touch_y, key_center)`:
     $$\delta_{x,i} \leftarrow \text{clamp}\big((1 - \alpha)\delta_{x,i} + \alpha (x - \mu_{x,i}),\; -0.15 W,\; +0.15 W\big)$$
     $$\delta_{y,i} \leftarrow \text{clamp}\big((1 - \alpha)\delta_{y,i} + \alpha (y - \mu_{y,i}),\; -0.15 H,\; +0.15 H\big)$$
     với $\alpha = 0.05$. Lưu bảng offset vào file JSON nhỏ trong app data (có nút "Reset học vị trí ngón tay" trong Settings).
3. **Dynamic Hit-Target Resizing (Bayesian Posterior):**
   - Khi đang gõ từ có tiền tố `prefix` ($\ge 1$ ký tự), chỉ xét phím chạm chính $K_0$ và các phím chữ lân cận trong bán kính $1.1 \cdot W_{\text{key}}$:
     $$\text{Score}(K_i) = -\frac{1}{2} d_M^2(\mathbf{x}, K_i) + \lambda \cdot \ln P(K_i \mid \text{prefix})$$
   - Điều kiện an toàn chống nắn nhầm: chỉ đổi từ $K_0$ sang $K_1$ khi điểm chạm nằm gần vùng biên ($|x - \mu_{x,0}| > 0.28 W_{\text{key}}$ hoặc $|y - \mu_{y,0}| > 0.30 H_{\text{key}}$) **VÀ** $P(K_1 \mid \text{prefix}) \ge 4 \times P(K_0 \mid \text{prefix})$.
   - Trả về phím trúng đích trong **`< 50 µs`**.

### 3.4. `lexicon_fst.rs` & `en_decoder.rs` — Từ điển `mmap` FST & Noisy Channel Zero-Alloc
- **Công cụ build từ điển offline (`tools/build_fst` — Rust CLI):**
  - Biên dịch trước danh sách từ + tần suất cho 3 ngôn ngữ thành 3 file nhị phân trong `app/src/main/assets/fst/`:
    - `en.fst` (~800 KB, từ `en_words.txt` + `en_proper.txt`)
    - `vi.fst` (~350 KB, ~60,000 âm tiết & từ ghép tiếng Việt phổ biến + tần suất)
    - `ko.fst` (~600 KB, ~50,000 eojeol/từ vựng tiếng Hàn phổ biến + tần suất)
  - Nạp bằng `memmap2` (mmap trực tiếp không copy lên Java Heap).
- **Weighted Damerau-Levenshtein (Stack-allocated):**
  - Dùng mảng cố định trên stack `[f64; 64]` (từ dài tối đa 63 ký tự), không cấp phát bất kỳ object nào trên Heap.
  - Kết hợp khoảng cách 2D Gaussian thật từ `spatial_model.rs` + tần suất `en.fst` + `UserDictionaryDb` để xếp hạng ứng viên Tiếng Anh (Tiếng Việt chỉ dùng `vi.fst` để gợi ý trên thanh trên cùng, **không tự ép sửa khi nhấn Space** theo đúng quyết định đã chốt).

### 3.5. `text_replacement.rs` — Gõ phím tắt tự động chuyển & JSON Schema
- **Cấu trúc mỗi quy tắc phím tắt:**
  ```json
  {
    "version": 1,
    "globalInstantExpand": false,
    "shortcuts": [
      { "key": "omw", "phrase": "On my way!", "instant": false },
      { "key": "wfh", "phrase": "Work from home", "instant": false },
      { "key": ";mail", "phrase": "jack@example.com", "instant": true },
      { "key": "dc", "phrase": "123 Đường ABC\nQuận 1, TP.HCM", "instant": false },
      { "key": "ㅇㅇ", "phrase": "응응 알겠어!", "instant": false }
    ],
    "personalWords": [
      { "word": "Kapydo", "lang": "en", "freq": 255 },
      { "word": "Jboard", "lang": "vi", "freq": 255 }
    ]
  }
  ```
- **Thuật toán khớp ưu tiên (hoạt động đồng nhất EN / VI / KO):**
  1. Nhận cặp `(raw_input, composed_input)`.
  2. Tra `raw_input.lowercase()` trước $\rightarrow$ nếu không có thì tra `composed_input.lowercase()`. *(Đảm bảo gõ `wfh` khi đang bật Tiếng Việt Telex vẫn khớp `wfh` dù Telex tạm biến `w` thành `ư`!).*
  3. **Chế độ mặc định (iOS):** Hiện cụm từ thay thế ở ô giữa `SuggestionStripView`; khi nhấn `Space`, `Enter` hoặc dấu câu `.,!?;:`, lập tức thay thế và lưu vào `AutocorrectUndoManager` để **nhấn Backspace 1 lần là Undo về phím tắt gốc**.
  4. **Chế độ "Bung tức thì" (`globalInstantExpand || entry.instant`):** Kiểm tra ngay sau mỗi ký tự nhập vào; vừa khớp là bung ngay lập tức (vẫn lưu Undo để Backspace 1 lần hoàn tác!).

### 3.6. Đặc tả JNI Bridge (`JboardCore.kt` $\leftrightarrow$ `jni_bridge.rs`)
```kotlin
object JboardCore {
    init { System.loadLibrary("jboard_core") }

    // Lifecycle & FST mmap (truyền file descriptor + offset + length từ AssetFileDescriptor)
    external fun nativeInit(enFd: Int, enOff: Long, enLen: Long,
                            viFd: Int, viOff: Long, viLen: Long,
                            koFd: Int, koOff: Long, koLen: Long,
                            stateDir: String): Long

    // Spatial & Dynamic Hit-Target
    external fun nativeUpdateKeyGrid(handle: Long, langCode: Int, chars: CharArray, cx: FloatArray, cy: FloatArray, kw: Float, kh: Float)
    external fun nativeResolveTouch(handle: Long, langCode: Int, prefix: String, x: Float, y: Float, dynamicEnabled: Boolean): Char
    external fun nativeRecordAcceptedTouches(handle: Long, langCode: Int, chars: CharArray, tx: FloatArray, ty: FloatArray)

    // Vietnamese Telex (bamboo-core)
    external fun nativeViConfig(handle: Long, modernIosTone: Boolean, wToU: Boolean, enPassthrough: Boolean)
    external fun nativeViPush(handle: Long, ch: Char): Array<String>        // [composed, raw]
    external fun nativeViBackspace(handle: Long): Array<String>             // [composed, raw]
    external fun nativeViRebuild(handle: Long, existingWord: String): Array<String>
    external fun nativeViReset(handle: Long)

    // Korean 2-beolsik Hangul
    external fun nativeKoPush(handle: Long, ch: Char): Array<String>        // [committedDelta, composing, fullWord]
    external fun nativeKoBackspace(handle: Long): Array<String>             // [composing, fullWord, handledFlag]
    external fun nativeKoFlush(handle: Long): Array<String>                 // [flushedTail, fullWord]
    external fun nativeKoReset(handle: Long)

    // FST Suggestions & Text Replacement
    external fun nativeSuggest(handle: Long, langCode: Int, prefix: String, limit: Int): Array<String>
    external fun nativeSyncShortcuts(handle: Long, json: String)
    external fun nativeMatchShortcut(handle: Long, raw: String, composed: String, triggerIsBoundary: Boolean): String?
}
```

---

## 4. Bản đồ chỉnh sửa chi tiết trên mã nguồn Kotlin (`qxmcu/ios-keyboard-android`)

| Nhóm | File | Hành động | Chi tiết kỹ thuật (đã kiểm chứng trên code thật) |
| :--- | :--- | :---: | :--- |
| **Branding & Quyền** | `app/build.gradle.kts` | `[MODIFY]` | `applicationId = "com.jboard.keyboard"`, `abiFilters += "arm64-v8a"`, gắn task build `cargo-ndk` (hoặc script build), ký bằng `jboard-release.jks`. |
| **Quyền 100% Offline** | `app/src/main/AndroidManifest.xml` | `[MODIFY]` | **Xóa 5 quyền thừa:** `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `REQUEST_DELETE_PACKAGES`. **Chỉ giữ `VIBRATE` + `RECORD_AUDIO`**. Đổi tên app thành `Jboard`. |
| **Core Bridge** | `.../core/JboardCore.kt` | `[NEW]` | Wrapper Kotlin gọi `libjboard_core.so`, quản lý lifecycle `nativeInit` và `AssetFileDescriptor` cho `en.fst`/`vi.fst`/`ko.fst`. |
| **Ngôn ngữ & Layout** | `.../layout/LanguageLayout.kt` & `KeyboardLayoutFactory.kt` | `[MODIFY]` | Thêm `VIETNAMESE("Tiếng Việt (Telex)", "vi_VN")` dùng QWERTY iOS + đầy đủ long-press dấu tiếng Việt. |
| **Cài đặt mặc định** | `.../settings/KeyboardPreferences.kt` | `[MODIFY]` | Mặc định: `enabledLanguages = [QWERTY, VIETNAMESE, KOREAN]`, giao diện mặc định **iOS 17–18 Classic** (auto Light/Dark), `translationEnabled = false`, `writingToolsEnabled = false`, `clipboardExpiryMinutes = 60`, thêm flags `viModernIosTone = true`, `dynamicHitTarget = true`, `adaptiveTouchOffset = true`, `globalInstantExpand = false`. |
| **IME Pipeline** | `.../service/JboardInputMethodService.kt` | `[MODIFY]` | 1) Tích hợp `VIETNAMESE` & `KOREAN` qua `JboardCore` (dùng `setComposingText` ổn định cho cả Zalo/Messenger/Chrome/Termux).<br>2) **Vá bug gốc ở `composeEnd()`:** cả `VIETNAMESE` và `KOREAN` đều đi qua `TextReplacementManager` (trước khi commit) + ghi `AutocorrectUndoManager` để 1-tap Backspace Undo.<br>3) Hỗ trợ `reopenWordOrPredict()` gọi `nativeViRebuild` khi xóa Space quay lại từ tiếng Việt.<br>4) Ở chế độ `VIETNAMESE`: hiện gợi ý từ `vi.fst` + `UserDictionaryDb` + Text Replacement, **không tự ép autocorrect khi nhấn Space**. |
| **Touch & Hit-Target** | `.../view/JboardKeyboardView.kt` | `[MODIFY]` | Gửi lưới tọa độ tâm phím xuống `JboardCore.nativeUpdateKeyGrid` sau mỗi `measure()`; gọi `nativeResolveTouch` trong `findKeyAt` khi đang gõ chữ cái. |
| **Text Replacement & Dict** | `.../dictionary/TextReplacementManager.kt` & Settings UI | `[MODIFY]` | Nâng cấp lưu `instant: Boolean`, `globalInstantExpand`, đồng bộ sang Rust (`nativeSyncShortcuts`), thêm **Import/Export JSON** (SAF — không cần quyền Storage) cho cả Text Replacement & `UserDictionaryDb`. |
| **Clipboard (Vá bảo mật)** | `.../clipboard/ClipboardManagerHelper.kt` & `ClipboardDrawerView.kt` | `[MODIFY]` | **Vá lỗ hổng gốc:** kiểm tra `description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true` (API 33+) để **không bao giờ lưu mật khẩu** từ Password Manager; giữ Quick Paste/OTP chip 2 phút trên `SuggestionStripView`; thêm nút tạo/sửa clip ghim thủ công. |
| **Voice-to-Text** | `.../dictation/VoiceDictationEngine.kt` & `JboardInputMethodService.kt` | `[MODIFY]` | Map tự động `QWERTY -> en-US`, `VIETNAMESE -> vi-VN`, `KOREAN -> ko-KR` khi chạm nút Mic; ưu tiên System `SpeechRecognizer` (chạy hoàn hảo không cần Jboard có quyền `INTERNET`). |
| **Ẩn tính năng online** | `.../view/ToolsBar.kt` & `.../settings/ui/*` | `[MODIFY]` | Ẩn hoàn toàn nút/mục cài đặt AI Writing Tools, Online Translate, và In-App Updater. |

---

## 5. Ma trận kiểm thử & Tiêu chí nghiệm thu (Acceptance Criteria)

### 5.1. Rust Unit Tests (`cargo test` — `< 2 giây`)
- **80+ test cases Tiếng Việt Telex:**
  - `w` $\rightarrow$ `ư`, `W` $\rightarrow$ `Ư`, `ww` $\rightarrow$ `w`, `aw` $\rightarrow$ `ă`, `ow` $\rightarrow$ `ơ`, `dd` $\rightarrow$ `đ`, `ddd` $\rightarrow$ `dd`.
  - Edge cases `gi`/`qu`: `gias` $\rightarrow$ `giá`, `gif` $\rightarrow$ `gì`, `quaf` $\rightarrow$ `quà`, `quys` $\rightarrow$ `quý`.
  - Edge cases `uô`/`ươ`: `duocw` $\rightarrow$ `được`, `huouw` $\rightarrow$ `hươu`, `luuw` $\rightarrow$ `lưu`, `nguoiwf` $\rightarrow$ `người`, `tieengs` $\rightarrow$ `tiếng`.
  - Kiểu đặt dấu: `hoas` $\rightarrow$ `hoá` (mới chuẩn iOS) vs `hóa` (cũ); `thuyr` $\rightarrow$ `thuỷ` vs `thủy`.
  - Smart EN passthrough: `yes`, `word`, `browser`, `server`, `focus`, `wifi`, `just`, `ferry` giữ nguyên tiếng Anh.
  - Backspace & Rebuild: `tiếng` + Backspace $\rightarrow$ `tiến`; `rebuild("tieng")` + `s` $\rightarrow$ `tiếng`.
- **40+ test cases Tiếng Hàn 2-beolsik:**
  - `ㅎㅏㄴㄱㅡㄹ` $\rightarrow$ `한글`, `ㅗㅏ` $\rightarrow$ `ㅘ`, `ㄷㅏㄹㄱ` $\rightarrow$ `닭`.
  - Dokkaebibul: `ㅅㅣㄹㅏ` $\rightarrow$ `시라`, `ㄷㅏㄹㄱㅏ` $\rightarrow$ `달가`.
  - Shift căng: `ㄲ`, `ㄸ`, `ㅃ`, `ㅆ`, `ㅉ`, `ㅒ`, `ㅖ`.
  - Backspace từng jamo: `닭` $\rightarrow$ `달` $\rightarrow$ `다` $\rightarrow$ `ㄷ`.
  - `fullWord` tích lũy đa âm tiết (`안녕`) cho Text Replacement.
- **Spatial & Dynamic Hit-Target:** Nắn đúng phím biên khi xác suất cao $\ge 4\times$, không nắn sai khi bấm rõ tâm phím; EMA offset hội tụ trong biên $\pm 15\%$.
- **Text Replacement & FST:** Khớp `wfh` ngay cả khi Telex ra `ưfh`; chế độ Space/Punct + Instant Expand; tốc độ lookup FST `< 0.2 ms`.

### 5.2. Kiểm định APK & Build trên T8 (qua `t8-run`)
- `libjboard_core.so` (`arm64-v8a`): mục tiêu **`< 1.5 MB`**.
- `aapt2 dump permissions app-release.apk`: xác nhận **0 quyền mạng**, chỉ có `VIBRATE` và `RECORD_AUDIO`.
- Chạy `./gradlew testDebugUnitTest` pass 100%.

### 5.3. Kiểm thử thực chiến trên điện thoại Android
- Giao diện mặc định **iOS 17–18 Classic** (Light/Dark tự động), đổi thử sang **Liquid Glass** mượt mà.
- Chuyển vòng tròn 3 ngôn ngữ **Anh $\leftrightarrow$ Việt $\leftrightarrow$ Hàn** bằng nút Quả địa cầu.
- Gõ nhanh đoạn hỗn hợp Anh – Việt – Hàn trên Zalo / Telegram / Chrome / Termux (không mất gạch chân, không nhảy con trỏ).
- Test Text Replacement: gõ `wfh` + Space $\rightarrow$ bung `Work from home` $\rightarrow$ nhấn Backspace $\rightarrow$ Undo về `wfh`; bật "Bung tức thì" cho `;mail` $\rightarrow$ gõ xong là bung ngay; Export/Import JSON thành công.
- Test Clipboard: copy OTP $\rightarrow$ thấy Quick Paste chip 2 phút; copy mật khẩu đánh dấu sensitive $\rightarrow$ **không lưu vào lịch sử**; ghim/xóa hoạt động chuẩn.
- Test Voice-to-Text bằng cả 3 thứ tiếng Anh, Việt, Hàn khi Jboard không có quyền Internet.

---

## 6. Kết quả Build & Kiểm thử thực tế trên Samsung S20+ (2026-12-18)

- **Rust Native Core (`rust/jboard-core`):** `114/114` unit tests PASS (`0.02s`), `libjboard_core.so` (`arm64-v8a`, release) = **`640 KB`** (chỉ link `libc.so`, `libm.so`, `libdl.so`).
- **Binary FST Assets (`app/src/main/assets/fst/`):** `en.fst` (`1.1 MB`), `vi.fst` (`6.4 KB`), `ko.fst` (`5.0 KB`), tổng `1.2 MB` nạp `mmap` zero-copy.
- **Android Jboard Unit & Integration Tests:** Toàn bộ 5 suite PASS (`JboardPrivacyDefaultsTest` 5/5, `JboardCoreContractTest` 6/6, `JboardToolsTest` 6/6, `DynamicHitTargetViewTest` 11/11, `JboardImeIntegrationTest` 8/8).
- **Offline Privacy Audit (`aapt2 dump permissions` & S20+ `dumpsys package`):** **0 quyền mạng** (`INTERNET` & `ACCESS_NETWORK_STATE` bị loại bỏ tuyệt đối kể cả từ thư viện phụ thuộc bằng `tools:node="remove"`), chỉ yêu cầu đúng **`VIBRATE`** và **`RECORD_AUDIO`**.
- **Samsung S20+ (`SM-G986N`, Android 13, USB ADB `~/bin/s20-adb`):** Cài đặt thành công `app-debug.apk`, cấp `RECORD_AUDIO`, kích hoạt IME, xác minh trực tiếp qua ảnh chụp màn hình và `logcat` (**0 crash / 0 lỗi JNI**): giao diện iOS Dark sắc nét, gõ Tiếng Việt Telex (`w -> ư`, `dduocwj -> được`, gợi ý `vi.fst` 3 cột), chuyển mượt sang Tiếng Hàn 2-beolsik (`ㅎㅏㄴ -> 한`).
