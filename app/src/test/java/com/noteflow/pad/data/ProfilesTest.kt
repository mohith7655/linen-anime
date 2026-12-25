package com.noteflow.pad.data

import com.noteflow.pad.data.Profiles.ownerOf
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesTest {
    private val anna = Profile("Anna", ProfileFace.FOX, id = "a1b2c3d4", createdAt = 2)
    private val ravi = Profile("Ravi", ProfileFace.GHOST, id = "e5f6a7b8", createdAt = 1)
    private val ordinary = NotebookMeta(id = "nb-quick")

    @Test
    fun withoutProfilesThereIsTheMainOne() {
        val all = Profiles.from(listOf(ordinary), mainName = "Me")
        assertEquals(listOf("Me"), all.map { it.name })
        assertTrue(all.single().isMain)
    }

    @Test
    fun aProfileIsReadAsItWasStored() {
        val main = Profiles.from(emptyList(), "Me").single().copy(name = "Mum", face = ProfileFace.PANDA)
        val all = Profiles.from(listOf(anna, main, ravi).map { Profiles.toStore(it) } + ordinary, "Me")
        assertEquals(listOf(main, ravi, anna), all)
    }

    /** That keeps it out of the library of every version of the app, and the published rules accept it. */
    @Test
    fun aProfileIsStoredAsAnArchivedNotebook() {
        for (face in ProfileFace.entries) assertTrue(Profiles.toStore(anna.copy(face = face)).archived)
        assertEquals("profile~a1b2c3d4", Profiles.toStore(anna).id)
    }

    @Test
    fun everyoneHasTheirOwnNotes() {
        val all = Profiles.from(listOf(Profiles.toStore(anna), Profiles.toStore(ravi)), "Me")
        val main = all.first()
        assertEquals(anna, all.ownerOf(anna.own(NoteMeta())))
        assertEquals(ravi, all.ownerOf(ravi.own(NotebookMeta())))
        // From before there were profiles
        assertEquals(main, all.ownerOf(NoteMeta()))
        assertEquals(main, all.ownerOf(main.own(ordinary)))
        // Made by the original Linen in a notebook of Anna's
        assertEquals(anna, all.ownerOf(NoteMeta(notebookId = anna.own(NotebookMeta()).id)))
    }

    @Test
    fun theNotesOfARemovedProfileMoveToTheMainOne() {
        val note = anna.own(NoteMeta())
        val all = Profiles.from(listOf(Profiles.toStore(anna, removed = true), Profiles.toStore(ravi)), "Me")
        assertEquals(listOf("Me", "Ravi"), all.map { it.name })
        assertTrue(all.ownerOf(note).isMain)
    }
}
