package org.depremrisk.app

/** Canlı modda bir bulgunun kareler arası kimliği; key aynı kaldıkça kutu animasyonla kayar. */
data class Track(val key: Int, val finding: Finding, val det: Detection, val lastSeen: Long)

/**
 * Yeni sonuçtaki kutuları önceki kutularla (aynı sınıf, en yüksek IoU) eşleştirir.
 * Kısa süre görünmeyen kutu hemen silinmez; titreşimi önler. Eski kutu holdMs sonra düşer.
 */
class Tracker(private val holdMs: Long = 700, private val minIou: Float = 0.2f) {
    private var nextKey = 0
    var tracks: List<Track> = emptyList()
        private set

    fun update(r: Analysis, now: Long): List<Track> {
        val byId = r.detections.associateBy { it.objectId }
        val unused = tracks.toMutableList()
        val fresh = r.findings.mapNotNull { f -> byId[f.objectIds.first()]?.let { d -> f to d } }.map { (f, d) ->
            val match = unused.filter { it.det.className == d.className }
                .maxByOrNull { iou(it.det, d) }?.takeIf { iou(it.det, d) >= minIou }
            if (match != null) unused.remove(match)
            Track(match?.key ?: nextKey++, f, d, now)
        }
        tracks = fresh + unused.filter { now - it.lastSeen < holdMs }
        return tracks
    }

    fun prune(now: Long): List<Track> {
        tracks = tracks.filter { now - it.lastSeen < holdMs }
        return tracks
    }

    companion object {
        fun iou(a: Detection, b: Detection): Float {
            val iw = maxOf(0f, minOf(a.x + a.w, b.x + b.w) - maxOf(a.x, b.x))
            val ih = maxOf(0f, minOf(a.y + a.h, b.y + b.h) - maxOf(a.y, b.y))
            val inter = iw * ih
            val union = a.w * a.h + b.w * b.h - inter
            return if (union > 0) inter / union else 0f
        }
    }
}
