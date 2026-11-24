package app.pensel.core.model

/**
 * Deciding how two copies of one drawing merge (sync, decision 0010 D4). Pure data: the storage layer reads the
 * keys and times from both files, asks [SyncMerge.plan], and applies the plan by copying rows.
 *
 * Keys: `o:<id>` objects, `l:<id>` layers, `m:<name>` synced settings (name, paper).
 */
object SyncMerge {
    const val ObjectPrefix = "o:"
    const val LayerPrefix = "l:"
    const val MetaPrefix = "m:"

    /** One stored row: its key, when it last changed, and (objects) the layer key it lives on. */
    data class Row(val key: String, val modified: Long, val layer: String? = null, val position: Int = 0)

    /** Everything one copy knows: live rows and tombstones (key → deleted at). */
    class Side(rows: Collection<Row>, val tombstones: Map<String, Long>) {
        val rows: Map<String, Row> = rows.associateBy { it.key }
        /** Layer keys bottom to top. */
        val layerOrder: List<String> = rows.filter { it.key.startsWith(LayerPrefix) }.sortedBy { it.position }.map { it.key }
        /** When the layer list last changed (a layer edited, moved, added or deleted). */
        val layersChanged: Long = maxOf(
            rows.filter { it.key.startsWith(LayerPrefix) }.maxOfOrNull { it.modified } ?: Long.MIN_VALUE,
            tombstones.filterKeys { it.startsWith(LayerPrefix) }.values.maxOrNull() ?: Long.MIN_VALUE,
        )
    }

    class Plan(
        /** Keys whose remote row replaces (or is added to) the local copy. */
        val takeRemote: Set<String>,
        /** Local rows to delete, with the tombstone time to record. */
        val deleteLocal: Map<String, Long>,
        /** Tombstones to record locally for keys with no local row. */
        val adoptTombstones: Map<String, Long>,
        /** Final layer order (bottom to top), or null if the local order stays. */
        val layerOrder: List<String>?,
        /** The merged copy differs from the remote one: upload it. */
        val remoteOutdated: Boolean,
    ) {
        val localChanged: Boolean get() = takeRemote.isNotEmpty() || deleteLocal.isNotEmpty() || adoptTombstones.isNotEmpty() || layerOrder != null
    }

    /**
     * Newest edit wins per key; a tombstone wins over a row last changed at or before the delete.
     * [tieBreak] decides rows changed in the same millisecond with different content: > 0 means the remote row
     * wins. It must compare content, so both devices pick the same row.
     */
    fun plan(local: Side, remote: Side, tieBreak: (String) -> Int): Plan {
        val takeRemote = HashSet<String>()
        val deleteLocal = HashMap<String, Long>()
        val adopt = HashMap<String, Long>()
        var remoteOutdated = false

        val keys = HashSet<String>().apply {
            addAll(local.rows.keys); addAll(remote.rows.keys); addAll(local.tombstones.keys); addAll(remote.tombstones.keys)
        }
        for (k in keys) {
            val l = local.rows[k]
            val r = remote.rows[k]
            val lt = local.tombstones[k]
            val rt = remote.tombstones[k]
            when {
                l != null && r != null -> when {
                    r.modified > l.modified -> takeRemote += k
                    r.modified < l.modified -> remoteOutdated = true
                    else -> {
                        val t = tieBreak(k)
                        if (t > 0) takeRemote += k else if (t < 0) remoteOutdated = true
                    }
                }
                l != null -> if (rt != null && rt >= l.modified) deleteLocal[k] = rt else remoteOutdated = true
                r != null -> if (lt != null && lt >= r.modified) remoteOutdated = true else takeRemote += k
                else -> when {
                    rt != null && (lt == null || rt > lt) -> adopt[k] = rt
                    lt != null && (rt == null || lt > rt) -> remoteOutdated = true
                }
            }
        }

        // Which layers and objects survive the merge.
        fun survives(k: String) = (k in local.rows && k !in deleteLocal) || k in takeRemote
        val finalLayers = keys.filter { it.startsWith(LayerPrefix) && survives(it) }.toMutableSet()

        // A layer deleted on one device while the other drew on it comes back with the newer strokes on it; strokes
        // on a layer neither copy has any more go with it.
        for (k in keys) {
            if (!k.startsWith(ObjectPrefix) || !survives(k)) continue
            val row = if (k in takeRemote) remote.rows.getValue(k) else local.rows.getValue(k)
            val layer = row.layer ?: continue
            if (layer in finalLayers) continue
            when {
                layer in local.rows -> {
                    deleteLocal.remove(layer)
                    finalLayers += layer
                    remoteOutdated = true
                }
                layer in remote.rows -> {
                    takeRemote += layer
                    adopt.remove(layer)
                    finalLayers += layer
                }
                else -> {
                    val time = maxOf(local.tombstones[layer] ?: 0, remote.tombstones[layer] ?: 0, row.modified)
                    takeRemote -= k
                    if (k in local.rows) deleteLocal[k] = time else adopt[k] = time
                    remoteOutdated = true
                }
            }
        }

        val order = mergeOrder(local, remote, finalLayers)
        if (order != remote.layerOrder) remoteOutdated = true
        return Plan(takeRemote, deleteLocal, adopt, order.takeIf { it != local.layerOrder }, remoteOutdated)
    }

    /**
     * The side whose layer list changed last gives the order; layers only the other side has are placed right
     * above the nearest layer below them that is in the order (or at the bottom).
     */
    private fun mergeOrder(local: Side, remote: Side, finalLayers: Set<String>): List<String> {
        val (first, second) = if (remote.layersChanged > local.layersChanged) remote to local else local to remote
        val order = first.layerOrder.filter { it in finalLayers }.toMutableList()
        for ((i, k) in second.layerOrder.withIndex()) {
            if (k !in finalLayers || k in order) continue
            val below = second.layerOrder.subList(0, i).lastOrNull { it in order }
            order.add(if (below == null) 0 else order.indexOf(below) + 1, k)
        }
        // Layers in neither order (cannot normally happen) go on top, so none is lost.
        for (k in finalLayers.sorted()) if (k !in order) order += k
        return order
    }
}
