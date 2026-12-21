package br.com.projetocamera.ui

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * Undo/redo of PARAMETERS, never pixels (v4 P2.2 / P3.7, D23). Each entry has a readable label
 * ("Exposição +0,3 EV") and the full state after the change; [index] points to the current one.
 * At most [limit] steps (the oldest are dropped). Survives rotation by living in the ViewModel and
 * can be saved/restored with [snapshot]/[restore].
 */
class EditHistory<T>(private val limit: Int = 100) {
    data class Entry<T>(val label: String, val state: T)

    private val entries = ArrayList<Entry<T>>()
    var index = -1; private set

    val current: T? get() = entries.getOrNull(index)?.state
    val canUndo: Boolean get() = index > 0
    val canRedo: Boolean get() = index in 0 until entries.size - 1
    val size: Int get() = entries.size
    fun labels(): List<String> = entries.map { it.label }

    /** Starts over with [initial] as the only (non-undoable) state. */
    fun reset(initialLabel: String, initial: T) { entries.clear(); entries += Entry(initialLabel, initial); index = 0 }

    /** Adds a step; ignored when [state] equals the current one. Drops whatever could be redone. */
    fun push(label: String, state: T): Boolean {
        if (index >= 0 && entries[index].state == state) return false
        while (entries.size > index + 1) entries.removeAt(entries.size - 1)
        entries += Entry(label, state)
        while (entries.size > limit) entries.removeAt(0)
        index = entries.size - 1
        return true
    }

    fun undo(): T? = if (canUndo) entries[--index].state else null
    fun redo(): T? = if (canRedo) entries[++index].state else null
    fun jumpTo(i: Int): T? = if (i in entries.indices) { index = i; entries[i].state } else null

    fun snapshot(): Snapshot<T> = Snapshot(entries.map { SnapshotEntry(it.label, it.state) }, index)
    fun restore(s: Snapshot<T>) {
        entries.clear(); entries += s.entries.takeLast(limit).map { Entry(it.label, it.state) }
        index = (s.index - (s.entries.size - entries.size)).coerceIn(-1, entries.size - 1)
    }

    @Serializable data class SnapshotEntry<T>(val label: String, val state: T)
    @Serializable data class Snapshot<T>(val entries: List<SnapshotEntry<T>>, val index: Int)

    companion object {
        fun <T> snapshotSerializer(state: KSerializer<T>): KSerializer<Snapshot<T>> = Snapshot.serializer(state)
    }
}
