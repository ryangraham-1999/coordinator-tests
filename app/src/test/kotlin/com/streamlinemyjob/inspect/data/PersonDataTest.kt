package com.streamlinemyjob.inspect.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.streamlinemyjob.inspect.core.Codes
import com.streamlinemyjob.inspect.core.People
import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.testdata.Mutation
import com.streamlinemyjob.inspect.testdata.PeopleGenerator
import com.streamlinemyjob.inspect.testdata.PortPerson
import com.streamlinemyjob.inspect.testdata.PortResult
import com.streamlinemyjob.inspect.testdata.SeedGenerator
import com.streamlinemyjob.inspect.testdata.Snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Stage 3 design 4.5, 4.10, section 6 (`PersonDataTest`, S3.4): the people and who-does-what data through the Repository.
 * 4.5's worked example step by step; the generator plus 300 random moves (add, link, unlink, set default, edit, delete,
 * remove and restore an action) with `DataCheck` clean and the default rules true after each; each refusal leaves the snapshot
 * unchanged; `importPeople` re-checks duplicates and is all or nothing; a database reopened from its file reads back the same;
 * one planted fault per new `IC_*` code reported alone. Runs on the confirmed seed and on a generated seed with `Mutation.apply`.
 */
@RunWith(RobolectricTestRunner::class)
class PersonDataTest {
    private val random = TestRandom.forTest(PersonDataTest::class.java.name)
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun <T> Result<T>.ok(): T = if (this is Ok<T>) value else error("expected Ok, got $this")

    private fun fields(name: String, phone: String? = null, email: String? = null, internal: Boolean? = true) =
        PersonFields(name, null, null, phone, email, internal)

    private fun TestDb.person(name: String, vararg actions: String, internal: Boolean? = true): String =
        repo.addPerson(fields(name, internal = internal), actions.toSet(), confirmedSameName = false).ok()

    private enum class Seed { CONFIRMED, GENERATED }

    /** A database on the confirmed seed or on a generated seed with the standard mutation, with at least 3 active actions. */
    private fun db(seed: Seed): TestDb {
        if (seed == Seed.CONFIRMED) return TestDb(ConfirmedSeed.text)
        while (true) {
            val seedText = SeedGenerator.generate(random, ConfirmedSeed.listNames)
            val t = TestDb(seedText)
            Mutation.apply(random, RepositoryAdapter(t.db, t.drawing))
            if (t.activeValues(Role.ACTION).size >= 3) return t
            t.close()
        }
    }

    private fun TestDb.assertClean(what: String) = assertEquals("$what: DataCheck", emptyList<Violation>(), check())

    @Test
    fun anExternalEntryWithNoNameTakesItsCompanyNameAndAnInternalOneIsRefused() {
        db(Seed.CONFIRMED).use { t ->
            val id = t.repo.addPerson(PersonFields("  ", "Bodywork (Newry)", "Debbie, Sam", "02838324013", null, false), emptySet(), false).ok()
            val saved = t.repo.person(id)!!
            assertEquals(listOf("Bodywork (Newry)", "Bodywork (Newry)", "Debbie, Sam"), listOf(saved.name, saved.jobTitle, saved.does))
            val refused = t.repo.addPerson(PersonFields("", "Kerr Dents", null, null, null, true), emptySet(), false)
            assertEquals(Codes.PERSON_NAME_EMPTY, (refused as Refused).code)
            val noCompany = t.repo.addPerson(PersonFields("", null, null, null, null, false), emptySet(), false)
            assertEquals(Codes.PERSON_NAME_EMPTY, (noCompany as Refused).code)
            t.assertClean("company-only entry")
        }
    }

    @Test
    fun theWhatsappSwitchIsOffByDefaultAndIsKeptThroughAddAndEdit() {
        db(Seed.CONFIRMED).use { t ->
            val plain = t.person("Plain Pat")
            assertEquals(false, t.repo.person(plain)!!.whatsapp)
            val id = t.repo.addPerson(PersonFields("Wa Wendy", null, null, "07700 900123", null, true, whatsapp = true), emptySet(), false).ok()
            assertEquals(true, t.repo.person(id)!!.whatsapp)
            t.repo.editPerson(id, PersonFields("Wa Wendy", null, null, "07700 900123", null, true, whatsapp = false), emptySet(), false).ok()
            assertEquals(false, t.repo.person(id)!!.whatsapp)
            t.repo.editPerson(id, PersonFields("Wa Wendy", "Ltd", null, "07700 900123", null, true, whatsapp = true), emptySet(), false).ok()
            assertEquals(listOf("Ltd", true), t.repo.person(id)!!.let { listOf(it.jobTitle, it.whatsapp) })
            t.assertClean("whatsapp switch")
        }
    }

    // ---- 4.5's worked example, call by call ----

    /** (position, default) of every contractor of [action], in the order `contractorsFor` gives them, by person name. */
    private fun TestDb.state(action: String): List<Triple<String, Int, Boolean>> =
        repo.contractorsFor(action).map { Triple(it.person.name, it.position, it.isDefault) }

    @Test
    fun theWorkedExampleStepByStep() {
        db(Seed.CONFIRMED).use { t ->
            val actions = t.activeValues(Role.ACTION)
            val a = actions[0].id
            val v = actions[1].id
            val j = t.person("Joe")
            val m = t.person("Mary")
            val p = t.person("Pat")
            val k = t.person("Kim")
            val l = t.person("Lee")
            // 1. link A to J, M, P in turn: positions 0, 1, 2, and the first is the default.
            t.repo.linkContractor(a, j).ok()
            assertEquals(listOf(Triple("Joe", 0, true)), t.state(a))
            t.repo.linkContractor(a, m).ok()
            t.repo.linkContractor(a, p).ok()
            assertEquals(listOf(Triple("Joe", 0, true), Triple("Mary", 1, false), Triple("Pat", 2, false)), t.state(a))
            t.assertClean("step 1")
            // 2. P becomes the default; positions do not move.
            t.repo.setDefaultContractor(a, p).ok()
            assertEquals(listOf(Triple("Pat", 2, true), Triple("Joe", 0, false), Triple("Mary", 1, false)), t.state(a))
            assertEquals("the stored positions are unchanged", listOf("Joe" to 0, "Mary" to 1, "Pat" to 2),
                t.db.contractorDao().forAction(a).map { t.db.personDao().get(it.personId)!!.name to it.position })
            t.assertClean("step 2")
            // 3. P leaves: J (position 0) is promoted.
            assertEquals(Promotion(a, j), t.repo.unlinkContractor(a, p).ok())
            assertEquals(listOf(Triple("Joe", 0, true), Triple("Mary", 1, false)), t.state(a))
            t.assertClean("step 3")
            // 4. J is deleted: M becomes position 0 and is promoted, then J's row goes.
            assertEquals(listOf(Promotion(a, m)), t.repo.deletePerson(j).ok())
            assertNull(t.repo.person(j))
            assertEquals(listOf(Triple("Mary", 0, true)), t.state(a))
            t.assertClean("step 4")
            // 5. M leaves: A has no links, and no promotion.
            assertNull(t.repo.unlinkContractor(a, m).ok())
            assertEquals(emptyList<Triple<String, Int, Boolean>>(), t.state(a))
            assertTrue(a in t.repo.actionsWithNoContractor().map { it.actionId })
            t.assertClean("step 5")
            // 6. V is removed while it has K (default) and L; it is not in "no contractor" and is listed removed.
            t.repo.linkContractor(v, k).ok()
            t.repo.linkContractor(v, l).ok()
            t.repo.removeValue(v).ok()
            assertTrue(v !in t.repo.actionsWithNoContractor().map { it.actionId })
            val removed = t.repo.whoDoesWhat().single { it.removed }
            assertEquals(v, removed.actionId)
            assertEquals(listOf("Kim" to true, "Lee" to false), removed.contractors.map { it.person.name to it.isDefault })
            assertEquals(Refused(RepoCodes.VALUE_REMOVED, v), t.repo.linkContractor(v, m))
            t.assertClean("step 6")
            // Restoring V shows it again with K default and L.
            t.repo.restoreValue(v).ok()
            val back = t.repo.whoDoesWhat().single { it.actionId == v }
            assertEquals(false, back.removed)
            assertEquals(listOf("Kim" to true, "Lee" to false), back.contractors.map { it.person.name to it.isDefault })
            assertTrue("no removed action is listed any more", t.repo.whoDoesWhat().none { it.removed })
            t.assertClean("after the restore")
        }
    }

    // ---- refusals ----

    private fun refusedLeavesSnapshot(t: TestDb, what: String, code: String, call: () -> Result<*>) {
        val before = t.snapshot()
        val r = call()
        assertTrue("$what: expected Refused, got $r", r is Refused)
        assertEquals("$what: code", code, (r as Refused).code)
        Snapshot.assertSame(before, t.snapshot(), "$what: a refused call changed the database")
        t.assertClean(what)
    }

    @Test
    fun everyRefusalLeavesTheSnapshotUnchanged() {
        db(Seed.CONFIRMED).use { t ->
            val actions = t.activeValues(Role.ACTION)
            val a = actions[0].id
            val b = actions[1].id
            val joe = t.person("Joe", a)
            val mary = t.person("Mary", a, b)
            t.repo.removeValue(actions[2].id).ok()
            val removedAction = actions[2].id
            val damage = t.activeValues(Role.DAMAGE).first().id
            val ok = fields("Zed", phone = "07700 900123", internal = true)

            refusedLeavesSnapshot(t, "empty name", Codes.PERSON_NAME_EMPTY) { t.repo.addPerson(ok.copy(name = "  "), emptySet(), false) }
            refusedLeavesSnapshot(t, "long name", Codes.PERSON_NAME_TOO_LONG) { t.repo.addPerson(ok.copy(name = "A".repeat(61)), emptySet(), false) }
            refusedLeavesSnapshot(t, "bad phone", Codes.PHONE_BAD_CHAR) { t.repo.addPerson(ok.copy(phone = "07700 abc"), emptySet(), false) }
            refusedLeavesSnapshot(t, "short phone", Codes.PHONE_TOO_SHORT) { t.repo.addPerson(ok.copy(phone = "12"), emptySet(), false) }
            refusedLeavesSnapshot(t, "bad email", Codes.EMAIL_BAD) { t.repo.addPerson(ok.copy(email = "joe@localhost"), emptySet(), false) }
            // Neither Internal nor External picked: refused after the field rules (so a bad phone still wins).
            refusedLeavesSnapshot(t, "kind not picked", RepoCodes.PERSON_KIND_NOT_PICKED) { t.repo.addPerson(ok.copy(internal = null), emptySet(), false) }
            refusedLeavesSnapshot(t, "field rule before kind", Codes.PHONE_BAD_CHAR) { t.repo.addPerson(ok.copy(internal = null, phone = "x"), emptySet(), false) }
            refusedLeavesSnapshot(t, "same name", RepoCodes.SAME_NAME_UNCONFIRMED) { t.repo.addPerson(ok.copy(name = "  JOE "), emptySet(), false) }
            refusedLeavesSnapshot(t, "removed action ticked", RepoCodes.VALUE_REMOVED) { t.repo.addPerson(ok, setOf(removedAction), false) }
            refusedLeavesSnapshot(t, "unknown action ticked", RepoCodes.NOT_FOUND) { t.repo.addPerson(ok, setOf("no-such-action"), false) }
            refusedLeavesSnapshot(t, "damage value ticked", RepoCodes.ROLE_MISMATCH) { t.repo.addPerson(ok, setOf(damage), false) }
            refusedLeavesSnapshot(t, "a good tick with a bad one", RepoCodes.VALUE_REMOVED) { t.repo.addPerson(ok, setOf(a, removedAction), false) }

            refusedLeavesSnapshot(t, "edit unknown person", RepoCodes.NOT_FOUND) { t.repo.editPerson("nobody", ok, emptySet(), false) }
            refusedLeavesSnapshot(t, "edit to another's name", RepoCodes.SAME_NAME_UNCONFIRMED) { t.repo.editPerson(joe, ok.copy(name = "mary"), setOf(a), false) }
            refusedLeavesSnapshot(t, "edit kind not picked", RepoCodes.PERSON_KIND_NOT_PICKED) { t.repo.editPerson(joe, ok.copy(name = "Joe", internal = null), setOf(a), false) }
            refusedLeavesSnapshot(t, "edit ticking a removed action", RepoCodes.VALUE_REMOVED) { t.repo.editPerson(joe, ok.copy(name = "Joe"), setOf(a, removedAction), false) }
            refusedLeavesSnapshot(t, "delete unknown person", RepoCodes.NOT_FOUND) { t.repo.deletePerson("nobody") }

            refusedLeavesSnapshot(t, "link unknown action", RepoCodes.NOT_FOUND) { t.repo.linkContractor("no-such-action", joe) }
            refusedLeavesSnapshot(t, "link unknown person", RepoCodes.NOT_FOUND) { t.repo.linkContractor(a, "nobody") }
            refusedLeavesSnapshot(t, "link to a damage value", RepoCodes.ROLE_MISMATCH) { t.repo.linkContractor(damage, joe) }
            refusedLeavesSnapshot(t, "link to a removed action", RepoCodes.VALUE_REMOVED) { t.repo.linkContractor(removedAction, joe) }
            refusedLeavesSnapshot(t, "link twice", RepoCodes.CONTRACTOR_LINKED) { t.repo.linkContractor(a, joe) }
            refusedLeavesSnapshot(t, "unlink a link that is not there", RepoCodes.CONTRACTOR_NOT_LINKED) { t.repo.unlinkContractor(b, joe) }
            refusedLeavesSnapshot(t, "unlink unknown person", RepoCodes.NOT_FOUND) { t.repo.unlinkContractor(a, "nobody") }
            refusedLeavesSnapshot(t, "default of a person not linked", RepoCodes.CONTRACTOR_NOT_LINKED) { t.repo.setDefaultContractor(b, joe) }
            refusedLeavesSnapshot(t, "default of unknown action", RepoCodes.NOT_FOUND) { t.repo.setDefaultContractor("no-such-action", mary) }

            // Setting the one who is already the default is Ok and changes nothing.
            val before = t.snapshot()
            t.repo.setDefaultContractor(a, joe).ok()
            Snapshot.assertSame(before, t.snapshot(), "setting the current default")
        }
    }

    // ---- editing and deleting ----

    @Test
    fun anEditMakesTheLinksEqualTheTicksAndLeavesALinkToARemovedActionAlone() {
        db(Seed.CONFIRMED).use { t ->
            val actions = t.activeValues(Role.ACTION)
            val (a, b, c) = actions.take(3).map { it.id }
            val joe = t.person("Joe", a, b)
            val mary = t.person("Mary", a)
            t.repo.removeValue(c).ok()
            t.repo.linkContractor(c, mary).let { assertEquals(RepoCodes.VALUE_REMOVED, (it as Refused).code) }
            // A link to an action that is removed later stays through an edit that does not mention it.
            val x = actions[3].id
            t.repo.linkContractor(x, joe).ok()
            t.repo.removeValue(x).ok()
            val createdAt = t.repo.person(joe)!!.createdAt
            t.clock.instant()
            // Untick A (Joe is its default: Mary is promoted), keep B, tick nothing new; the link to X is not shown and stays.
            val promotions = t.repo.editPerson(joe, PersonFields("  Joe   Bloggs ", "Valeter", null, "07700 900123", "joe@example.com", false), setOf(b), false).ok()
            assertEquals(listOf(Promotion(a, mary)), promotions)
            val p = t.repo.person(joe)!!
            assertEquals("Joe Bloggs", p.name); assertEquals("joe bloggs", p.nameKey); assertEquals("Valeter", p.jobTitle)
            assertEquals(false, p.internal)
            assertEquals("created_at is kept", createdAt, p.createdAt)
            assertTrue("updated_at moved", p.updatedAt > createdAt)
            assertEquals(setOf(b, x), t.repo.actionsFor(joe).map { it.actionId }.toSet())
            assertTrue(t.repo.actionsFor(joe).single { it.actionId == x }.removed)
            assertEquals(listOf("Mary" to true), t.state(a).map { it.first to it.third })
            // Tick C is refused (removed); tick A again links Joe after Mary, not as default.
            t.repo.editPerson(joe, fields("Joe Bloggs", internal = false), setOf(a, b), false).ok()
            assertEquals(listOf(Triple("Mary", 0, true), Triple("Joe Bloggs", 1, false)), t.state(a))
            t.assertClean("after the edits")
            // A person may keep their own name on edit without confirming.
            t.repo.editPerson(joe, fields("JOE BLOGGS", internal = false), setOf(a, b), false).ok()
        }
    }

    @Test
    fun deletingAPersonUnlinksThemWithPromotionsAndCountsSayWhatItWillDo() {
        db(Seed.CONFIRMED).use { t ->
            val (a, b, c) = t.activeValues(Role.ACTION).take(3).map { it.id }
            val joe = t.person("Joe", a, b, c)
            val mary = t.person("Mary", a)
            val pat = t.person("Pat", b)
            t.repo.setDefaultContractor(c, joe).ok()
            val counts = t.repo.countsForPerson(joe)
            assertEquals(listOf(a, b, c), counts.actions.map { it.actionId })
            // Joe is default on A, B and C; Mary takes A, Pat takes B, and C has no one left: no promotion for it.
            assertEquals(listOf(Promotion(a, mary), Promotion(b, pat)), counts.promotions)
            val made = t.repo.deletePerson(joe).ok()
            assertEquals(counts.promotions, made)
            assertTrue("C has no one left and is reported", c in t.repo.actionsWithNoContractor().map { it.actionId })
            assertEquals(listOf(Triple("Mary", 0, true)), t.state(a))
            assertEquals(listOf(Triple("Pat", 0, true)), t.state(b))
            t.assertClean("after the delete")
        }
    }

    // ---- importPeople ----

    @Test
    fun importPeopleAddsTheNewOnesAndRechecksDuplicatesAgainstTheDatabaseAsItIsNow() {
        db(Seed.CONFIRMED).use { t ->
            val a = t.activeValues(Role.ACTION).first().id
            val existing = t.repo.addPerson(fields("John Smith", phone = "07700 900123"), setOf(a), false).ok()
            val rows = listOf(
                fields("john  smith", phone = "07700 900 123"),       // already in the phone book (same name, same digits)
                fields("John Smith", phone = "07700 900999"),         // added: same name, different number
                fields("John Smith", phone = "07700 900999"),         // repeated by the row above
                fields("Pat Doyle", email = "Pat@Example.com", internal = false),
                fields("PAT DOYLE", email = "pat@example.COM", internal = false), // repeated: same email lowercased
                fields("Nobody Phone"),                               // no phone and no email
                fields("nobody  phone"),                              // repeated: both blank
            )
            val counts = t.repo.importPeople(rows).ok()
            assertEquals(ImportCounts(added = 3, alreadyThere = 1, repeated = 3), counts)
            val names = t.repo.people().map { it.person.name }
            assertEquals(listOf("John Smith", "John Smith", "Nobody Phone", "Pat Doyle"), names)
            assertTrue("imported people have no links", t.repo.people().filter { it.person.id != existing }.all { it.actions.isEmpty() })
            val created = t.repo.people().map { it.person }.filter { it.id != existing }.map { it.createdAt }.toSet()
            assertEquals("all share one created_at", 1, created.size)
            // The same file again adds nobody: a person added since the preview is not doubled.
            assertEquals(ImportCounts(added = 0, alreadyThere = 7, repeated = 0), t.repo.importPeople(rows).ok())
            assertEquals(4, t.repo.people().size)
            t.assertClean("after the imports")
        }
    }

    @Test
    fun importPeopleIsAllOrNothing() {
        db(Seed.CONFIRMED).use { t ->
            t.person("Existing One")
            val before = t.snapshot()
            val rows = listOf(
                fields("Good One", phone = "07700 900111"),
                fields("Good Two", phone = "07700 900222"),
                fields("Bad Last", phone = "07700 900abc"),
            )
            val r = t.repo.importPeople(rows)
            assertTrue("$r", r is Refused)
            assertEquals(Codes.PHONE_BAD_CHAR, (r as Refused).code)
            assertTrue("the detail names the row: ${r.detail}", r.detail.startsWith("row 3"))
            Snapshot.assertSame(before, t.snapshot(), "an import with a bad last row added something")
            // And a row with neither Internal nor External picked refuses the whole import too.
            val r2 = t.repo.importPeople(listOf(fields("Fine Person"), fields("No Kind", internal = null)))
            assertEquals(RepoCodes.PERSON_KIND_NOT_PICKED, (r2 as Refused).code)
            Snapshot.assertSame(before, t.snapshot(), "an import with a row of no kind added something")
        }
    }

    // ---- reopening from the file ----

    @Test
    fun aDatabaseReopenedFromItsFileReadsBackTheSamePeopleAndLinks() {
        val t = db(Seed.CONFIRMED)
        try {
            val port = RepositoryAdapter(t.db, t.drawing)
            Mutation.people(random, port, 40)
            val people = PeopleGenerator(random)
            repeat(60) { Mutation.personMove(random, port, people) }
            val before = t.snapshot()
            assertTrue("there are people", before.persons.size >= 5)
            assertTrue("there are links", before.contractors.isNotEmpty())
            t.db.close()
            val reopened = AppDatabase.build(context, t.name, allowMainThread = true)
            try {
                val after = Snapshot.read(reopened)
                Snapshot.assertSame(before, after, "reopened")
                assertEquals(emptyList<Violation>(), DataCheck.run(reopened, t.drawing))
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(t.name)
        }
    }

    // ---- the reads ----

    @Test
    fun peopleComeInFourPointThreesOrderWithTheirActiveActions() {
        db(Seed.CONFIRMED).use { t ->
            val actions = t.activeValues(Role.ACTION)
            val port = RepositoryAdapter(t.db, t.drawing)
            Mutation.people(random, port, 80)
            t.repo.removeValue(actions[2].id).ok()
            val listed = t.repo.people()
            assertEquals(80, listed.size)
            val entries = listed.map { it.entry() }
            assertEquals("the order is 4.3's", People.search(entries, "", People.Filter.ALL).map { it.id }, entries.map { it.id })
            // Only active actions are shown on a person, in list order.
            val active = t.activeValues(Role.ACTION).map { it.id }
            for (p in listed) {
                assertTrue(p.actions.all { it.actionId in active && !it.removed })
                assertEquals(p.actions.map { it.actionId }, p.actions.map { it.actionId }.sortedBy { active.indexOf(it) })
            }
            // contractorsFor puts the default first, then by position.
            for (action in active) {
                val c = t.repo.contractorsFor(action)
                if (c.isNotEmpty()) {
                    assertTrue(c.first().isDefault)
                    assertEquals(c.drop(1).map { it.position }, c.drop(1).map { it.position }.sorted())
                    assertEquals(1, c.count { it.isDefault })
                }
            }
        }
    }

    // ---- 300 random moves ----

    private fun checkInvariants(t: TestDb, what: String) {
        assertEquals("$what: DataCheck", emptyList<Violation>(), t.check())
        val snap = t.snapshot()
        val byAction = snap.contractors.groupBy { it.actionValueId }
        for ((action, links) in byAction) {
            assertEquals("$what: at most one default on $action", 1, links.count { it.isDefault })
            assertTrue("$what: the default is one of its contractors", links.single { it.isDefault }.personId in links.map { it.personId })
            assertEquals("$what: positions 0..n-1 on $action", links.indices.toList(), links.map { it.position }.sorted())
        }
        val activeIds = t.activeValues(Role.ACTION).map { it.id }
        assertEquals(
            "$what: actionsWithNoContractor is the active actions with no links, reported not dropped",
            activeIds.filter { it !in byAction.keys }, t.repo.actionsWithNoContractor().map { it.actionId },
        )
        // whoDoesWhat agrees with the snapshot: every active action in order, then removed ones with links.
        val wdw = t.repo.whoDoesWhat()
        assertEquals("$what: whoDoesWhat lists every active action", activeIds, wdw.filter { !it.removed }.map { it.actionId })
        assertEquals("$what: whoDoesWhat lists every removed action that has links", byAction.keys.filter { it !in activeIds }.sorted(), wdw.filter { it.removed }.map { it.actionId }.sorted())
        for (row in wdw) {
            assertEquals("$what: ${row.actionId} contractors", byAction[row.actionId].orEmpty().map { it.personId }.toSet(), row.contractors.map { it.person.id }.toSet())
        }
    }

    private fun checkRandomMoves(seed: Seed) {
        db(seed).use { t ->
            val port = RepositoryAdapter(t.db, t.drawing)
            val people = PeopleGenerator(random)
            Mutation.people(random, port, 25, people)
            checkInvariants(t, "after the generator")
            val made = HashMap<Mutation.PersonMove, Int>()
            var done = 0
            var tries = 0
            while (done < MOVES && tries < MOVES * 5) {
                tries++
                val move = Mutation.personMove(random, port, people) ?: continue
                done++
                made.merge(move, 1, Int::plus)
                checkInvariants(t, "after move $done ($move)")
            }
            assertEquals("$MOVES moves were made", MOVES, done)
            for (kind in Mutation.PersonMove.entries) assertTrue("no $kind move was made in $made", (made[kind] ?: 0) >= 1)
        }
    }

    @Test
    fun threeHundredRandomMovesKeepEveryRuleWithTheConfirmedSeed() = checkRandomMoves(Seed.CONFIRMED)

    @Test
    fun threeHundredRandomMovesKeepEveryRuleWithAGeneratedSeedAndMutation() = checkRandomMoves(Seed.GENERATED)

    // ---- planted faults: one per new code, reported alone ----

    /** A clean database with people, links on the first two actions and none on the third. */
    private fun cleanWithPeople(): TestDb {
        val t = db(Seed.CONFIRMED)
        val (a, b) = t.activeValues(Role.ACTION).take(2).map { it.id }
        val ids = (1..4).map { t.person("Person $it") }
        for (id in ids) t.repo.linkContractor(a, id).ok()
        for (id in ids.take(2)) t.repo.linkContractor(b, id).ok()
        t.assertClean("clean before planting")
        return t
    }

    private fun plantedAlone(code: String, plant: (TestDb) -> Unit) {
        cleanWithPeople().use { t ->
            plant(t)
            val found = t.check()
            assertTrue("$code: nothing reported", found.isNotEmpty())
            assertEquals("$code alone, got $found", setOf(code), found.map { it.code }.toSet())
        }
    }

    @Test
    fun theNewCodesAreAllPlanted() = assertEquals(
        DataCheck.PERSON_CODES.toSet(),
        setOf(DataCheck.IC_PERSON_FIELDS, DataCheck.IC_CONTRACTOR_ROLE, DataCheck.IC_CONTRACTOR_DEFAULT, DataCheck.IC_CONTRACTOR_POSITIONS),
    )

    @Test
    fun personFieldsFaultsAreCaught() {
        val first = { t: TestDb -> t.db.personDao().all().first().id }
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET name_key = name_key || 'x' WHERE id = ?", first(t)) }
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET name = ? WHERE id = ?", " Padded  name ", first(t)) }
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET name = ?, name_key = ? WHERE id = ?", "A".repeat(61), "a".repeat(61), first(t)) }
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET phone = '07700 abc' WHERE id = ?", first(t)) }
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET phone = '12' WHERE id = ?", first(t)) }
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET email = 'joe@localhost' WHERE id = ?", first(t)) }
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET job_title = '' WHERE id = ?", first(t)) } // an empty string instead of NULL
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET does = '' WHERE id = ?", first(t)) }
        plantedAlone(DataCheck.IC_PERSON_FIELDS) { t -> t.exec("UPDATE person SET internal = 2 WHERE id = ?", first(t)) }
    }

    @Test
    fun aLinkToAValueThatIsNotAnActionIsCaught() = plantedAlone(DataCheck.IC_CONTRACTOR_ROLE) { t ->
        val damage = t.activeValues(Role.DAMAGE).first().id
        t.exec("INSERT INTO action_contractor (action_value_id, person_id, position, is_default) VALUES (?, ?, 0, 1)", damage, t.db.personDao().all().first().id)
    }

    @Test
    fun twoDefaultsNoDefaultOrABadFlagAreCaught() {
        val a = { t: TestDb -> t.activeValues(Role.ACTION).first().id }
        plantedAlone(DataCheck.IC_CONTRACTOR_DEFAULT) { t -> t.exec("UPDATE action_contractor SET is_default = 1 WHERE action_value_id = ?", a(t)) } // two or more defaults
        plantedAlone(DataCheck.IC_CONTRACTOR_DEFAULT) { t -> t.exec("UPDATE action_contractor SET is_default = 0 WHERE action_value_id = ?", a(t)) } // none
        plantedAlone(DataCheck.IC_CONTRACTOR_DEFAULT) { t -> t.exec("UPDATE action_contractor SET is_default = 2 WHERE action_value_id = ? AND is_default = 1", a(t)) } // not 0 or 1
    }

    @Test
    fun positionsThatAreNotZeroToNMinusOneAreCaught() {
        val a = { t: TestDb -> t.activeValues(Role.ACTION).first().id }
        plantedAlone(DataCheck.IC_CONTRACTOR_POSITIONS) { t -> t.exec("UPDATE action_contractor SET position = position + 5 WHERE action_value_id = ? AND position = 3", a(t)) }
        plantedAlone(DataCheck.IC_CONTRACTOR_POSITIONS) { t -> t.exec("UPDATE action_contractor SET position = 1 WHERE action_value_id = ? AND position = 2", a(t)) }
    }

    @Test
    fun aLinkWhoseValueOrPersonIsMissingIsAnOrphan() {
        // The third action has no links, so a planted link does not disturb positions or defaults.
        val third = { t: TestDb -> t.activeValues(Role.ACTION)[2].id }
        plantedAlone(DataCheck.IC_ORPHAN) { t ->
            t.exec("PRAGMA foreign_keys = OFF")
            t.exec("INSERT INTO action_contractor (action_value_id, person_id, position, is_default) VALUES (?, 'no-such-person', 0, 1)", third(t))
            t.exec("PRAGMA foreign_keys = ON")
        }
        plantedAlone(DataCheck.IC_ORPHAN) { t ->
            t.exec("PRAGMA foreign_keys = OFF")
            t.exec("INSERT INTO action_contractor (action_value_id, person_id, position, is_default) VALUES ('no-such-value', ?, 0, 1)", t.db.personDao().all().first().id)
            t.exec("PRAGMA foreign_keys = ON")
        }
    }

    /** The snapshot-level case from section 6: a snapshot with two defaults on one action gives `IC_CONTRACTOR_DEFAULT`. */
    @Test
    fun aSnapshotWithTwoDefaultsOnOneActionGivesTheCode() {
        cleanWithPeople().use { t ->
            val links = t.db.contractorDao().all()
            val a = links.first().actionValueId
            val two = links.map { if (it.actionValueId == a) it.copy(isDefault = true) else it }
            val found = DataCheck.check(
                t.db.vehicleDao().all(), t.db.inspectionDao().all(), t.lists(), t.values(), t.db.findingDao().all(),
                persons = t.db.personDao().all(), contractors = two,
            )
            assertEquals(listOf(Violation(DataCheck.IC_CONTRACTOR_DEFAULT, listOf(a))), found)
        }
    }

    // ---- the port wires the same calls ----

    @Test
    fun thePortPassesPeopleThroughTheRepositoryAndGivesBackItsRefusals() {
        db(Seed.CONFIRMED).use { t ->
            val port = RepositoryAdapter(t.db, t.drawing)
            val a = t.activeValues(Role.ACTION).first().id
            val joe = (port.addPerson(PortPerson("Joe", null, null, null, null, true), setOf(a), false) as PortResult.Added).id
            val twin = port.addPerson(PortPerson("joe", null, null, null, null, true), emptySet(), false)
            assertEquals(PortResult.Refused("SAME_NAME_UNCONFIRMED", "Joe"), twin)
            assertTrue(port.addPerson(PortPerson("joe", null, null, null, null, true), emptySet(), true) is PortResult.Added)
            assertEquals(PortResult.Refused("CONTRACTOR_LINKED", "$a $joe"), port.linkContractor(a, joe))
            assertEquals(PortResult.Added(joe), port.setDefaultContractor(a, joe))
            assertEquals(PortResult.Added(joe), port.unlinkContractor(a, joe))
            assertEquals(PortResult.Added(joe), port.deletePerson(joe))
            assertEquals(1, port.snapshot().persons.size)
        }
    }

    private companion object {
        const val MOVES = 300
    }
}
