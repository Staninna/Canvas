package com.sameerasw.canvas.fork

import com.sameerasw.canvas.fork.projects.CheckItem
import com.sameerasw.canvas.fork.projects.ProjectNotes
import com.sameerasw.canvas.util.GsonProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectNotesTest {
    @Test
    fun checklistAddsSkipsBlanksAndOpenDuplicates() {
        val n = ProjectNotes().plusItems(listOf("Fabric", "  ", "Thread")).plusItems("fabric\nZip\n\n".lines())
        assertEquals(listOf("Fabric", "Thread", "Zip"), n.checklist.map { it.text })
        assertEquals(3, n.checklist.map { it.id }.toSet().size)
        // A done item can be added again (buying a second roll of thread)
        val again = n.toggled(n.checklist[1].id).plusItems(listOf("Thread"))
        assertEquals(4, again.checklist.size)
    }

    @Test
    fun doneItemsSortLastAndClear() {
        var n = ProjectNotes().plusItems(listOf("A", "B", "C"))
        n = n.toggled(n.checklist[0].id)
        assertEquals(listOf("B", "C", "A"), n.sortedChecklist.map { it.text })
        assertEquals(2, n.openCount)
        assertEquals(listOf("B", "C"), n.withoutDone().checklist.map { it.text })
        assertEquals("X", n.renamedItem(n.checklist[1].id, " X ").checklist[1].text)
        // A blank name keeps the old one
        assertEquals("B", n.renamedItem(n.checklist[1].id, "  ").checklist[1].text)
    }

    @Test
    fun logIsNewestFirstAndIdsNeverClash() {
        var n = ProjectNotes().plusItems(listOf("A"))
        n = n.plusLog("Cut the front", 1000L).plusLog("  ", 1500L).plusLog("Sewed the side seams", 2000L)
        assertEquals(listOf("Sewed the side seams", "Cut the front"), n.sortedLog.map { it.text })
        val ids = n.checklist.map { it.id } + n.log.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(1, n.minusLog(n.log[0].id).log.size)
    }

    @Test
    fun oldOrBrokenJsonReadsSafely() {
        val gson = GsonProvider.create()
        val broken = gson.fromJson("""{"checklist":[null,{"id":4},{"id":4,"text":"dup"}],"log":[{"id":1,"time":5}]}""", ProjectNotes::class.java).sanitized()
        assertEquals(listOf(CheckItem(4, "", false)), broken.checklist)
        assertEquals("", broken.text)
        assertEquals("", broken.log.single().text)
        val empty = gson.fromJson("{}", ProjectNotes::class.java).sanitized()
        assertTrue(empty.isEmpty)
        val round = ProjectNotes().plusItems(listOf("Zip")).copy(text = "Size 38").plusLog("Bought fabric", 7L)
        assertEquals(round, gson.fromJson(gson.toJson(round), ProjectNotes::class.java).sanitized())
        assertFalse(round.isEmpty)
    }

    @Test
    fun plainTextHasEverySection() {
        var n = ProjectNotes().plusItems(listOf("Fabric", "Zip")).copy(text = "Waist 72").plusLog("Cut", 1L)
        n = n.toggled(n.checklist[0].id)
        val text = n.toText("Jacket", "To do", "Notes", "Log") { "day $it" }
        assertEquals("Jacket\n\nTo do\n[ ] Zip\n[x] Fabric\n\nNotes\nWaist 72\n\nLog\nday 1: Cut", text)
    }
}
