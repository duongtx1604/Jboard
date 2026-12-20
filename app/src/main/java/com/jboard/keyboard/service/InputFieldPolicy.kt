package com.jboard.keyboard.service

import android.view.inputmethod.EditorInfo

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

    fun isAutocorrectEligible(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        if (inputClass != EditorInfo.TYPE_CLASS_TEXT) return false
        if ((inputType and EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) return false
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        return inputVariation != EditorInfo.TYPE_TEXT_VARIATION_URI &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_PASSWORD &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
            inputVariation != EditorInfo.TYPE_TEXT_VARIATION_FILTER
    }

    /** Fields where text-replacement shortcuts never expand (passwords, numbers, URLs, filters…). */
    fun isShortcutBlocked(inputType: Int, isPasswordField: Boolean): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        val noSuggestions = (inputType and EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        return isPasswordField ||
            noSuggestions ||
            inputType == EditorInfo.TYPE_NULL ||
            inputClass == EditorInfo.TYPE_CLASS_NUMBER ||
            inputClass == EditorInfo.TYPE_CLASS_PHONE ||
            inputClass == EditorInfo.TYPE_CLASS_DATETIME ||
            (inputClass == EditorInfo.TYPE_CLASS_TEXT && (
                inputVariation == EditorInfo.TYPE_TEXT_VARIATION_URI ||
                    inputVariation == EditorInfo.TYPE_TEXT_VARIATION_FILTER
                ))
    }

    fun isEmailField(inputType: Int): Boolean {
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        return inputClass == EditorInfo.TYPE_CLASS_TEXT &&
            (inputVariation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
    }
}
