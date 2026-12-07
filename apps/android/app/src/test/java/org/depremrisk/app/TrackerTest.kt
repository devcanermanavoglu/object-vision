package org.depremrisk.app

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackerTest {
    private fun det(id: String, cls: String, x: Float) = Detection(id, cls, 0.9, x, 0.2f, 0.3f, 0.3f)
    private fun finding(id: String) = Finding("f$id", listOf(id), "t", false, listOf("r"), listOf(), "rec", "q?")
    private fun result(vararg d: Detection) = Analysis(true, null, 640, 480, d.toList(), d.map { finding(it.objectId) }, "m", null)

    @Test
    fun keepsKeyWhenBoxMovesSlightly() {
        val t = Tracker()
        val k = t.update(result(det("a", "vase", 0.1f)), 0).single().key
        assertEquals(k, t.update(result(det("b", "vase", 0.15f)), 250).single().key)
    }

    @Test
    fun newKeyForDifferentClassOrFarBox() {
        val t = Tracker()
        val k = t.update(result(det("a", "vase", 0.1f)), 0).single().key
        val keys = t.update(result(det("b", "mirror", 0.1f), det("c", "vase", 0.65f)), 250).map { it.key }
        assert(k !in keys.take(2)) { "yeni kutular eski anahtarı almamalı" }
    }

    @Test
    fun holdsMissingBoxBrieflyThenDrops() {
        val t = Tracker(holdMs = 700)
        t.update(result(det("a", "vase", 0.1f)), 0)
        assertEquals(1, t.update(result(), 300).size) // bir kare kaçtı: kutu duruyor
        assertEquals(0, t.prune(800).size)              // süre doldu: silindi
    }
}
