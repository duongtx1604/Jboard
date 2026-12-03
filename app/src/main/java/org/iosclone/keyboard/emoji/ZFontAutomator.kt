package org.iosclone.keyboard.emoji

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Automated zFont 3 integration engine for non-Nothing Android devices (Samsung, Xiaomi, Oppo, OnePlus, Vivo, etc.).
 * Automatically exports AppleColorEmoji.ttf, queries zFont 3 status, and dispatches direct ACTION_VIEW intents
 * to launch the OEM-specific 1-tap font installer without tedious manual file searching or configuration.
 */
object ZFontAutomator {

    private const val TAG = "ZFontAutomator"
    /** zFont 3 on Google Play (its id kept the old "zfont2" name; "com.mgng.zfont3" never existed). */
    const val ZFONT_PACKAGE = "com.htetznaing.zfont2"
    private const val PLAY_STORE_MARKET = "market://details?id=$ZFONT_PACKAGE"
    private const val PLAY_STORE_WEB = "https://play.google.com/store/apps/details?id=$ZFONT_PACKAGE"
    const val FONT_FILE_NAME = "iOS_26.4_AppleColorEmoji.ttf"

    /**
     * Checks if zFont 3 is installed on this device.
     */
    fun isZFontInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(ZFONT_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (e: Exception) {
            Log.w(TAG, "Error checking zFont package: ${e.message}")
            false
        }
    }

    /**
     * Opens the Google Play Store page for zFont 3.
     */
    fun openPlayStore(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_STORE_MARKET)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage("com.android.vending")
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_STORE_WEB)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open Play Store: ${e.message}")
            }
        }
    }

    /**
     * Extracts AppleColorEmoji.ttf into app external files directory for zFont 3 access.
     * Caches the file to ensure sub-millisecond execution and zero battery drain.
     */
    fun prepareFontFile(context: Context): File? {
        return try {
            val dir = context.getExternalFilesDir("fonts") ?: File(context.filesDir, "fonts")
            if (!dir.exists()) dir.mkdirs()

            val targetFile = File(dir, FONT_FILE_NAME)
            if (targetFile.exists() && targetFile.length() > 1_000_000) {
                return targetFile
            }

            (org.iosclone.keyboard.settings.Packs.open(context, org.iosclone.keyboard.settings.Packs.EMOJI_FONT) ?: return null).use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            }
            targetFile
        } catch (e: Exception) {
            Log.e(TAG, "Failed to prepare font file: ${e.message}", e)
            null
        }
    }

    /**
     * Dispatches AppleColorEmoji.ttf directly to zFont 3 via ACTION_VIEW intent.
     * Grants URI read permission so zFont 3 directly loads the font into its apply screen.
     */
    fun launchZFontWithFont(context: Context): Boolean {
        val fontFile = prepareFontFile(context) ?: return false
        val authority = "${context.packageName}.fileprovider"

        return try {
            val contentUri: Uri = FileProvider.getUriForFile(context, authority, fontFile)

            // Explicitly grant permission to zFont 3 package
            try {
                context.grantUriPermission(ZFONT_PACKAGE, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Throwable) {}

            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "font/ttf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                setPackage(ZFONT_PACKAGE)
            }

            context.startActivity(viewIntent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Direct ACTION_VIEW failed, falling back to launch intent: ${e.message}")
            try {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(ZFONT_PACKAGE)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (launchIntent != null) {
                    context.startActivity(launchIntent)
                    true
                } else {
                    false
                }
            } catch (e2: Exception) {
                Log.e(TAG, "Fallback launch failed: ${e2.message}")
                false
            }
        }
    }

    enum class ApplyResult { ALREADY_IOS, NEEDS_FONT, NEEDS_ZFONT, OPENED_ZFONT, FAILED }

    /**
     * 1.6.0 flow (Settings, or the emoji long-press button via Settings). Changes nothing
     * when the phone already shows iOS emoji; needs the font downloaded and zFont 3.
     */
    fun apply(context: Context): ApplyResult {
        if (!org.iosclone.keyboard.settings.Packs.isAvailable(context, org.iosclone.keyboard.settings.Packs.EMOJI_FONT)) return ApplyResult.NEEDS_FONT
        if (systemEmojiLooksIOS(context)) return ApplyResult.ALREADY_IOS
        if (!isZFontInstalled(context)) return ApplyResult.NEEDS_ZFONT
        EmojiStickerHelper.exportEmojiFontToDownloads(context)
        return if (launchZFontWithFont(context)) ApplyResult.OPENED_ZFONT else ApplyResult.FAILED
    }

    /**
     * Silent check: does the phone's own emoji font already draw like the iOS one (applied
     * earlier with zFont, or a phone that ships it)? Draws a few emoji both ways and compares.
     */
    fun systemEmojiLooksIOS(context: Context): Boolean {
        val file = org.iosclone.keyboard.settings.Packs.file(context, org.iosclone.keyboard.settings.Packs.EMOJI_FONT) ?: return false
        return try {
            val ios = android.graphics.Typeface.createFromFile(file)
            listOf("\uD83D\uDE00", "\uD83D\uDC4D", "\u2764\uFE0F").all { similarity(it, ios, android.graphics.Typeface.DEFAULT) > 0.9 }
        } catch (_: Throwable) { false }
    }

    /** 0..1: how alike [s] looks in two fonts (1 = same pixels). */
    fun similarity(s: String, a: android.graphics.Typeface, b: android.graphics.Typeface): Double {
        val size = 48
        fun draw(tf: android.graphics.Typeface): IntArray {
            val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = 38f; textAlign = android.graphics.Paint.Align.CENTER }
            android.graphics.Canvas(bmp).drawText(s, size / 2f, 40f, p)
            return IntArray(size * size).also { bmp.getPixels(it, 0, size, 0, 0, size, size); bmp.recycle() }
        }
        val x = draw(a); val y = draw(b)
        var diff = 0.0; var ink = 0
        for (i in x.indices) {
            if (android.graphics.Color.alpha(x[i]) < 40 && android.graphics.Color.alpha(y[i]) < 40) continue
            ink++
            diff += (Math.abs(android.graphics.Color.red(x[i]) - android.graphics.Color.red(y[i])) +
                Math.abs(android.graphics.Color.green(x[i]) - android.graphics.Color.green(y[i])) +
                Math.abs(android.graphics.Color.blue(x[i]) - android.graphics.Color.blue(y[i])) +
                Math.abs(android.graphics.Color.alpha(x[i]) - android.graphics.Color.alpha(y[i]))) / (4 * 255.0)
        }
        return if (ink == 0) 0.0 else 1.0 - diff / ink
    }

    /**
     * Automatic entry point:
     * - If zFont 3 is installed: extracts font, launches zFont 3 directly on font apply screen.
     * - If zFont 3 is not installed: shows automated setup dialog prompting 1-tap install.
     */
    fun autoApplyIOSFont(context: Context, windowToken: IBinder? = null): Boolean {
        // Also pre-export to public Downloads so zFont 3 can find it anywhere
        EmojiStickerHelper.exportEmojiFontToDownloads(context)

        if (!isZFontInstalled(context)) {
            showSetupDialog(context, windowToken)
            return false
        }

        // zFont 3 doesn't always take the file straight away; Settings then shows where to find it.
        return launchZFontWithFont(context)
    }

    /**
     * Shows 1-tap setup dialog explaining rootless iOS emoji apply on user's device.
     */
    fun showSetupDialog(context: Context, windowToken: IBinder? = null) {
        val brand = DeviceDetector.getBrandDisplayName()
        val builder = AlertDialog.Builder(context)
            .setTitle("Auto-Apply iOS 26.4 Emojis ($brand)")
            .setMessage(
                "Genuine Apple iOS emojis can be applied across all apps on $brand without root using zFont 3.\n\n" +
                "1. Tap 'Install zFont 3' from Google Play (free, no root required).\n\n" +
                "2. Once installed, tap 'Auto-Apply' to load AppleColorEmoji.ttf directly into the $brand system font installer!"
            )
            .setPositiveButton("Install zFont 3") { _, _ ->
                prepareFontFile(context)
                EmojiStickerHelper.exportEmojiFontToDownloads(context)
                openPlayStore(context)
            }
            .setNeutralButton("How It Works") { _, _ ->
                showOEMInstructionsDialog(context, windowToken)
            }
            .setNegativeButton("Cancel", null)

        val dialog = builder.create()
        attachWindowTokenIfNeeded(context, dialog, windowToken)
        try {
            dialog.show()
        } catch (_: Exception) {
            openPlayStore(context)
        }
    }

    /**
     * Shows OEM-specific instructions dialog.
     */
    fun showOEMInstructionsDialog(context: Context, windowToken: IBinder? = null) {
        val brand = DeviceDetector.getBrandDisplayName()
        val guide = DeviceDetector.getOEMGuideDetails()

        val builder = AlertDialog.Builder(context)
            .setTitle("$brand iOS Emoji Guide")
            .setMessage(guide)
            .setPositiveButton("Got It", null)
            .setNegativeButton("Install zFont 3") { _, _ ->
                openPlayStore(context)
            }

        val dialog = builder.create()
        attachWindowTokenIfNeeded(context, dialog, windowToken)
        try {
            dialog.show()
        } catch (_: Exception) {}
    }

    private fun attachWindowTokenIfNeeded(context: Context, dialog: AlertDialog, windowToken: IBinder?) {
        if (context !is Activity && windowToken != null) {
            try {
                dialog.window?.attributes?.token = windowToken
                dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
            } catch (_: Throwable) {}
        }
    }
}
