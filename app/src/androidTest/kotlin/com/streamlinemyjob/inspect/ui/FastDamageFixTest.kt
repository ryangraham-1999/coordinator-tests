package com.streamlinemyjob.inspect.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.streamlinemyjob.inspect.TestHooks
import com.streamlinemyjob.inspect.core.FastMode
import com.streamlinemyjob.inspect.core.FastStep
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.photo.FakeShot
import com.streamlinemyjob.inspect.photo.TestDocumentsProvider
import com.streamlinemyjob.inspect.testdata.ImageGenerator
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.activate
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.container
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.launchHome
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.random
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.typeInto
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitForTag
import com.streamlinemyjob.inspect.ui.ScreenTestSupport.waitLabelled
import java.io.File
import kotlin.random.asKotlinRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S6.8 (designs/stage-6-fast-mode.md 4.5, 4.6, build step f): the Damage and Fix steps, the optional note, and Save. Worked examples: a finding with
 * two photos, a damage, a fix and a note; a finding with Skip, no fix and no photo; the buttons offered; a photo that fails to store.
 */
@RunWith(AndroidJUnit4::class)
class FastDamageFixTest {
    @get:Rule(order = 0)
    val compose = createEmptyComposeRule()

    // Closes the app before the compose rule tears down (see CloseAppRule).
    @get:Rule(order = 1)
    val closeApp = com.streamlinemyjob.inspect.ui.CloseAppRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun nav() = TestHooks.nav() ?: throw AssertionError("no navigation")
    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
    private fun route(): String? {
        var r: String? = null
        instrumentation.runOnMainSync { r = nav().currentDestination?.route }
        return r
    }
    private var before: Set<String> = emptySet()

    private fun pendingFiles(): List<File> =
        File(context.cacheDir, "pending").listFiles().orEmpty().flatMap { it.listFiles().orEmpty().toList() }.filter { it.name.endsWith(".jpg") }

    /** A fresh seed with every live area list on Interior (switched on), the photo folder set, and the Photo step open with [shots] photos taken, then Next to Which part?. */
    private fun openPart(test: String, shots: Int): ScreenWalk.World {
        File(context.cacheDir, "pending").deleteRecursively()
        val random = random("FastDamageFixTest.$test")
        val w = ScreenWalk.prepare(context, random)
        val repo = container.repository()
        repo.fastConfig().lists.filter { it.role == Role.AREA && !it.removed }.forEach {
            repo.setFastListStep(it.id, FastStep.INTERIOR.code)
            repo.setFastListOn(it.id, true)
        }
        repo.setWarnSameArea(false)
        // A generated seed's values have no fit rows: put every damage and fix on Interior so the step offers some.
        repo.fastConfig().let { c -> c.values.filter { v -> c.lists.any { it.id == v.listId && !it.removed && (it.role == Role.DAMAGE || it.role == Role.ACTION) } && !v.removed } }
            .forEach { repo.setFastValueFit(it.id, FastStep.INTERIOR.code, true) }
        TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
        TestHooks.setCameraPermission(true)
        val img = ImageGenerator.smooth(640, 480, random.asKotlinRandom())
        TestHooks.useFakeCamera(List(maxOf(shots, 1)) { FakeShot(img.width, img.height, img.pixels, 0) })
        launchHome()
        instrumentation.runOnMainSync { nav().navigate(Routes.fast(w.inspectionId)) }
        compose.waitForTag("fast-mode")
        instrumentation.runOnMainSync { nav().navigate(Routes.fastFinding(w.inspectionId, FastStep.INTERIOR.code)) }
        compose.waitForTag("pending-shutter")
        for (n in 1..shots) {
            compose.activate("pending-shutter")
            compose.waitLabelled("$n pending photos") { pendingFiles().size == n }
        }
        compose.activate("pending-next")
        compose.waitForTag("fast-part")
        before = repo.findingsForInspection(w.inspectionId).map { it.id }.toSet()
        return w
    }

    @Test
    fun aFindingWithTwoPhotosDamageFixAndNoteIsSavedWithoutADot() {
        val w = openPart("full", 2)
        val config = container.repository().fastConfig()
        val area = FastMode.areaOffer(FastStep.INTERIOR, config).buttons.first().value.id
        compose.activate("part:$area")
        compose.waitForTag("fast-damage")
        compose.waitLabelled("step 3 text") { count("fast-step-text") == 1 }
        val damage = FastMode.damageButtons(FastStep.INTERIOR, config)
        assertTrue("Interior offers damage types", damage.isNotEmpty())
        // Big enough, and only the fitting damage types.
        val minPx = 56 * context.resources.displayMetrics.density
        for (d in damage) assertTrue("damage ${d.id} tall enough", compose.waitForTag("damage:${d.id}").fetchSemanticsNode().size.height >= minPx - 1)
        for (v in config.values.filter { v -> damage.none { it.id == v.id } }) assertEquals(0, count("damage:${v.id}"))
        compose.waitForTag("fast-skip")
        compose.activate("damage:${damage.first().id}")
        compose.waitForTag("fast-fix")
        val fixes = FastMode.fixButtons(FastStep.INTERIOR, config)
        assertEquals(null, fixes.first().valueId)
        compose.waitForTag("fix:none")
        for (f in fixes.filter { it.valueId != null }) compose.waitForTag("fix:${f.valueId}")
        val fix = fixes.firstOrNull { it.valueId != null }
        compose.activate(if (fix == null) "fix:none" else "fix:${fix.valueId}")
        compose.typeInto("note-input", "scuffed edge")
        compose.activate("fast-save")
        compose.waitLabelled("back on the fast mode screen (now ${route()})") { route()?.startsWith("fast/") == true }
        val repo = container.repository()
        val saved = repo.findingsForInspection(w.inspectionId).first { it.id !in before }
        assertEquals(damage.first().id, saved.damageValueId)
        assertEquals(fix?.valueId, saved.actionValueId)
        assertEquals(fix == null, saved.noAction)
        assertNull(saved.dotX)
        assertNull(saved.dotY)
        assertEquals(2, repo.photoCount(saved.id))
        assertEquals("the stamp holds the damage", damage.first().id, repo.photosForFinding(saved.id).first().stampDamageId)
        assertEquals(listOf(0, 1), repo.photosForFinding(saved.id).map { it.position })
        assertTrue("pending photos deleted", pendingFiles().isEmpty())
    }

    @Test
    fun skipNoFixAndNoPhotoSavesActionNotChosen() {
        val w = openPart("skip", 0)
        val area = FastMode.areaOffer(FastStep.INTERIOR, container.repository().fastConfig()).buttons.first().value.id
        compose.activate("part:$area")
        compose.waitForTag("fast-damage")
        compose.activate("fast-skip")
        compose.waitForTag("fast-fix")
        compose.activate("fast-save")
        compose.waitLabelled("back on the fast mode screen (now ${route()})") { route()?.startsWith("fast/") == true }
        val repo = container.repository()
        val saved = repo.findingsForInspection(w.inspectionId).first { it.id !in before }
        assertNull(saved.damageValueId)
        assertNull(saved.actionValueId)
        assertFalse("not chosen, not No action", saved.noAction)
        assertEquals(0, repo.photoCount(saved.id))
    }

    @Test
    fun backGoesOneStepBackAndNoActionIsSaved() {
        val w = openPart("back", 0)
        val config = container.repository().fastConfig()
        val area = FastMode.areaOffer(FastStep.INTERIOR, config).buttons.first().value.id
        compose.activate("part:$area")
        compose.waitForTag("fast-damage")
        compose.activate("nav-back")
        compose.waitForTag("fast-part")
        compose.activate("part:$area")
        compose.waitForTag("fast-damage")
        compose.activate("fast-skip")
        compose.waitForTag("fast-fix")
        compose.activate("nav-back")
        compose.waitForTag("fast-damage")
        compose.activate("fast-skip")
        compose.activate("fix:none")
        compose.activate("fast-save")
        compose.waitLabelled("back on the fast mode screen (now ${route()})") { route()?.startsWith("fast/") == true }
        val saved = container.repository().findingsForInspection(w.inspectionId).first { it.id !in before }
        assertTrue("No action chosen on purpose", saved.noAction)
    }

    @Test
    fun aPhotoThatCannotBeStoredKeepsTheFindingAndTheRestPendingAndTryAgainSavesThem() {
        val w = openPart("retry", 2)
        val area = FastMode.areaOffer(FastStep.INTERIOR, container.repository().fastConfig()).buttons.first().value.id
        compose.activate("part:$area")
        compose.waitForTag("fast-damage")
        compose.activate("fast-skip")
        compose.waitForTag("fast-fix")
        // With no photo folder, the finding saves and each photo is refused.
        TestHooks.clearPhotoFolder()
        compose.activate("fast-save")
        compose.waitLabelled("an error and Try again") { count("fast-save") == 1 && container.repository().findingsForInspection(w.inspectionId).any { it.id !in before } }
        val repo = container.repository()
        val saved = repo.findingsForInspection(w.inspectionId).first { it.id !in before }
        compose.waitLabelled("still on the Fix step") { count("fast-fix") == 1 }
        assertEquals(0, repo.photoCount(saved.id))
        assertEquals("both photos still pending", 2, pendingFiles().size)
        TestHooks.usePhotoFolder(TestDocumentsProvider.treeUri(context, sub = "Photos/Coordinator"))
        compose.activate("fast-save")
        compose.waitLabelled("back on the fast mode screen (now ${route()})") { route()?.startsWith("fast/") == true }
        assertEquals(2, repo.photoCount(saved.id))
        assertEquals("one finding, not two", 1, repo.findingsForInspection(w.inspectionId).count { it.id !in before })
        assertTrue(pendingFiles().isEmpty())
    }
}
