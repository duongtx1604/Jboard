package com.jboard.keyboard.settings

import android.content.Context
import android.graphics.Bitmap
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.theme.KeyStyle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Full Backup now also carries learned fixes and per-key pictures (they used to be lost). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FullBackupFixesAndImagesTest {
    private val ctx: Context = RuntimeEnvironment.getApplication()
    private fun learning() = ctx.getSharedPreferences(FullBackupManager.LEARNING_PREFS_NAME, Context.MODE_PRIVATE)

    @Test fun learnedFixesAndKeyPicturesRoundTrip() {
        learning().edit().putString("fixes", JSONObject().put("nosjjssjtsj", "nothing").put("teh", "the").toString()).commit()
        val pic = File(ctx.filesDir, "key_images").apply { mkdirs() }.let { File(it, "q_1.png") }
        Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFF2D55.toInt()) }
            .let { b -> pic.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        AppearanceStore(ctx).save(AppearanceConfig(customEnabled = true, perKey = mapOf("q" to KeyStyle(imagePath = pic.absolutePath, tint = 0xFF34C759.toInt()))))

        val original = pic.readBytes()
        val json = FullBackupManager.exportToJson(ctx)
        assertFalse("no phone paths in the file", pic.absolutePath in json)

        // Fresh install
        learning().edit().clear().commit()
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        File(ctx.filesDir, "key_images").deleteRecursively()

        FullBackupManager.importFromJson(ctx, json)
        val fixes = JSONObject(learning().getString("fixes", "{}")!!)
        assertEquals("nothing", fixes.getString("nosjjssjtsj"))
        assertEquals("the", fixes.getString("teh"))
        val q = AppearanceStore(ctx).load().perKey["q"]
        assertNotNull(q)
        assertEquals(0xFF34C759.toInt(), q!!.tint)
        val restored = File(q.imagePath!!)
        assertTrue("picture restored into app storage", restored.isFile && restored.parentFile!!.name == "key_images")
        assertTrue("same picture bytes", restored.readBytes().contentEquals(original))
    }

    @Test fun hostilePicturesAndFixesAreRejected() {
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        learning().edit().clear().commit()
        val crafted = JSONObject()
            .put("schema", FullBackupManager.SCHEMA_ID)
            .put("version", FullBackupManager.SCHEMA_VERSION)
            .put("learnedFixes", JSONObject().put("ok", "fine").put("x".repeat(500), "long").put("bad", 42).put("ctl", "a\u0000b"))
            .put("keyImages", JSONObject()
                .put("a", android.util.Base64.encodeToString("not a picture".toByteArray(), android.util.Base64.NO_WRAP))
                .put("../../evil", "%%%not base64%%%"))
            .toString()
        FullBackupManager.importFromJson(ctx, crafted, replaceExisting = true)
        val fixes = JSONObject(learning().getString("fixes", "{}")!!)
        assertEquals(setOf("ok"), fixes.keys().asSequence().toSet())
        assertNull("non-image bytes never become a key picture", AppearanceStore(ctx).load().perKey["a"]?.imagePath)
        assertTrue(File(ctx.filesDir, "key_images").listFiles().orEmpty().isEmpty())
    }
}
