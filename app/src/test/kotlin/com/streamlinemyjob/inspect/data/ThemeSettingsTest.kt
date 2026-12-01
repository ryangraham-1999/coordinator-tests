package com.streamlinemyjob.inspect.data

import com.streamlinemyjob.inspect.core.Codes
import com.streamlinemyjob.inspect.core.ThemeColours
import com.streamlinemyjob.inspect.core.ThemeMode
import com.streamlinemyjob.inspect.core.ThemeSettings
import com.streamlinemyjob.inspect.core.ThemeSettings.Accent
import com.streamlinemyjob.inspect.testdata.ThemeGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** designs/stage-4-home-and-theme.md 4.5 and section 6 "ThemeSettingsTest" (worked examples 1-3, refusals, restart, reset, `IC_THEME_VALUE`). */
@RunWith(RobolectricTestRunner::class)
class ThemeSettingsTest {
    @get:Rule val dir = TemporaryFolder()
    private val random = TestRandom.forTest(ThemeSettingsTest::class.java.name)

    private class World(val t: TestDb, val repo: Repository, val logoDir: java.io.File, val seen: MutableList<ThemeSettings>)

    private fun world(): World {
        val t = TestDb(ConfirmedSeed.text)
        val seen = mutableListOf<ThemeSettings>()
        val logoDir = dir.newFolder()
        return World(t, Repository(t.db, t.clock, t.drawing, null, logoDir) { seen += it }, logoDir, seen)
    }

    private fun rows(w: World) = w.t.db.appSettingDao().all().filter { it.key in ThemeSettings.KEYS }.associate { it.key to it.value }

    @Test fun example1FreshApp() {
        val w = world()
        w.t.use {
            assertEquals(ThemeSettings(), w.repo.theme())
            assertEquals(ThemeMode.SYSTEM, w.repo.theme().mode)
            assertEquals(0x1565C0, w.repo.theme().primary)
            assertEquals(0x37474F, w.repo.theme().secondary)
            assertEquals(null, w.repo.theme().company)
            assertEquals(null, w.repo.theme().logo)
            assertTrue(rows(w).isEmpty())
        }
    }

    @Test fun example2CompanyName() {
        val w = world()
        w.t.use {
            assertEquals("Shelbourne Motors", (w.repo.setCompany("  Shelbourne   Motors ") as Ok).value)
            assertEquals("Shelbourne Motors", w.repo.theme().company)
            assertEquals("Shelbourne Motors", w.seen.last().company)
            val before = rows(w)
            val refused = w.repo.setCompany("x".repeat(41)) as Refused
            assertEquals("COMPANY_TOO_LONG", refused.code)
            assertEquals("41", refused.detail)
            assertEquals(before, rows(w))
            assertEquals("Shelbourne Motors", w.repo.theme().company)
            val ctrl = w.repo.setCompany("Bad\u0007Name") as Refused
            assertEquals(Codes.COMPANY_BAD_CHAR, ctrl.code)
            assertEquals(before, rows(w))
            w.repo.setCompany("   ")
            assertFalse(ThemeSettings.COMPANY in rows(w))
            assertEquals(null, w.repo.theme().company)
            // exactly 40 code points, with one outside the BMP, is fine
            val forty = "😀".repeat(40)
            assertEquals(forty, (w.repo.setCompany(forty) as Ok).value)
        }
    }

    @Test fun example3PlantedBadValueReadsAsDefaultAndDataCheckReportsIt() {
        val w = world()
        w.t.use {
            w.t.exec("INSERT INTO app_setting(`key`, value) VALUES ('theme_primary', '#12345')")
            assertEquals(0x1565C0, w.repo.theme().primary)
            assertEquals(listOf(ThemeSettings.PRIMARY), w.repo.badThemeKeys())
            val v = w.t.check()
            assertEquals(listOf(DataCheck.IC_THEME_VALUE to listOf("theme_primary")), v.map { it.code to it.ids })
        }
    }

    @Test fun anUnknownModeReadsAsSystemAndIsReported() {
        val w = world()
        w.t.use {
            w.t.exec("INSERT INTO app_setting(`key`, value) VALUES ('theme_mode', 'night')")
            assertEquals(ThemeMode.SYSTEM, w.repo.theme().mode)
            assertEquals(listOf(DataCheck.IC_THEME_VALUE to listOf("theme_mode")), w.t.check().map { it.code to it.ids })
        }
    }

    @Test fun everyBadValueReadsAsTheDefaultNeverACrash() {
        val bad = mapOf(
            "theme_mode" to "", "theme_primary" to "1565C0", "theme_secondary" to "#f57c00", "theme_company" to "x".repeat(41),
            "theme_logo" to "logo-1.png",
        )
        for ((k, v) in bad) {
            val read = ThemeSettings.from(mapOf(k to v))
            assertEquals(k, listOf(k), read.badKeys)
            assertEquals(ThemeSettings(), read.settings)
        }
        // a bad entry of theme_custom is left out and the rest kept
        val c = ThemeSettings.from(mapOf("theme_custom" to "#112233,nope,#1565C0,#445566,#112233"))
        assertEquals(listOf(0x112233, 0x445566), c.settings.custom)
        assertTrue(c.badKeys.isEmpty())
    }

    @Test fun badColoursAreRefusedAndLeaveTheRowsAlone() {
        val w = world()
        w.t.use {
            w.repo.setAccent(Accent.PRIMARY, "#2E7D32")
            val before = rows(w)
            for (text in listOf("#156", "256, 0, 0", "blue", "")) {
                val r = w.repo.setAccent(Accent.SECONDARY, text) as Refused
                assertEquals("COLOUR_BAD", r.code)
                assertEquals(before, rows(w))
            }
        }
    }

    @Test fun typedColoursAreStoredAsUpperCaseHexAndCustomColoursAreRemembered() {
        val w = world()
        w.t.use {
            assertEquals(0x112233, (w.repo.setAccent(Accent.PRIMARY, "rgb(17, 34, 51)") as Ok).value)
            assertEquals("#112233", rows(w)[ThemeSettings.PRIMARY])
            w.repo.setAccent(Accent.SECONDARY, "aabbcc")
            w.repo.setAccent(Accent.PRIMARY, "#2E7D32") // a swatch: not remembered
            assertEquals(listOf(0xAABBCC, 0x112233), w.repo.theme().custom)
            repeat(10) { w.repo.setAccent(Accent.PRIMARY, "#0000%02X".format(it + 1)) }
            assertEquals(ThemeSettings.CUSTOM_MAX, w.repo.theme().custom.size)
            assertEquals(0x00000A, w.repo.theme().custom.first())
        }
    }

    @Test fun randomThemesSurviveARestart() {
        repeat(40) {
            val w = world()
            w.t.use {
                val g = ThemeGenerator.generate(random)
                w.repo.setThemeMode(g.mode)
                w.repo.setAccent(Accent.PRIMARY, ThemeColours.formatHex(g.primary))
                w.repo.setAccent(Accent.SECONDARY, ThemeColours.formatRgb(g.secondary))
                g.company?.let { c -> assertTrue(w.repo.setCompany(c) is Ok) }
                g.logo?.let { assertTrue(w.repo.setLogo(it) is Ok) }
                val expectedCustom = ThemeSettings.withCustom(ThemeSettings.withCustom(emptyList(), g.primary), g.secondary)
                val restarted = Repository(w.t.db, w.t.clock, w.t.drawing, null, w.logoDir).theme()
                assertEquals(g.copy(custom = expectedCustom), restarted)
                assertEquals(restarted, w.seen.last())
                assertTrue(w.t.check().isEmpty())
            }
        }
    }

    @Test fun resetThemeDeletesTheRowsAndTheLogoFile() {
        val w = world()
        w.t.use {
            w.repo.setThemeMode(ThemeMode.DARK)
            w.repo.setAccent(Accent.PRIMARY, "#112233")
            w.repo.setCompany("Acme")
            val name = "logo-123e4567-e89b-12d3-a456-426614174000.png"
            w.repo.setLogo(name)
            java.io.File(w.logoDir, name).writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(rows(w).keys.containsAll(listOf("theme_mode", "theme_primary", "theme_company", "theme_logo", "theme_custom")))
            assertTrue(w.repo.resetTheme() is Ok)
            assertTrue(rows(w).isEmpty())
            assertEquals(0, w.logoDir.listFiles()!!.size)
            assertEquals(ThemeSettings(), w.seen.last())
        }
    }

    @Test fun aBadLogoNameIsRefused() {
        val w = world()
        w.t.use {
            assertEquals("LOGO_BAD", (w.repo.setLogo("../../etc/passwd") as Refused).code)
            assertTrue(rows(w).isEmpty())
        }
    }
}
