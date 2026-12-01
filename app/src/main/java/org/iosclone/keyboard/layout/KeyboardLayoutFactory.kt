package org.iosclone.keyboard.layout

object KeyboardLayoutFactory {

    private val ACCENTS_MAP = mapOf(
        'e' to listOf("ë", "é", "e", "è", "ê", "ě", "ẽ", "ē", "ė", "ę"),
        'y' to listOf("ÿ"),
        'u' to listOf("û", "ü", "ù", "ú", "ū"),
        'i' to listOf("î", "ï", "í", "ī", "į", "ì"),
        'o' to listOf("ô", "ö", "ò", "ó", "œ", "ø", "ō", "õ"),
        'a' to listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā", "ą"),
        's' to listOf("ß", "ś", "š"),
        'd' to listOf("ð"),
        'l' to listOf("ł"),
        'z' to listOf("ž", "ź", "ż"),
        'c' to listOf("ç", "ć", "č"),
        'n' to listOf("ñ", "ń"),
        '0' to listOf("°"),
        '$' to listOf("€", "£", "¥", "₩", "₽", "¢"),
        '?' to listOf("¿"),
        '!' to listOf("¡"),
        '"' to listOf("“", "”", "„", "»", "«"),
        '\'' to listOf("‘", "’", "`"),
        '-' to listOf("–", "—", "•"),
        '/' to listOf("\\")
    )

    /**
     * Accent variants for a key, localized: German (QWERTZ) puts the umlaut of the
     * base key first so it is the quickest long-press to reach.
     */
    private fun accentsFor(language: LanguageLayout, c: Char, uppercase: Boolean): List<String> {
        val raw = ACCENTS_MAP[c.lowercaseChar()] ?: return emptyList()
        // iOS 26 shows the plain letter inside the accent bar too (third slot), so a
        // long-press can always be released on the original character.
        val lower = c.lowercaseChar().toString()
        val base = if (c.isLetter() && lower !in raw) {
            val at = minOf(2, raw.size)
            raw.take(at) + lower + raw.drop(at)
        } else raw
        val ordered = if (language == LanguageLayout.QWERTZ) {
            val umlaut = when (c.lowercaseChar()) {
                'a' -> "ä"
                'o' -> "ö"
                'u' -> "ü"
                else -> null
            }
            if (umlaut != null) listOf(umlaut) + base.filter { it != umlaut } else base
        } else {
            base
        }
        return ordered.map { accentVariant(it, uppercase) }
    }

    /**
     * Uppercase form of an accent. "ß" upper-cases to the two-character "SS"
     * (wrong for a single key); use the capital sharp s "ẞ" (U+1E9E) instead.
     */
    private fun accentVariant(accent: String, uppercase: Boolean): String = when {
        !uppercase -> accent
        accent == "ß" -> "ẞ"
        else -> accent.uppercase()
    }

    fun createLayout(
        language: LanguageLayout,
        mode: KeyboardMode,
        oneHandedMode: OneHandedMode = OneHandedMode.NORMAL,
        returnKeyLabel: String = "return",
        showNumberRow: Boolean = false,
        showPeriodKey: Boolean = false,
        emojiInRow: Boolean = false,
        dictationInRow: Boolean = false,
        split: Boolean = false
    ): KeyboardLayout {
        val bottom = BottomRowSpec(showPeriodKey, emojiInRow, dictationInRow, split)
        val rows = when (mode) {
            KeyboardMode.NUMERIC -> createNumericRows(bottom)
            KeyboardMode.SYMBOL -> createSymbolRows(bottom)
            KeyboardMode.LOWERCASE -> createAlphaRows(language, uppercase = false, showNumberRow = showNumberRow, bottom = bottom)
            KeyboardMode.UPPERCASE, KeyboardMode.CAPS_LOCK -> createAlphaRows(language, uppercase = true, showNumberRow = showNumberRow, bottom = bottom)
        }

        return KeyboardLayout(rows, mode, language).apply {
            this.oneHandedMode = oneHandedMode
            this.returnKeyLabel = returnKeyLabel
            this.split = split
        }
    }

    private data class BottomRowSpec(
        val period: Boolean,
        val emoji: Boolean,
        val dictation: Boolean,
        val split: Boolean
    )

    /**
     * iOS 26 bottom row: [123] [emoji]? [space] [return]. The emoji key only sits in the
     * row when the globe takes the bottom-left slot under the keys (several keyboards
     * added); split keyboards get a space bar on each half.
     */
    private fun bottomRow(switchKey: KeyDefinition, spec: BottomRowSpec): List<KeyDefinition> {
        val row = mutableListOf(switchKey)
        if (spec.emoji) row.add(KeyDefinition(code = -7, label = "🙂", keyType = KeyType.EMOJI, weight = 1.2f))
        if (spec.dictation) row.add(KeyDefinition(code = -11, label = "🎙", keyType = KeyType.DICTATION, weight = 1.2f))
        row.add(KeyDefinition(code = 32, label = "space", keyType = KeyType.SPACE, weight = 5.0f))
        if (spec.split) row.add(KeyDefinition(code = 32, label = "space", keyType = KeyType.SPACE, weight = 3.0f))
        if (spec.period) row.add(KeyDefinition(code = 46, label = ".", keyType = KeyType.CHARACTER, weight = 1.0f))
        row.add(KeyDefinition(code = -4, label = "↵", keyType = KeyType.RETURN, weight = 2.45f))
        return row
    }

    private fun createAlphaRows(
        language: LanguageLayout,
        uppercase: Boolean,
        showNumberRow: Boolean,
        bottom: BottomRowSpec
    ): List<List<KeyDefinition>> {
        val (row1Chars, row2Chars, row3Chars) = when (language) {
            LanguageLayout.QWERTY -> Triple("qwertyuiop", "asdfghjkl", "zxcvbnm")
            LanguageLayout.QWERTZ -> Triple("qwertzuiop", "asdfghjkl", "yxcvbnm")
            LanguageLayout.AZERTY -> Triple("azertyuiop", "qsdfghjklm", "wxcvbn")
            LanguageLayout.SPANISH -> Triple("qwertyuiop", "asdfghjklñ", "zxcvbnm")
            LanguageLayout.CYRILLIC -> Triple("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю")
            LanguageLayout.ARABIC -> Triple("ضصثقفغعهخحج", "شسيبلاتنمكط", "ئءؤرلاىةوزظ")
            LanguageLayout.HINDI -> Triple("ौैाीूबहकदग", "ोे्िुपरकतच", "ंमणनवलशषस")
            LanguageLayout.CHINESE_PINYIN, LanguageLayout.JAPANESE -> Triple("qwertyuiop", "asdfghjkl", "zxcvbnm")
            LanguageLayout.KOREAN -> Triple("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ")
            LanguageLayout.THAI -> Triple("ๆไำพะัีรนยบล", "ฟหกดเ้่าสวง", "ผปแอิืทมใฝ")
            LanguageLayout.ITALIAN, LanguageLayout.PORTUGUESE, LanguageLayout.DUTCH, LanguageLayout.POLISH,
            LanguageLayout.INDONESIAN -> Triple("qwertyuiop", "asdfghjkl", "zxcvbnm")
            LanguageLayout.SWEDISH -> Triple("qwertyuiopå", "asdfghjklöä", "zxcvbnm")
            LanguageLayout.NORWEGIAN -> Triple("qwertyuiopå", "asdfghjkløæ", "zxcvbnm")
            LanguageLayout.DANISH -> Triple("qwertyuiopå", "asdfghjklæø", "zxcvbnm")
            LanguageLayout.TURKISH -> Triple("qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç")
            LanguageLayout.UKRAINIAN -> Triple("йцукенгшщзхї", "фівапролджє", "ячсмитьбю")
        }

        val row1 = row1Chars.map { c ->
            val charStr = if (uppercase) language.upper(c) else c.toString()
            val accents = accentsFor(language, c, uppercase)
            KeyDefinition(
                code = charStr[0].code,
                label = charStr,
                keyType = KeyType.CHARACTER,
                weight = 1.0f,
                accents = accents
            )
        }

        val row2 = row2Chars.map { c ->
            val charStr = if (uppercase) language.upper(c) else c.toString()
            val accents = accentsFor(language, c, uppercase)
            KeyDefinition(
                code = charStr[0].code,
                label = charStr,
                keyType = KeyType.CHARACTER,
                weight = 1.0f,
                accents = accents
            )
        }

        val row3Keys = mutableListOf<KeyDefinition>()
        // Shift Key (left)
        row3Keys.add(
            KeyDefinition(
                code = -1,
                label = "⇧",
                keyType = KeyType.SHIFT,
                weight = 1.4f
            )
        )

        for (c in row3Chars) {
            val charStr = if (uppercase) language.upper(c) else c.toString()
            val accents = accentsFor(language, c, uppercase)
            row3Keys.add(
                KeyDefinition(
                    code = charStr[0].code,
                    label = charStr,
                    keyType = KeyType.CHARACTER,
                    weight = 1.0f,
                    accents = accents
                )
            )
        }

        // Delete Key (right)
        row3Keys.add(
            KeyDefinition(
                code = -5,
                label = "⌫",
                keyType = KeyType.DELETE,
                weight = 1.4f
            )
        )

        val row4Keys = bottomRow(KeyDefinition(code = -2, label = "123", keyType = KeyType.SWITCH_NUMERIC, weight = 1.35f), bottom)

        return if (showNumberRow) {
            val numberRow = "1234567890".map { c ->
                val accents = ACCENTS_MAP[c] ?: emptyList()
                KeyDefinition(code = c.code, label = c.toString(), keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
            }
            listOf(numberRow, row1, row2, row3Keys, row4Keys)
        } else {
            listOf(row1, row2, row3Keys, row4Keys)
        }
    }

    private fun createNumericRows(bottom: BottomRowSpec): List<List<KeyDefinition>> {
        val row1 = "1234567890".map { c ->
            val accents = ACCENTS_MAP[c] ?: emptyList()
            KeyDefinition(code = c.code, label = c.toString(), keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
        }

        val row2Chars = listOf("-", "/", ":", ";", "(", ")", "$", "&", "@", "\"")
        val row2 = row2Chars.map { s ->
            val accents = ACCENTS_MAP[s[0]] ?: emptyList()
            KeyDefinition(code = s[0].code, label = s, keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents)
        }

        val row3Keys = mutableListOf<KeyDefinition>()
        row3Keys.add(KeyDefinition(code = -3, label = "#+=", keyType = KeyType.SWITCH_SYMBOL, weight = 1.4f))

        val middleChars = listOf(".", ",", "?", "!", "'")
        for (s in middleChars) {
            val accents = ACCENTS_MAP[s[0]] ?: emptyList()
            row3Keys.add(KeyDefinition(code = s[0].code, label = s, keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents))
        }

        row3Keys.add(KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f))

        val row4Keys = bottomRow(KeyDefinition(code = -1, label = "ABC", keyType = KeyType.SWITCH_ALPHA, weight = 1.35f), bottom)

        return listOf(row1, row2, row3Keys, row4Keys)
    }

    private fun createSymbolRows(bottom: BottomRowSpec): List<List<KeyDefinition>> {
        val row1Chars = listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=")
        val row1 = row1Chars.map { s ->
            KeyDefinition(code = s[0].code, label = s, keyType = KeyType.CHARACTER, weight = 1.0f)
        }

        val row2Chars = listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥", "•")
        val row2 = row2Chars.map { s ->
            KeyDefinition(code = s[0].code, label = s, keyType = KeyType.CHARACTER, weight = 1.0f)
        }

        val row3Keys = mutableListOf<KeyDefinition>()
        row3Keys.add(KeyDefinition(code = -2, label = "123", keyType = KeyType.SWITCH_NUMERIC, weight = 1.4f))

        val middleChars = listOf(".", ",", "?", "!", "'")
        for (s in middleChars) {
            val accents = ACCENTS_MAP[s[0]] ?: emptyList()
            row3Keys.add(KeyDefinition(code = s[0].code, label = s, keyType = KeyType.CHARACTER, weight = 1.0f, accents = accents))
        }

        row3Keys.add(KeyDefinition(code = -5, label = "⌫", keyType = KeyType.DELETE, weight = 1.4f))

        val row4Keys = bottomRow(KeyDefinition(code = -1, label = "ABC", keyType = KeyType.SWITCH_ALPHA, weight = 1.35f), bottom)

        return listOf(row1, row2, row3Keys, row4Keys)
    }
}
