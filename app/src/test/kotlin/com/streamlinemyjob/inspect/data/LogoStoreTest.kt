package com.streamlinemyjob.inspect.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.streamlinemyjob.inspect.core.ThemeSettings
import com.streamlinemyjob.inspect.theme.LogoStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt

/** designs/stage-4-home-and-theme.md 4.3 and section 6 `LogoStoreTest`: sizes, aspect, transparency, refusals that change nothing, replacement order, the default logo. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LogoStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val random = TestRandom.forTest(LogoStoreTest::class.java.name)
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private class World(val t: TestDb, val store: LogoStore, val dir: File) : AutoCloseable {
        val repo get() = t.repo
        override fun close() = t.close()
    }

    private fun world(): World {
        val t = TestDb(ConfirmedSeed.text)
        val dir = File(tmp.newFolder(), "theme")
        val repo = Repository(t.db, t.clock, t.drawing, null, dir)
        return World(t, LogoStore(dir, context.contentResolver) { repo }, dir)
    }

    /** A PNG of [w] x [h] pixels: a random colour pattern, with the top left pixel fully transparent. */
    private fun picture(w: Int, h: Int, seed: Long = random.nextLong()): Uri {
        val r = Random(seed)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val a = Color.rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256))
        val b = Color.rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256))
        for (y in 0 until h step maxOf(1, h / 50)) for (x in 0 until w step maxOf(1, w / 50)) bitmap.setPixel(x, y, if ((x / 7 + y / 7) % 2 == 0) a else b)
        bitmap.setPixel(0, 0, Color.TRANSPARENT)
        val file = tmp.newFile("pic-${w}x$h-${r.nextInt()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }

    private fun decode(dir: File, name: String): Bitmap = BitmapFactory.decodeFile(File(dir, name).path)

    private fun files(dir: File): List<String> = dir.list()?.sorted().orEmpty()

    private fun rows(w: World) = w.t.db.appSettingDao().all().filter { it.key in ThemeSettings.KEYS }.associate { it.key to it.value }

    @Test fun storedLongestSideIsTheSmallerOfNAnd1024AndAspectIsKept() {
        for (n in listOf(64, 1024, 1025, 3000)) {
            val w = world()
            w.use {
                val other = 20 + random.nextInt(n - 19)
                for ((pw, ph) in listOf(n to other, other to n)) {
                    val result = w.store.save(picture(pw, ph))
                    assertTrue("n=$n ${pw}x$ph: $result", result is Ok)
                    val name = (result as Ok).value
                    assertEquals(name, w.repo.theme().logo)
                    val stored = decode(w.dir, name)
                    assertEquals("longest side of ${pw}x$ph", minOf(n, 1024), maxOf(stored.width, stored.height))
                    val scale = minOf(n, 1024).toDouble() / n
                    assertTrue("width ${stored.width} of ${pw}x$ph", abs(stored.width - pw * scale) <= 1.0)
                    assertTrue("height ${stored.height} of ${pw}x$ph", abs(stored.height - ph * scale) <= 1.0)
                    assertEquals("one file kept", listOf(name), files(w.dir))
                }
            }
        }
    }

    @Test fun aWideThinLogoKeepsItsShape() {
        val w = world()
        w.use {
            val name = (w.store.save(picture(2000, 10)) as Ok).value
            val stored = decode(w.dir, name)
            assertEquals(1024, stored.width)
            assertEquals(5, stored.height)
        }
    }

    @Test fun transparencyIsKept() {
        val w = world()
        w.use {
            val name = (w.store.save(picture(300, 200)) as Ok).value
            val stored = decode(w.dir, name)
            assertTrue(stored.hasAlpha())
            assertEquals(0, Color.alpha(stored.getPixel(0, 0)))
        }
    }

    private fun assertRefusalChangesNothing(w: World, uri: Uri, code: String) {
        val before = rows(w)
        val filesBefore = files(w.dir)
        val result = w.store.save(uri)
        assertTrue("$result", result is Refused)
        assertEquals(code, (result as Refused).code)
        assertEquals(before, rows(w))
        assertEquals(filesBefore, files(w.dir))
    }

    @Test fun refusalsLeaveTheOldLogoAndSettingAsTheyWere() {
        val w = world()
        w.use {
            val old = (w.store.save(picture(200, 100)) as Ok).value
            // 63 pixels across: too small
            assertRefusalChangesNothing(w, picture(63, 40), RepoCodes.LOGO_TOO_SMALL)
            assertRefusalChangesNothing(w, picture(10, 63), RepoCodes.LOGO_TOO_SMALL)
            // 20,000,001 bytes: too big (the limit is on the bytes, whatever they hold)
            val big = tmp.newFile("big.bin").also { f -> f.outputStream().use { o -> val chunk = ByteArray(1_000_000) { 7 }; repeat(20) { o.write(chunk) }; o.write(7) } }
            assertEquals(20_000_001L, big.length())
            assertRefusalChangesNothing(w, Uri.fromFile(big), RepoCodes.LOGO_TOO_BIG)
            // not a picture
            val junk = tmp.newFile("junk.png").also { it.writeBytes(ByteArray(5000) { i -> (i * 31).toByte() }) }
            assertRefusalChangesNothing(w, Uri.fromFile(junk), RepoCodes.LOGO_BAD)
            val empty = tmp.newFile("empty.png")
            assertRefusalChangesNothing(w, Uri.fromFile(empty), RepoCodes.LOGO_BAD)
            // a picture that cannot be opened at all
            assertRefusalChangesNothing(w, Uri.fromFile(File(tmp.root, "nothing-here.png")), RepoCodes.LOGO_BAD)
            assertEquals(old, w.repo.theme().logo)
            assertEquals(listOf(old), files(w.dir))
            // exactly 64 across is fine
            assertTrue(w.store.save(picture(64, 20)) is Ok)
        }
    }

    @Test fun aNewLogoDeletesTheOldFileOnlyAfterTheNewOneIsInPlace() {
        val w = world()
        w.use {
            val first = (w.store.save(picture(100, 100)) as Ok).value
            // The setting is changed after the new file exists and before the old one goes: watch the theme state callback.
            val seen = mutableListOf<List<String>>()
            val store = LogoStore(w.dir, context.contentResolver) {
                Repository(w.t.db, w.t.clock, w.t.drawing, null, w.dir) { s -> seen += files(w.dir) + "setting=${s.logo}" }
            }
            val second = (store.save(picture(120, 80)) as Ok).value
            assertTrue(first != second)
            assertEquals(1, seen.size)
            assertTrue("both files exist when the setting changes: ${seen[0]}", seen[0].containsAll(listOf(first, second, "setting=$second")))
            assertEquals(listOf(second), files(w.dir))
            assertEquals(second, w.repo.theme().logo)
        }
    }

    @Test fun useDefaultClearsTheSettingAndDeletesTheFile() {
        val w = world()
        w.use {
            val name = (w.store.save(picture(100, 100)) as Ok).value
            assertNotNull(w.store.load(name))
            assertTrue(w.store.clear() is Ok)
            assertNull(w.repo.theme().logo)
            assertEquals(emptyList<String>(), files(w.dir))
            assertTrue("clearing again is fine", w.store.clear() is Ok)
        }
    }

    @Test fun aMissingOrBrokenStoredFileLoadsTheDefaultAndDataCheckSaysSo() {
        val w = world()
        w.use {
            assertNull("no setting: the default logo", w.store.load(null))
            val name = (w.store.save(picture(100, 100)) as Ok).value
            assertNotNull(w.store.load(name))
            assertEquals(emptyList<Violation>(), DataCheck.run(w.t.db, w.t.drawing, null) { w.store.readable(it) })
            File(w.dir, name).writeBytes(ByteArray(300) { 3 })
            assertNull("broken bytes: the default logo", w.store.load(name))
            assertEquals("IC_THEME_VALUE theme_logo", DataCheck.run(w.t.db, w.t.drawing, null) { w.store.readable(it) }.single().toString())
            File(w.dir, name).delete()
            assertNull("missing file: the default logo", w.store.load(name))
            assertEquals("IC_THEME_VALUE theme_logo", DataCheck.run(w.t.db, w.t.drawing, null) { w.store.readable(it) }.single().toString())
            assertFalse(w.store.readable("logo-00000000-0000-0000-0000-000000000000.png"))
        }
    }
}
