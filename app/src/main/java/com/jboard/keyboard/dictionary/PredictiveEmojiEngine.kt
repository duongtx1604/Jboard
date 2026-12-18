package com.jboard.keyboard.dictionary

/**
 * High-speed, 100% offline inverted index for predictive emoji suggestions in iOS QuickType.
 * Supports English, Vietnamese (words & multi-word phrases), and Korean (Hangul words & stems).
 * When the user types an associative word (e.g. "fire", "cà phê", "사랑"),
 * matching emojis are suggested directly in the predictive bar.
 */
object PredictiveEmojiEngine {

    private val englishEmojiMap: Map<String, List<String>> = mapOf(
        // Emotions & Faces
        "happy" to listOf("😊", "😄", "😁"),
        "smile" to listOf("🙂", "😊", "😀"),
        "love" to listOf("❤️", "😍", "🥰", "💕"),
        "heart" to listOf("❤️", "💖", "💓"),
        "sad" to listOf("😢", "😭", "😞"),
        "cry" to listOf("😭", "😢"),
        "laugh" to listOf("😂", "🤣", "😆"),
        "lol" to listOf("😂", "🤣"),
        "haha" to listOf("😂", "😄"),
        "cool" to listOf("😎", "🤙"),
        "fire" to listOf("🔥"),
        "lit" to listOf("🔥"),
        "kiss" to listOf("😘", "💋"),
        "angry" to listOf("😡", "🤬", "😠"),
        "mad" to listOf("😡", "😤"),
        "sleep" to listOf("😴", "💤"),
        "tired" to listOf("🥱", "😴"),
        "think" to listOf("🤔"),
        "wink" to listOf("😉"),
        "surprised" to listOf("😮", "😲", "🤯"),
        "wow" to listOf("🤩", "😮"),
        "scared" to listOf("😱", "😨"),
        "sick" to listOf("🤢", "🤒"),

        // Gestures & Social
        "yes" to listOf("👍", "✅"),
        "ok" to listOf("👌", "👍"),
        "good" to listOf("👍", "✨"),
        "thumbsup" to listOf("👍"),
        "clap" to listOf("👏"),
        "wave" to listOf("👋"),
        "bye" to listOf("👋"),
        "hi" to listOf("👋"),
        "hello" to listOf("👋"),
        "pray" to listOf("🙏"),
        "thanks" to listOf("🙏", "❤️"),
        "party" to listOf("🎉", "🥳", "🎊"),
        "congrats" to listOf("🎉", "🥳"),
        "cheers" to listOf("🥂", "🍻"),
        "gift" to listOf("🎁"),

        // Food & Drink
        "pizza" to listOf("🍕"),
        "burger" to listOf("🍔"),
        "coffee" to listOf("☕"),
        "tea" to listOf("🍵", "🫖"),
        "beer" to listOf("🍺", "🍻"),
        "wine" to listOf("🍷", "🍾"),
        "cake" to listOf("🎂", "🍰"),
        "birthday" to listOf("🎂", "🎉"),
        "taco" to listOf("🌮"),
        "apple" to listOf("🍎", "🍏"),
        "icecream" to listOf("🍦", "🍨"),
        "cookie" to listOf("🍪"),
        "food" to listOf("🍔", "🍕", "🍜"),

        // Nature & Animals
        "dog" to listOf("🐶", "🐕"),
        "cat" to listOf("🐱", "🐈"),
        "sun" to listOf("☀️"),
        "moon" to listOf("🌙", "🌕"),
        "star" to listOf("⭐", "✨"),
        "rain" to listOf("🌧️", "☔"),
        "snow" to listOf("❄️", "☃️"),
        "flower" to listOf("🌸", "🌹", "🌺"),
        "tree" to listOf("🌲", "🌳"),

        // Travel, Places & Objects
        "car" to listOf("🚗", "🏎️"),
        "plane" to listOf("✈️"),
        "flight" to listOf("✈️", "🛫"),
        "train" to listOf("🚆"),
        "money" to listOf("💰", "💵"),
        "cash" to listOf("💵", "💰"),
        "house" to listOf("🏠"),
        "home" to listOf("🏡", "🏠"),
        "phone" to listOf("📱"),
        "music" to listOf("🎵", "🎶"),
        "game" to listOf("🎮"),
        "football" to listOf("⚽", "🏈"),
        "basketball" to listOf("🏀"),
        "work" to listOf("💼", "💻"),
        "rocket" to listOf("🚀"),
        "magic" to listOf("✨", "🪄")
    )

    private val vietnameseEmojiMap: Map<String, List<String>> = mapOf(
        // Emotions & Faces
        "cười" to listOf("😂", "😄", "😊"),
        "vui" to listOf("😊", "😄", "😁"),
        "hạnh phúc" to listOf("🥰", "😊", "💖"),
        "yêu" to listOf("❤️", "😍", "🥰"),
        "thương" to listOf("🥺", "❤️", "🤗"),
        "tim" to listOf("❤️", "💖", "💓"),
        "trái tim" to listOf("❤️", "💖", "💕"),
        "buồn" to listOf("😢", "😔", "😭"),
        "khóc" to listOf("😭", "😢"),
        "giận" to listOf("😡", "😠"),
        "tức" to listOf("😤", "😡"),
        "sợ" to listOf("😱", "😨"),
        "mệt" to listOf("😩", "🥱", "😴"),
        "ngủ" to listOf("😴", "💤"),
        "ngủ ngon" to listOf("😴", "🌙", "✨"),
        "ngạc nhiên" to listOf("😮", "😲", "🤯"),
        "hôn" to listOf("😘", "💋"),
        "ôm" to listOf("🤗"),
        "nhớ" to listOf("🥺", "💭", "❤️"),
        "ngại" to listOf("😳", "🙈"),
        "ốm" to listOf("🤒", "🤢"),
        "bệnh" to listOf("🤒", "🏥"),
        "khỏe" to listOf("💪", "😊"),
        "khoẻ" to listOf("💪", "😊"),
        "đẹp" to listOf("✨", "😍", "🌹"),
        "xinh" to listOf("😍", "🌸", "✨"),
        "ngầu" to listOf("😎", "🔥"),
        "tuyệt" to listOf("👍", "🤩", "✨"),
        "tuyệt vời" to listOf("🤩", "🎉", "👏"),
        "chán" to listOf("😒", "🥱"),
        "suy nghĩ" to listOf("🤔"),
        "lửa" to listOf("🔥"),

        // Greetings, Gestures & Celebrations
        "xin chào" to listOf("👋", "😊"),
        "chào" to listOf("👋", "😊"),
        "tạm biệt" to listOf("👋", "😊"),
        "cảm ơn" to listOf("🙏", "❤️", "😊"),
        "xin lỗi" to listOf("🙏", "😔"),
        "chúc mừng" to listOf("🎉", "🥳", "🎊"),
        "sinh nhật" to listOf("🎂", "🎉", "🎈"),
        "vỗ tay" to listOf("👏"),
        "cố lên" to listOf("💪", "🔥"),
        "đồng ý" to listOf("👍", "✅"),
        "chính xác" to listOf("✅", "💯"),
        "quà" to listOf("🎁"),
        "tiệc" to listOf("🎉", "🥳", "🥂"),
        "cưới" to listOf("💍", "💐", "🥂"),
        "tết" to listOf("🧧", "🎆", "🌸"),
        "lì xì" to listOf("🧧", "💰"),
        "may mắn" to listOf("🍀", "✨"),
        "bạn" to listOf("🤝", "😊"),
        "gia đình" to listOf("🏠", "❤️"),

        // Food & Drink
        "ngon" to listOf("😋", "🤤", "🍽️"),
        "ăn" to listOf("🍽️", "😋"),
        "đói" to listOf("🤤", "🍽️"),
        "cà phê" to listOf("☕"),
        "trà" to listOf("🍵", "🫖"),
        "trà sữa" to listOf("🧋"),
        "bia" to listOf("🍺", "🍻"),
        "rượu" to listOf("🍷", "🥂"),
        "nước" to listOf("💧", "🥤"),
        "phở" to listOf("🍜"),
        "bún" to listOf("🍜"),
        "cơm" to listOf("🍚", "🍱"),
        "bánh mì" to listOf("🥖", "🥪"),
        "bánh" to listOf("🍰", "🧁"),
        "kem" to listOf("🍦", "🍨"),
        "trái cây" to listOf("🍎", "🍊", "🍉"),
        "táo" to listOf("🍎", "🍏"),
        "cam" to listOf("🍊"),
        "chuối" to listOf("🍌"),
        "dưa hấu" to listOf("🍉"),
        "gà" to listOf("🍗", "🐔"),
        "cá" to listOf("🐟", "🍣"),
        "trứng" to listOf("🥚", "🍳"),

        // Nature, Weather & Animals
        "mưa" to listOf("🌧️", "☔"),
        "nắng" to listOf("☀️", "😎"),
        "mây" to listOf("☁️"),
        "gió" to listOf("💨", "🍃"),
        "bão" to listOf("⛈️", "🌪️"),
        "tuyết" to listOf("❄️", "☃️"),
        "trăng" to listOf("🌙", "🌕"),
        "sao" to listOf("⭐", "✨"),
        "ngôi sao" to listOf("⭐", "🌟"),
        "hoa" to listOf("🌸", "🌹", "🌺"),
        "hoa hồng" to listOf("🌹"),
        "cây" to listOf("🌳", "🌲"),
        "biển" to listOf("🌊", "🏖️"),
        "núi" to listOf("⛰️", "🏔️"),
        "mèo" to listOf("🐱", "🐈"),
        "chó" to listOf("🐶", "🐕"),
        "chim" to listOf("🐦"),
        "heo" to listOf("🐷"),
        "gấu" to listOf("🐻", "🧸"),
        "thỏ" to listOf("🐰"),

        // Travel, Places, Work & Objects
        "tiền" to listOf("💰", "💵", "💸"),
        "xe" to listOf("🚗", "🛵"),
        "xe máy" to listOf("🛵", "🏍️"),
        "ô tô" to listOf("🚗"),
        "máy bay" to listOf("✈️", "🛫"),
        "du lịch" to listOf("✈️", "🧳", "🏖️"),
        "tàu" to listOf("🚆", "🚢"),
        "nhà" to listOf("🏠", "🏡"),
        "điện thoại" to listOf("📱"),
        "máy tính" to listOf("💻"),
        "nhạc" to listOf("🎵", "🎶"),
        "hát" to listOf("🎤", "🎶"),
        "phim" to listOf("🎬", "🍿"),
        "ảnh" to listOf("📸", "🖼️"),
        "sách" to listOf("📚", "📖"),
        "học" to listOf("📚", "✏️"),
        "làm việc" to listOf("💼", "💻"),
        "công việc" to listOf("💼", "💻"),
        "bóng đá" to listOf("⚽"),
        "thể thao" to listOf("🏃", "⚽", "🏋️"),
        "chạy" to listOf("🏃", "💨"),
        "đồng hồ" to listOf("⏰", "⌚"),
        "thời gian" to listOf("⏰", "⏳"),
        "mua sắm" to listOf("🛍️", "🛒")
    )

    private val koreanEmojiMap: Map<String, List<String>> = mapOf(
        // Emotions & Faces
        "사랑" to listOf("❤️", "😍", "🥰"),
        "하트" to listOf("❤️", "💖", "💕"),
        "마음" to listOf("❤️", "💗"),
        "행복" to listOf("😊", "🥰", "✨"),
        "웃어" to listOf("😂", "😄", "😊"),
        "기뻐" to listOf("😄", "😁", "🎉"),
        "좋아" to listOf("👍", "❤️", "😊"),
        "최고" to listOf("👍", "🏆", "🔥"),
        "슬퍼" to listOf("😢", "😭", "😞"),
        "눈물" to listOf("😭", "😢"),
        "울어" to listOf("😭", "😢"),
        "화나" to listOf("😡", "🤬", "😠"),
        "짜증" to listOf("😤", "😒"),
        "잠" to listOf("😴", "💤"),
        "피곤" to listOf("🥱", "😴", "😩"),
        "졸려" to listOf("😴", "🥱", "💤"),
        "무서워" to listOf("😱", "😨"),
        "놀랐" to listOf("😮", "😲", "🤯"),
        "뽀뽀" to listOf("😘", "💋"),
        "키스" to listOf("😘", "💋"),
        "아파" to listOf("🤒", "🤕"),
        "감기" to listOf("🤧", "🤒"),
        "생각" to listOf("🤔", "💭"),
        "대박" to listOf("🤩", "🔥", "😮"),
        "멋져" to listOf("😎", "✨"),
        "예뻐" to listOf("😍", "🌸", "✨"),
        "불" to listOf("🔥"),

        // Greetings, Gestures & Celebrations
        "안녕" to listOf("👋", "😊"),
        "감사" to listOf("🙏", "❤️", "😊"),
        "고마워" to listOf("🙏", "❤️", "😊"),
        "미안" to listOf("🙏", "😔"),
        "죄송" to listOf("🙏", "🙇"),
        "축하" to listOf("🎉", "🥳", "🎊"),
        "생일" to listOf("🎂", "🎉", "🎈"),
        "선물" to listOf("🎁"),
        "파티" to listOf("🎉", "🥳"),
        "결혼" to listOf("💍", "💐", "🥂"),
        "응원" to listOf("💪", "👏", "🔥"),
        "화이팅" to listOf("💪", "🔥", "✨"),
        "파이팅" to listOf("💪", "🔥", "✨"),
        "박수" to listOf("👏"),

        // Food & Drink
        "커피" to listOf("☕"),
        "맛있" to listOf("😋", "🤤", "🍽️"),
        "밥" to listOf("🍚", "🍱"),
        "치킨" to listOf("🍗", "🐔"),
        "피자" to listOf("🍕"),
        "라면" to listOf("🍜"),
        "김치" to listOf("🥬", "🌶️"),
        "맥주" to listOf("🍺", "🍻"),
        "소주" to listOf("🍶", "🍻"),
        "와인" to listOf("🍷", "🥂"),
        "케이크" to listOf("🎂", "🍰"),
        "빵" to listOf("🍞", "🥐"),
        "아이스크림" to listOf("🍦", "🍨"),
        "차" to listOf("🍵", "🚗"),
        "물" to listOf("💧", "🥤"),
        "음식" to listOf("🍽️", "🍔", "🍜"),
        "배고파" to listOf("🤤", "🍽️"),

        // Nature, Weather & Animals
        "비" to listOf("🌧️", "☔"),
        "눈" to listOf("❄️", "☃️"),
        "해" to listOf("☀️"),
        "태양" to listOf("☀️"),
        "달" to listOf("🌙", "🌕"),
        "별" to listOf("⭐", "✨"),
        "꽃" to listOf("🌸", "🌹", "🌺"),
        "나무" to listOf("🌳", "🌲"),
        "바다" to listOf("🌊", "🏖️"),
        "산" to listOf("⛰️", "🏔️"),
        "고양이" to listOf("🐱", "🐈"),
        "강아지" to listOf("🐶", "🐕"),
        "개" to listOf("🐶", "🐕"),
        "곰" to listOf("🐻", "🧸"),
        "토끼" to listOf("🐰"),

        // Travel, Places, Work & Objects
        "돈" to listOf("💰", "💵", "💸"),
        "집" to listOf("🏠", "🏡"),
        "자동차" to listOf("🚗"),
        "비행기" to listOf("✈️", "🛫"),
        "여행" to listOf("✈️", "🧳", "🏖️"),
        "기차" to listOf("🚆"),
        "음악" to listOf("🎵", "🎶"),
        "노래" to listOf("🎤", "🎶"),
        "영화" to listOf("🎬", "🍿"),
        "게임" to listOf("🎮"),
        "축구" to listOf("⚽"),
        "농구" to listOf("🏀"),
        "운동" to listOf("🏃", "🏋️", "💪"),
        "공부" to listOf("📚", "✏️"),
        "책" to listOf("📚", "📖"),
        "회사" to listOf("🏢", "💼"),
        "일" to listOf("💼", "💻"),
        "전화" to listOf("📱", "📞"),
        "사진" to listOf("📸", "🖼️"),
        "시간" to listOf("⏰", "⏳"),
        "쇼핑" to listOf("🛍️", "🛒")
    )

    private val emojiMap: Map<String, List<String>> = buildMap(
        englishEmojiMap.size + vietnameseEmojiMap.size + koreanEmojiMap.size
    ) {
        putAll(englishEmojiMap)
        putAll(vietnameseEmojiMap)
        putAll(koreanEmojiMap)
    }

    /** Excludes ASCII-only Vietnamese keys (e.g. tim, cam, bia, hoa) to avoid English false positives. */
    private val englishModeEmojiMap: Map<String, List<String>> = buildMap(
        englishEmojiMap.size + vietnameseEmojiMap.size + koreanEmojiMap.size
    ) {
        putAll(englishEmojiMap)
        for ((key, value) in vietnameseEmojiMap) {
            if (key.any { it.code >= 128 }) {
                put(key, value)
            }
        }
        putAll(koreanEmojiMap)
    }

    /** Multi-character Korean stems sorted longest-first for conjugated Hangul fallback lookup. */
    private val koreanStemEntries: List<Pair<String, List<String>>> = koreanEmojiMap.entries
        .filter { it.key.length >= 2 }
        .sortedByDescending { it.key.length }
        .map { it.key to it.value }

    fun vietnameseWordCount(): Int = vietnameseEmojiMap.size

    fun koreanWordCount(): Int = koreanEmojiMap.size

    /**
     * Returns matching emojis for a typed word or phrase (EN / VI / KO),
     * or null if no strong association exists.
     */
    fun getSuggestedEmojis(word: String, activeLang: String? = null): List<String>? {
        val clean = normalizeQuery(word)
        if (clean.isEmpty()) return null

        val lookupMap = if (isEnglishLang(activeLang)) englishModeEmojiMap else emojiMap
        lookupMap[clean]?.let { return it }

        if (clean.indexOf(' ') >= 0) {
            lookupMap[clean.replace(" ", "")]?.let { return it }
        }

        // Korean Hangul conjugation/particle prefix match (e.g. "사랑해요" -> "사랑", "맛있어요" -> "맛있")
        if (clean.length >= 3 && clean.indexOf(' ') < 0 && isHangul(clean[0])) {
            for ((stem, emojis) in koreanStemEntries) {
                if (clean.startsWith(stem)) {
                    return emojis
                }
            }
        }

        return null
    }

    /**
     * Checks a 2-word phrase (`"$prevWord $currentWord"`) first (e.g. Vietnamese `"cà phê"`,
     * `"chúc mừng"`, `"sinh nhật"`), falling back to [currentWord].
     */
    fun getSuggestedEmojisForPhrase(prevWord: String?, currentWord: String, activeLang: String? = null): List<String>? {
        if (!prevWord.isNullOrBlank()) {
            getSuggestedEmojis("$prevWord $currentWord", activeLang)?.let { return it }
        }
        return getSuggestedEmojis(currentWord, activeLang)
    }

    private fun isEnglishLang(lang: String?): Boolean {
        if (lang == null || lang.length < 2) return false
        val c0 = lang[0]
        val c1 = lang[1]
        if ((c0 != 'e' && c0 != 'E') || (c1 != 'n' && c1 != 'N')) return false
        return lang.length == 2 || lang[2] == '_' || lang[2] == '-'
    }

    private fun normalizeQuery(input: String): String {
        var hasCombiningMark = false
        for (i in 0 until input.length) {
            if (Character.getType(input[i]) == Character.NON_SPACING_MARK.toInt()) {
                hasCombiningMark = true
                break
            }
        }
        val source = if (hasCombiningMark) {
            java.text.Normalizer.normalize(input, java.text.Normalizer.Form.NFC)
        } else {
            input
        }
        val sb = StringBuilder(source.length)
        var prevSpace = true
        for (i in 0 until source.length) {
            val ch = source[i]
            when {
                ch.isLetterOrDigit() -> {
                    sb.append(ch.lowercaseChar())
                    prevSpace = false
                }
                ch.isWhitespace() -> {
                    if (!prevSpace) {
                        sb.append(' ')
                        prevSpace = true
                    }
                }
            }
        }
        if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
            sb.setLength(sb.length - 1)
        }
        return sb.toString()
    }

    private fun isHangul(ch: Char): Boolean {
        return ch in '\uAC00'..'\uD7A3' || ch in '\u3131'..'\u318E'
    }
}
