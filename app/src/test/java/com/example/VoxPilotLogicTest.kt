package com.example

import com.example.accessibility.ShapePathGenerator
import com.example.ai.AiActionStep
import com.example.ai.AiIntentType
import com.example.ai.MultiProviderAiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxPilotLogicTest {

    private val client = MultiProviderAiClient()

    @Test
    fun parseDecision_ignoresConversationCleanly() {
        val raw = """
            ```json
            {
              "intent": "IGNORE_CONVERSATION",
              "reason": "User is speaking to another person",
              "spokenReply": "",
              "isTaskComplete": true,
              "actions": []
            }
            ```
        """.trimIndent()

        val decision = client.parseDecision(raw)
        assertEquals(AiIntentType.IGNORE_CONVERSATION, decision.intent)
        assertTrue(decision.actions.isEmpty())
    }

    @Test
    fun parseDecision_parsesMultiStepAndDrawingStrokes() {
        val raw = """
            {
              "intent": "COMMAND",
              "reason": "Drawing a custom triangle on canvas",
              "spokenReply": "Drawing now",
              "isTaskComplete": false,
              "actions": [
                {
                  "type": "DRAW_STROKES",
                  "target": "triangle",
                  "value": "",
                  "strokes": [[[500, 300], [300, 700], [700, 700], [500, 300]]]
                }
              ]
            }
        """.trimIndent()

        val decision = client.parseDecision(raw)
        assertEquals(AiIntentType.COMMAND, decision.intent)
        assertFalse(decision.isTaskComplete)
        assertEquals(1, decision.actions.size)
        assertEquals("DRAW_STROKES", decision.actions[0].type)
        assertEquals(1, decision.actions[0].strokes.size)
        assertEquals(4, decision.actions[0].strokes[0].size)
        assertEquals(500f to 300f, decision.actions[0].strokes[0][0])
    }

    @Test
    fun shapePathGenerator_generatesHouseMultiStroke() {
        val strokes = ShapePathGenerator.generateShapeStrokes("HOUSE")
        assertEquals(3, strokes.size)
        assertTrue(strokes.all { it.size >= 2 })
    }
}
