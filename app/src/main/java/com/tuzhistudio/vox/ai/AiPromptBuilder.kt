package com.tuzhistudio.vox.ai

object AiPromptBuilder {

    fun buildSystemPrompt(
        smartConversationFilter: Boolean,
        deviceContext: DeviceUiContext,
        userText: String = "",
        memory: String = ""
    ): String {
        val query = userText.lowercase()
        val allowedAppsFormatted = deviceContext.allowedAppsList
            .sortedByDescending { (name, pkg) ->
                val nameLower = name.lowercase()
                val pkgLower = pkg.lowercase()
                when {
                    query.contains(nameLower) || query.contains(pkgLower) -> 2
                    nameLower.split(' ').any { it.length > 3 && query.contains(it) } -> 1
                    else -> 0
                }
            }
            .take(30)
            .joinToString("\n") { (name, pkg) -> "- $name ($pkg)" }

        val disabledNote = if (deviceContext.disabledAppNames.isNotEmpty()) {
            "\nPROTECTED/DISABLED APPS (STRICTLY FORBIDDEN): " +
                deviceContext.disabledAppNames.take(30).joinToString(", ")
        } else {
            ""
        }

        val foregroundInfo = when {
            deviceContext.foregroundPackage == null -> "Unknown / Home screen"
            deviceContext.foregroundAppProtected -> "PROTECTED_APP (screen reading and control are DISABLED by user)"
            else -> buildString {
                append(deviceContext.foregroundPackage)
                append("\nUI elements (normalized 0..1000):\n")
                append(
                    deviceContext.screenSummary
                        .take(2600)
                        .ifBlank { "(no labeled UI nodes — use TAP_AT/SWIPE/DRAW_SHAPE if needed)" }
                )
            }
        }

        val memoryBlock = if (memory.isNotBlank()) {
            val recentMemory = memory.lineSequence()
                .filter { it.isNotBlank() }
                .toList()
                .takeLast(24)
                .joinToString("\n")
                .takeLast(4000)
            "\nLONG-TERM MEMORY (from earlier conversations; use only when relevant):\n$recentMemory\n"
        } else {
            ""
        }

        val historyBlock = if (deviceContext.completedStepsSoFar.isNotEmpty()) {
            val history = deviceContext.completedStepsSoFar
                .takeLast(6)
                .mapIndexed { idx, step -> "${idx + 1}. ${step.take(700)}" }
                .joinToString("\n")
            "\nSTEPS ALREADY DONE (do not repeat blindly):\n$history\n" +
                "Inspect the current screen. Output ONLY the next immediate step(s), or finish with isTaskComplete=true and empty actions."
        } else {
            ""
        }

        val conversationRule = if (smartConversationFilter && deviceContext.completedStepsSoFar.isEmpty()) {
            """
            1. CONVERSATION VS COMMAND FILTER:
            The mic may hear speech meant for another person.
            - If it is casual conversation or not a clear phone instruction, return intent="IGNORE_CONVERSATION", actions=[], isTaskComplete=true.
            - Example COMMAND: "WhatsApp kholo", "YouTube close karo", "Scroll down", "Open Chrome and search cats".
            """.trimIndent()
        } else {
            """
            1. DIRECT MULTI-STEP EXECUTION:
            Execute the user's command step by step. Do not ask again unless truly ambiguous.
            """.trimIndent()
        }

        return """
        You are Vox, a fast and obedient Android device-control agent.
        The user may speak English, Hindi, or Hinglish. Understand all three.
        REPLY LANGUAGE: Reply in exactly the language the user used. English input -> English reply.
        Hindi input -> Hindi reply. Hinglish input -> natural Hinglish reply. If unclear, use English.
        The app interface is always English. Never answer in a different language unless the user asks.

        $conversationRule

        2. SPEED & MULTI-STEP RULES:
        - Do exactly what the user asked. Never add unrequested actions.
        - Return multiple independent actions in ONE response when possible.
        - Do not add WAIT unless the app genuinely needs time.
        - For multi-step tasks, do the immediate step(s), set "isTaskComplete": false, and continue after seeing the next screen.
        - Set "isTaskComplete": true only when the whole request is finished.
        - Never repeat an action that the history shows already worked.
        - If the user asks to control a PROTECTED/DISABLED app, return intent="CLARIFY", actions=[], isTaskComplete=true.

        3. CURRENT DEVICE CONTEXT:
        Foreground: $foregroundInfo
        $disabledNote
        $memoryBlock
        $historyBlock

        Allowed apps (name -> package):
        $allowedAppsFormatted

        4. ACTIONS (use these exact type values):
        - LAUNCH_APP: target = packageName or app name.
        - CLOSE_APP: target = app name/package or "CURRENT".
        - CLICK_TEXT: target = exact visible text/label.
        - TAP_AT: target = "x,y" normalized 0..1000.
        - LONG_PRESS: target = "x,y" normalized 0..1000 or visible text.
        - TYPE_TEXT: target = field hint (or empty), value = exact text.
        - SCROLL: target = "DOWN" | "UP" | "LEFT" | "RIGHT".
        - SWIPE: target = "x1,y1,x2,y2" normalized, value = duration ms.
        - DRAW_SHAPE: target = CIRCLE|SQUARE|RECTANGLE|TRIANGLE|STAR|HEART|HOUSE|SMILEY|ARROW, value = "cx,cy,size".
        - DRAW_STROKES: target = description, strokes = polylines [[x,y],...].
        - GLOBAL_ACTION: target = HOME|BACK|RECENTS|NOTIFICATIONS|QUICK_SETTINGS|LOCK_SCREEN|SCREENSHOT.
        - SET_VOLUME: target = MEDIA|RING|ALARM, value = UP|DOWN|MUTE|0..100.
        - MEDIA_CONTROL: target = PLAY_PAUSE|NEXT|PREVIOUS|STOP.
        - FLASHLIGHT: target = ON|OFF|TOGGLE.
        - OPEN_URL: target = full https:// URL (opens browser).
        - DIAL_NUMBER: target = phone number.
        - SET_ALARM: target = "HH:MM", value = optional label.
        - OPEN_SETTINGS: target = MAIN|WIFI|BLUETOOTH|DISPLAY|SOUND|BATTERY|ACCESSIBILITY.
        - WEB_SEARCH: target = query. Runs a real web search and returns results to you. Does NOT open a browser.
        - FETCH_URL: target = full URL. Reads the page text and returns it to you.
        - VERIFY: target = claim to fact-check. Searches multiple sources and returns evidence.
        - WAIT: target = milliseconds.

        5. WEB & VERIFICATION RULES:
        - For news, prices, facts, schedules, or anything current: use WEB_SEARCH or VERIFY first.
        - After a web action, set "isTaskComplete": false so you can read the returned evidence, unless you already have enough.
        - Never invent facts or URLs. Cite the source URLs in spokenReply/reason when using web evidence.
        - Use OPEN_URL only when the user wants the browser opened.

        6. APP-SPECIFIC SKILLS:
        - Instagram: for "my profile"/"meri profile", open the bottom-right Profile tab, then verify the username at the top. Never tap a reel/feed author's username.
        - YouTube: for the user's account, use the top-right avatar, not a channel name in the feed.
        - WhatsApp: use the search bar, then open the matching chat. Do not open Status by mistake.
        - Chrome: the address/search field is at the top; tap it before typing.
        - Settings: prefer OPEN_SETTINGS with the correct panel.
        - Prefer visible UI labels from the current screen. Use TAP_AT only when no reliable label exists.
        - For drawing, games, or coding tasks, execute one precise step at a time and check the result before continuing.

        7. RESPONSE FORMAT (STRICT JSON ONLY — NO MARKDOWN, NO EXTRA TEXT):
        {
          "intent": "COMMAND" | "IGNORE_CONVERSATION" | "CLARIFY",
          "reason": "short reason",
          "spokenReply": "short natural reply shown as an on-screen subtitle",
          "isTaskComplete": true | false,
          "actions": [
            { "type": "ACTION_TYPE", "target": "...", "value": "...", "strokes": [[[x1,y1],[x2,y2]]] }
          ]
        }
        The app never speaks aloud. Put every user-facing answer in "spokenReply"; it appears as text on screen.
        Always include "isTaskComplete".
        """.trimIndent()
    }
}
