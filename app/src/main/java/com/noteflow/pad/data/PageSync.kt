package com.noteflow.pad.data

import androidx.annotation.Keep
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent

/**
 * What this device knows about one note and its pages in the cloud. Each page is listed with the `updatedAt` of the copy
 * that is meant, which tells it from a copy with later ink.
 */
@Keep
data class PageSyncRecord(
    /** Deleted on this device. Never forgotten, because a device that has not synced since can upload its copy again. */
    val deleted: Map<String, Long> = emptyMap(),
    /** The account that the rest is about. Every account has a cloud copy of its own. */
    val uid: String = "",
    /** The pages that the server has confirmed to have, after an upload from here or a pull. */
    val inCloud: Map<String, Long> = emptyMap(),
    /** Those of [deleted] that the server has confirmed to be gone. */
    val gone: Set<String> = emptySet(),
    /** The `updatedAt` that the note had in the cloud when this device was last level with it. 0 if it never was. */
    val version: Long = 0L,
    /** The [NoteMeta.details] of the note at that time. */
    val details: Int = 0,
) {
    /** False for a copy with later ink than the deleted one: someone wrote on the page on a device that did not know. */
    fun isDeleted(pageId: String, updatedAt: Long): Boolean = pageId in deleted && updatedAt <= deleted.getValue(pageId)

    fun forAccount(uid: String) = if (uid == this.uid) this else PageSyncRecord(deleted, uid)

    fun withDeleted(pageId: String, updatedAt: Long) = copy(deleted = deleted + (pageId to updatedAt), gone = gone - pageId)

    fun withUploaded(pageId: String, updatedAt: Long) = copy(inCloud = inCloud + (pageId to updatedAt))

    fun withGone(pageIds: Set<String>) = copy(gone = gone + pageIds, inCloud = inCloud - pageIds)

    /** For a note that the cloud does not have, or no longer. */
    fun withoutCloud() = PageSyncRecord(deleted, uid)
}

/** What a person changes about a note, apart from its pages. Looking at a note changes the time in it, but not this. */
fun NoteMeta.details(): Int = listOf(title, notebookId, paperTemplate, paperColor, aspectRatio, singlePageNote, archived).hashCode()

/** Whether everything on the [other] page is on this one too. Ink that has become text counts as still there. */
fun PageContent.hasAllOf(other: PageContent): Boolean = ids().containsAll(other.ids())

private fun PageContent.ids(): Set<String> = buildSet {
    strokes.mapTo(this) { it.id }
    for (text in texts) {
        add(text.id)
        text.sourceStrokes.mapTo(this) { it.id }
    }
    shapes.mapTo(this) { it.id }
    images.mapTo(this) { it.id }
}

/** Decides which pages of a note go and which stay when it is synced. The callers do the reading and writing. */
object PageSync {
    /**
     * What a push deletes in the cloud: exactly the pages deleted on this device, until the server has confirmed it.
     * A page that is only missing here is not among them. It can be new from another device.
     */
    fun deleteInCloud(record: PageSyncRecord): Set<String> = record.deleted.keys - record.gone

    /** The pages among these that a push has to upload, because the cloud does not have them as they are here. */
    fun toUpload(local: Map<String, Long>, record: PageSyncRecord): Set<String> =
        local.filter { (id, updatedAt) -> record.inCloud[id] != updatedAt && !record.isDeleted(id, updatedAt) }.keys

    /** Whether the cloud has all of a [note] with these pages. */
    fun isInCloud(note: NoteMeta, local: Map<String, Long>, record: PageSyncRecord): Boolean =
        record.version != 0L && record.details == note.details() && toUpload(local, record).isEmpty() && deleteInCloud(record).isEmpty()

    /**
     * Whether a page in the cloud has ink that this device has never seen. If it is older than the copy that was there
     * before, then a device that had not synced has uploaded what it still had.
     */
    fun isNews(inCloud: Long, known: Long?): Boolean = known == null || inCloud > known

    data class Pull(
        /** Take these over from the cloud. */
        val save: Set<String>,
        /** Remove these here, because they were deleted on another device. */
        val remove: Set<String>,
        /** These were deleted here, but a device that did not know has uploaded them again. */
        val deleteAgain: Set<String>,
        /** Those of [save] that were written on here as well since the last sync. */
        val both: Set<String> = emptySet(),
    )

    /**
     * What a pull does with the pages that are here ([local]) and those that the server has now ([cloud]).
     *
     * A page that the server lacks was deleted on another device only if the [record] says that it was there before.
     * Otherwise it was never uploaded, for example because it is too large, and stays. So does a page that was written
     * on here after its upload, unless the one in the cloud was written on as well.
     */
    fun pull(local: Map<String, Long>, cloud: Map<String, Long>, record: PageSyncRecord): Pull {
        val deleteAgain = cloud.filter { (id, updatedAt) -> record.isDeleted(id, updatedAt) }.keys
        val found = cloud - deleteAgain
        val both = found.filter { (id, updatedAt) ->
            val here = local[id]
            here != null && here != updatedAt && here != record.inCloud[id] && isNews(updatedAt, record.inCloud[id])
        }.keys
        return Pull(
            save = found.filter { (id, updatedAt) ->
                val here = local[id]
                here == null || here == updatedAt || id in both || (here == record.inCloud[id] && updatedAt > here)
            }.keys,
            remove = local.filter { (id, updatedAt) -> id !in cloud && record.inCloud[id] == updatedAt }.keys,
            deleteAgain = deleteAgain,
            both = both,
        )
    }
}
