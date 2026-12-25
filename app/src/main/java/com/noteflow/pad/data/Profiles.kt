package com.noteflow.pad.data

import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookCoverIcon
import com.noteflow.pad.model.NotebookCoverStyle
import com.noteflow.pad.model.NotebookMeta
import java.util.UUID

/** The pictures to choose from. The cloud knows each one as the icon for covers that has the same place in its list. */
enum class ProfileFace(val label: String) {
    CAT("Cat"),
    BUNNY("Bunny"),
    BEAR("Bear"),
    FOX("Fox"),
    PANDA("Panda"),
    RICE_BALL("Rice ball"),
    SPROUT("Sprout"),
    GHOST("Ghost"),
}

/** Someone who writes in this account. All share the account, and each one has notebooks and notes of their own. */
data class Profile(
    val name: String,
    val face: ProfileFace,
    val id: String = UUID.randomUUID().toString().take(8),
    val createdAt: Long = System.currentTimeMillis(),
) {
    val isMain: Boolean get() = id == Profiles.MAIN_ID

    /** Something new becomes part of this profile. */
    fun own(note: NoteMeta): NoteMeta = note.copy(id = ownId(note.id))
    fun own(notebook: NotebookMeta): NotebookMeta = notebook.copy(id = ownId(notebook.id))

    private fun ownId(newId: String) = if (isMain) newId else "$id${Profiles.MARK}$newId"
}

/**
 * Stores profiles, and knows what belongs to whom.
 *
 * A profile is an archived notebook, on the tablet and in the cloud. The published Firestore rules accept no field and no
 * collection that is new to them, and every version of the app syncs notebooks but lists none that is archived. So the
 * original Linen carries the profiles along and does not show them.
 *
 * What belongs to a profile has the id of the profile in front of its own. All the rest belongs to the main profile: what
 * is older than the profiles, what is new from the original Linen, and what a removed profile leaves behind.
 */
object Profiles {
    const val MAIN_ID = "main"
    internal const val MARK = '~'
    private const val STORED = "profile$MARK"
    private val IN_USE = NotebookCoverStyle.CLASSIC.id
    private val REMOVED = NotebookCoverStyle.MINIMAL.id

    /** The main profile comes first, then the others from the oldest to the newest. It has the [mainName] until someone changes that. */
    fun from(notebooks: List<NotebookMeta>, mainName: String): List<Profile> {
        val stored = notebooks.filter { it.archived && it.id.startsWith(STORED) && it.coverStyle != REMOVED }.map {
            Profile(
                name = it.title,
                face = ProfileFace.entries[NotebookCoverIcon.fromId(it.coverIcon).ordinal],
                id = it.id.removePrefix(STORED),
                createdAt = it.createdAt,
            )
        }
        val main = stored.firstOrNull { it.isMain } ?: Profile(mainName, ProfileFace.CAT, MAIN_ID, LocalStore.SEED_TIMESTAMP)
        return listOf(main) + stored.filterNot { it.isMain }.sortedBy { it.createdAt }
    }

    fun toStore(profile: Profile, removed: Boolean = false, now: Long = System.currentTimeMillis()) = NotebookMeta(
        id = STORED + profile.id,
        title = profile.name,
        coverStyle = if (removed) REMOVED else IN_USE,
        coverIcon = NotebookCoverIcon.entries[profile.face.ordinal].id,
        createdAt = profile.createdAt,
        updatedAt = now,
        archived = true,
    )

    fun List<Profile>.ownerOf(notebook: NotebookMeta): Profile = ownerOf(notebook.id)

    /** A note goes with its notebook. The original Linen can have made it there, and that does not know profiles. */
    fun List<Profile>.ownerOf(note: NoteMeta): Profile = ownerOf(note.notebookId ?: note.id)

    private fun List<Profile>.ownerOf(id: String): Profile {
        val owner = id.substringBefore(MARK, missingDelimiterValue = MAIN_ID)
        return firstOrNull { it.id == owner } ?: first { it.isMain }
    }
}
