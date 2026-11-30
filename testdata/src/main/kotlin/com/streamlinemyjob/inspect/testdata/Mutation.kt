package com.streamlinemyjob.inspect.testdata

import com.streamlinemyjob.inspect.core.Role
import com.streamlinemyjob.inspect.testdata.SeedGenerator.NamePool
import java.util.Random

/**
 * The standard **mutated lists** (designs/stage-1-foundation.md 4.15): rename every list to a
 * generated name, add ten generated values to every list, add two area lists with five values each.
 * Used by the 1.4 checks and by the UI tests' second run. It writes through the [RepositoryPort] like
 * the generator, so every Repository rule runs; there is no other way in.
 *
 * Names come from the same pool as generated seeds (4.15): awkward characters, padding that cleaning
 * removes, up to 40 code points. A list's new name never has the key of any list that exists when
 * the mutation starts or of a name drawn earlier in the run, and a new value's name never has the
 * key of any value already in its list (removed ones included).
 */
object Mutation {
    /** Values added to every list that exists when the mutation starts. */
    const val VALUES_PER_LIST = 10

    /** Area lists added at the end, and the values each starts with. */
    const val NEW_AREA_LISTS = 2
    const val VALUES_PER_NEW_AREA_LIST = 5

    /**
     * Mutates the database behind [port]. Anything unexpected (a call refused) stops the run with a
     * [GeneratorError]; nothing is retried with other input.
     */
    fun apply(random: Random, port: RepositoryPort) {
        val start = port.snapshot()
        val listKeys = start.lists.mapTo(HashSet()) { it.nameKey }

        // 1. Rename every list.
        for (list in start.lists.sortedBy { it.id }) {
            val raw = NamePool.draw(random, listKeys)
            expectAdded("rename list ${list.id} to \"$raw\"", port.renameList(list.id, raw))
        }

        // 2. Ten more values in every list that existed at the start.
        for (list in start.lists.sortedBy { it.id }) {
            val keys = start.values.filter { it.listId == list.id }.mapTo(HashSet()) { it.nameKey }
            repeat(VALUES_PER_LIST) {
                val raw = NamePool.draw(random, keys)
                expectAdded("add value \"$raw\" to list ${list.id}", port.addValue(list.id, raw))
            }
        }

        // 3. Two more area lists, five values each.
        repeat(NEW_AREA_LISTS) {
            val raw = NamePool.draw(random, listKeys)
            val id = expectAdded("add area list \"$raw\"", port.addAreaList(raw))
            val keys = HashSet<String>()
            repeat(VALUES_PER_NEW_AREA_LIST) {
                val value = NamePool.draw(random, keys)
                expectAdded("add value \"$value\" to new list $id", port.addValue(id, value))
            }
        }
    }

    /**
     * Re-links the regions (4.26): for every region, with probability 1/3 unlink it, 1/3 link it to a random
     * offered area value (active, in an active area list), 1/3 leave it. Used after [apply]. Written through
     * the port like [apply]; a call refused stops the run with a [GeneratorError]. With no offered area value
     * nothing is linked (a region meant to be linked is left as it was).
     */
    fun relink(random: Random, port: RepositoryPort) {
        val snap = port.snapshot()
        val activeAreaLists = snap.lists.filter { it.role == Role.AREA && !it.removed }.mapTo(HashSet()) { it.id }
        val offered = snap.values.filter { !it.removed && it.listId in activeAreaLists }.sortedBy { it.id }
        for (region in port.regionLinks().keys.sorted()) {
            when (random.nextInt(3)) {
                0 -> expectAdded("unlink region $region", port.unlinkRegion(region))
                1 -> if (offered.isNotEmpty()) {
                    val value = offered[random.nextInt(offered.size)]
                    expectAdded("link region $region to ${value.id}", port.linkRegion(region, value.id))
                }
                else -> Unit
            }
        }
    }

    // ---- Stage 3: people and who does what (designs/stage-3-phone-book.md 4.10) ----

    /** The ids of the active ACTION values in the snapshot (not removed, in an ACTION list that is not removed), in list then value order. */
    private fun activeActions(snap: Snapshot): List<Snapshot.ValueRow> {
        val lists = snap.lists.filter { it.role == Role.ACTION && !it.removed }.sortedBy { it.position }
        return lists.flatMap { l -> snap.values.filter { it.listId == l.id && !it.removed }.sortedBy { it.position } }
    }

    private fun toPort(g: PeopleGenerator.Generated) = PortPerson(g.name, g.jobTitle, g.does, g.phone, g.email, g.internal)

    /**
     * Adds a generated person through the port. A same-name twin is first asked for unconfirmed and must be refused
     * `SAME_NAME_UNCONFIRMED`, then confirmed (as stage 1's generator does for the same-area warning). [actionIds] are the links.
     */
    fun addPerson(port: RepositoryPort, g: PeopleGenerator.Generated, actionIds: Set<String> = emptySet()): String {
        val fields = toPort(g)
        return when (val first = port.addPerson(fields, actionIds, confirmedSameName = false)) {
            is PortResult.Added -> first.id
            is PortResult.Refused -> {
                if (first.code != ExpectedCodes.SAME_NAME_UNCONFIRMED) throw GeneratorError("add person \"${g.name}\": ${first.code} ${first.detail}")
                expectAdded("add person \"${g.name}\" confirmed", port.addPerson(fields, actionIds, confirmedSameName = true))
            }
        }
    }

    /**
     * Fills the phone book: [count] generated people, each linked to a random subset of the active actions (possibly none), so that
     * some actions end up with no one. Written through the port, so every Repository rule runs.
     */
    fun people(random: Random, port: RepositoryPort, count: Int, people: PeopleGenerator = PeopleGenerator(random)) {
        repeat(count) {
            val actions = activeActions(port.snapshot()).map { it.id }.filter { random.nextInt(4) == 0 }.toSet()
            addPerson(port, people.next(), actions)
        }
    }

    /** One random move's kinds, so a test can see that every kind was made. */
    enum class PersonMove { ADD, LINK, UNLINK, SET_DEFAULT, EDIT, DELETE, REMOVE_ACTION, RESTORE_ACTION }

    /**
     * Makes one random move on the phone book and who does what, through the port, and returns which kind it made (or null if the
     * chosen kind had nothing to act on). A move the Repository refuses with anything but the confirmable same-name warning stops the
     * run with a [GeneratorError].
     */
    fun personMove(random: Random, port: RepositoryPort, people: PeopleGenerator): PersonMove? {
        val snap = port.snapshot()
        val actions = activeActions(snap)
        val removedActions = snap.values.filter { v -> v.removed && snap.lists.any { it.id == v.listId && it.role == Role.ACTION } }
        val persons = snap.persons.sortedBy { it.id }
        val move = PersonMove.entries[random.nextInt(PersonMove.entries.size)]
        when (move) {
            PersonMove.ADD -> {
                val ticks = actions.map { it.id }.filter { random.nextInt(3) == 0 }.toSet()
                addPerson(port, people.next(), ticks)
            }
            PersonMove.LINK -> {
                val open = actions.flatMap { a -> persons.filter { p -> snap.contractors.none { it.actionValueId == a.id && it.personId == p.id } }.map { a to it } }
                if (open.isEmpty()) return null
                val (a, p) = open[random.nextInt(open.size)]
                expectAdded("link ${p.id} to ${a.id}", port.linkContractor(a.id, p.id))
            }
            PersonMove.UNLINK -> {
                // Links to removed actions can be unlinked too.
                if (snap.contractors.isEmpty()) return null
                val c = snap.contractors.sortedWith(compareBy({ it.actionValueId }, { it.personId }))[random.nextInt(snap.contractors.size)]
                expectAdded("unlink ${c.personId} from ${c.actionValueId}", port.unlinkContractor(c.actionValueId, c.personId))
            }
            PersonMove.SET_DEFAULT -> {
                if (snap.contractors.isEmpty()) return null
                val c = snap.contractors.sortedWith(compareBy({ it.actionValueId }, { it.personId }))[random.nextInt(snap.contractors.size)]
                expectAdded("set default ${c.personId} on ${c.actionValueId}", port.setDefaultContractor(c.actionValueId, c.personId))
            }
            PersonMove.EDIT -> {
                if (persons.isEmpty()) return null
                val p = persons[random.nextInt(persons.size)]
                val g = people.next()
                val ticks = actions.map { it.id }.filter { random.nextInt(2) == 0 }.toSet()
                val fields = toPort(g)
                val first = port.editPerson(p.id, fields, ticks, confirmedSameName = false)
                when {
                    first is PortResult.Added -> Unit
                    first is PortResult.Refused && first.code == ExpectedCodes.SAME_NAME_UNCONFIRMED ->
                        expectAdded("edit ${p.id} confirmed", port.editPerson(p.id, fields, ticks, confirmedSameName = true))
                    else -> throw GeneratorError("edit person ${p.id}: expected Added, got $first")
                }
            }
            PersonMove.DELETE -> {
                if (persons.isEmpty()) return null
                val p = persons[random.nextInt(persons.size)]
                expectAdded("delete ${p.id}", port.deletePerson(p.id))
            }
            PersonMove.REMOVE_ACTION -> {
                if (actions.isEmpty()) return null
                // Half the time one that has links.
                val withLinks = actions.filter { a -> snap.contractors.any { it.actionValueId == a.id } }
                val pool = if (withLinks.isNotEmpty() && random.nextBoolean()) withLinks else actions
                val a = pool[random.nextInt(pool.size)]
                expectAdded("remove action ${a.id}", port.removeValue(a.id))
            }
            PersonMove.RESTORE_ACTION -> {
                if (removedActions.isEmpty()) return null
                val a = removedActions.sortedBy { it.id }[random.nextInt(removedActions.size)]
                expectAdded("restore action ${a.id}", port.restoreValue(a.id))
            }
        }
        return move
    }

    private fun expectAdded(what: String, r: PortResult): String = when (r) {
        is PortResult.Added -> r.id
        is PortResult.Refused -> throw GeneratorError("$what: expected Added, got Refused(${r.code} ${r.detail})")
    }
}
