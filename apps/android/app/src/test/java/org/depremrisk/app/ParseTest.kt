package org.depremrisk.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ParseTest {
    @Test
    fun parsesCompletedAnalysis() {
        val json = """{"analysisId":"a","mediaType":"photo","modelVersion":"m","ruleVersion":"r","status":"completed",
            "image":{"width":1200,"height":800},"message":null,"verifier":null,
            "detections":[{"objectId":"o0","className":"mirror","detectionConfidence":0.8,"x":0.1,"y":0.2,"w":0.3,"h":0.4}],
            "findings":[{"findingId":"f","objectIds":["o0"],"title":"Ayna","assessmentStatus":"needs_info","verified":true,
            "reasons":["r1","r2"],"unknowns":["u"],"recommendation":"rec","question":"q?"}]}"""
        val a = parseAnalysis(JSONObject(json))
        assertEquals(1200, a.width)
        assertEquals(0.3f, a.detections[0].w)
        assertEquals(listOf("r1", "r2"), a.findings[0].reasons)
        assertFalse(a.findings[0].notAssessable)
        assertNull(a.message)
        assertEquals("medium", a.findings[0].priority) // eski sunucu yanıtında alan yoksa
    }
}
