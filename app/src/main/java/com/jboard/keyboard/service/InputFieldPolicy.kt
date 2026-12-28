package com.jboard.keyboard.service

import android.view.inputmethod.EditorInfo
import com.jboard.keyboard.layout.KeyboardLayoutFactory

/**
 * Pure classification of an editor's `inputType` (extracted from `JboardInputMethodService`):
 * which fields are passwords, which may be autocorrected, and where text-replacement shortcuts
 * must not fire. No Android state, so it is unit-testable on its own.
 */
object InputFieldPolicy {

    fun isPassword(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        return when (inputClass) {
            EditorInfo.TYPE_CLASS_TEXT ->
                inputVariation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
                    inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                    inputVariation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            EditorInfo.TYPE_CLASS_NUMBER ->
                inputVariation == EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private val URL_SCHEMES_AND_HOSTS = setOf(
        "http", "https", "www", "ftp", "ftps", "file", "mailto", "tel", "ssh",
        "localhost", "about", "chrome", "edge"
    )

    fun isUrlField(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        return inputClass == EditorInfo.TYPE_CLASS_TEXT &&
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_URI
    }

    fun isTelexDisabled(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        if (inputClass != EditorInfo.TYPE_CLASS_TEXT) return false
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        return inputVariation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    }

    fun isAutoCapEligible(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        return inputClass == EditorInfo.TYPE_CLASS_TEXT &&
            !isUrlField(inputType) &&
            !isTelexDisabled(inputType)
    }

    fun isAutocorrectEligible(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        if (inputClass != EditorInfo.TYPE_CLASS_TEXT) return false
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        // Browser omniboxes (Chrome, Samsung Internet, Firefox) often combine
        // TYPE_TEXT_VARIATION_URI with TYPE_TEXT_FLAG_NO_SUGGESTIONS; allow smart
        // typing and guard actual URL tokens individually.
        if (inputVariation == EditorInfo.TYPE_TEXT_VARIATION_URI) return true
        if ((inputType and EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) return false
        return inputVariation != EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_PASSWORD &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_FILTER
    }

    /** Fields where text-replacement shortcuts never expand (passwords, numbers, filters…). */
    fun isShortcutBlocked(inputType: Int, isPasswordField: Boolean): Boolean {
        if (isPasswordField) return true
        // URL / address bars allow search-query shortcuts on Space and guard URL tokens individually.
        if (isUrlField(inputType)) return false
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        val noSuggestions = (inputType and EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        return noSuggestions ||
            inputType == EditorInfo.TYPE_NULL ||
            inputClass == EditorInfo.TYPE_CLASS_NUMBER ||
            inputClass == EditorInfo.TYPE_CLASS_PHONE ||
            inputClass == EditorInfo.TYPE_CLASS_DATETIME ||
            (inputClass == EditorInfo.TYPE_CLASS_TEXT &&
                inputVariation == EditorInfo.TYPE_TEXT_VARIATION_FILTER)
    }

    fun isNumericInputType(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        return inputClass == EditorInfo.TYPE_CLASS_NUMBER ||
            inputClass == EditorInfo.TYPE_CLASS_PHONE ||
            inputClass == EditorInfo.TYPE_CLASS_DATETIME
    }

    fun fieldKindFor(inputType: Int): Int {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        return when (inputClass) {
            EditorInfo.TYPE_CLASS_NUMBER -> KeyboardLayoutFactory.FIELD_NUMBER
            EditorInfo.TYPE_CLASS_PHONE -> KeyboardLayoutFactory.FIELD_PHONE
            EditorInfo.TYPE_CLASS_DATETIME -> when (inputVariation) {
                EditorInfo.TYPE_DATETIME_VARIATION_DATE -> KeyboardLayoutFactory.FIELD_DATE
                EditorInfo.TYPE_DATETIME_VARIATION_TIME -> KeyboardLayoutFactory.FIELD_TIME
                else -> KeyboardLayoutFactory.FIELD_DATETIME
            }
            else -> when {
                isUrlField(inputType) -> KeyboardLayoutFactory.FIELD_URL
                isEmailField(inputType) -> KeyboardLayoutFactory.FIELD_EMAIL
                else -> KeyboardLayoutFactory.FIELD_TEXT
            }
        }
    }

    fun isEmailField(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        return inputClass == EditorInfo.TYPE_CLASS_TEXT &&
            (inputVariation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
    }

    fun isUrlTldOrSchemeChip(text: String): Boolean =
        text == "://" || (text.startsWith(".") && text.length >= 2 && text.drop(1).all { it.isLetter() || it == '.' })

    fun isUrlSyntaxToken(token: String): Boolean {
        if (token.isEmpty()) return false
        return token.lowercase() in URL_SCHEMES_AND_HOSTS ||
            token.any { it in "./\\:@_?=&%#" } ||
            token.any { it.isDigit() }
    }

    fun isInActiveUrlToken(textBeforeCursor: String): Boolean {
        val token = textBeforeCursor.takeLastWhile { !it.isWhitespace() }
        return token.any { it in "./\\:@_?=&" }
    }

    fun shouldRestoreRawViOnUrlDelimiter(textBeforeComposing: String, insertedText: String): Boolean =
        when {
            isUrlTldOrSchemeChip(insertedText) -> true
            insertedText.length == 1 && insertedText[0] in "/:@_\\" -> true
            insertedText == "." -> !textBeforeComposing.any { it.isWhitespace() }
            else -> false
        }

    fun shouldSuppressTrailingSpaceInUrl(textBeforeCursor: String, currentWordLen: Int): Boolean {
        val prefix = if (currentWordLen > 0 && textBeforeCursor.length >= currentWordLen) {
            textBeforeCursor.dropLast(currentWordLen)
        } else {
            textBeforeCursor
        }
        return prefix.isNotEmpty() && !prefix.last().isWhitespace() &&
            (isInActiveUrlToken(prefix) || prefix.last() in "./:@?=&_-")
    }

    fun urlTldCandidates(textBeforeCursor: String, vietnamesePrimary: Boolean): List<String> {
        if (textBeforeCursor.isEmpty() || textBeforeCursor.any { it.isWhitespace() }) return emptyList()
        val lastDot = textBeforeCursor.lastIndexOf('.')
        if (lastDot <= 0 || !textBeforeCursor[lastDot - 1].isLetterOrDigit()) return emptyList()
        val hostPart = textBeforeCursor.substring(0, lastDot).substringAfter("://")
        if (!hostPart.any { it.isLetter() } || hostPart.contains('/')) return emptyList()
        val afterDot = textBeforeCursor.substring(lastDot + 1)
        if (afterDot.length > 3 || !afterDot.all { it in 'a'..'z' || it in 'A'..'Z' }) return emptyList()
        val pool = if (vietnamesePrimary) {
            listOf("com", "vn", "net", "org", "com.vn", "io", "edu", "co")
        } else {
            listOf("com", "org", "net", "io", "co", "edu", "vn", "gov")
        }
        val lower = afterDot.lowercase()
        return pool.filter { if (lower.isEmpty()) true else it.startsWith(lower) && it != lower }.take(3)
    }
}
