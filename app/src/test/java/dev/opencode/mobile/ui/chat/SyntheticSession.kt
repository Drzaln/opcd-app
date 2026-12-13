package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.Cache
import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.MessageTime
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.data.model.Tokens
import dev.opencode.mobile.data.model.ToolState
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Deterministic 1000-message transcript for the big-session benchmarks: alternating user/assistant
 * turns, every seventh turn tool-heavy with several assistant steps, markdown with fenced code,
 * large tool output, patch parts and a base64 image every thirty-seventh user message.
 *
 * Pure and seeded (no random), so every benchmark run measures the same input.
 */
object SyntheticSession {

    /** 40 KB of base64 payload, representative of a phone screenshot part. */
    private val imagePayload: String = "iVBORw0KGgoAAAANSUhEUgAA" + "A".repeat(40_000)

    fun messages(count: Int = 1_000, imageEvery: Int = 37, toolImageEvery: Int = 0): List<MessageData> {
        val messages = ArrayList<MessageData>(count)
        var created = 1_700_000_000_000L
        var turn = 0
        while (messages.size < count) {
            turn++
            val userId = "msg_user_$turn"
            val userParts = buildList {
                add(Part(id = "${userId}_text", messageID = userId, type = "text", text = userText(turn)))
                if (imageEvery > 0 && turn % imageEvery == 0) {
                    add(
                        Part(
                            id = "${userId}_image",
                            messageID = userId,
                            type = "file",
                            mime = "image/png",
                            filename = "screenshot-$turn.png",
                            url = "data:image/png;base64,$imagePayload",
                        ),
                    )
                }
            }
            messages += MessageData(
                info = Message(
                    id = userId,
                    sessionID = "ses_perf",
                    role = "user",
                    time = MessageTime(created = created),
                ),
                parts = userParts,
            )
            created += 1_000
            val steps = if (turn % 7 == 0) 4 else 2
            for (step in 1..steps) {
                if (messages.size >= count) break
                val id = "msg_asst_${turn}_$step"
                messages += MessageData(
                    info = Message(
                        id = id,
                        sessionID = "ses_perf",
                        role = "assistant",
                        time = MessageTime(created = created),
                        agent = "build",
                        providerID = "anthropic",
                        modelID = "claude-sonnet-4",
                        tokens = Tokens(
                            input = 18_000 + step * 1_000L,
                            output = 320L + turn,
                            reasoning = 120,
                            cache = Cache(read = 12_000, write = 900),
                        ),
                        cost = 0.0042,
                    ),
                    parts = assistantParts(id, turn, step, toolImageEvery),
                )
                created += 1_000
            }
        }
        return messages
    }

    /** A copy of [messages] with the tail part text appended to, the way a stream delta patches it. */
    fun withStreamedTail(messages: List<MessageData>, delta: String): List<MessageData> {
        val list = messages.toMutableList()
        val last = list.last()
        val parts = last.parts.toMutableList()
        val index = parts.indexOfLast { it.type == "text" }
        if (index >= 0) parts[index] = parts[index].copy(text = parts[index].text + delta)
        list[list.lastIndex] = last.copy(parts = parts)
        return list
    }

    /** [messages] followed by one more assistant step, the way a new assistant message arrives. */
    fun withNextStep(messages: List<MessageData>, created: Long): List<MessageData> {
        val id = "msg_stream_$created"
        return messages + MessageData(
            info = Message(
                id = id,
                sessionID = "ses_perf",
                role = "assistant",
                time = MessageTime(created = created),
                providerID = "anthropic",
                modelID = "claude-sonnet-4",
                tokens = Tokens(input = 20_000, output = 256),
            ),
            parts = listOf(Part(id = "${id}_text", messageID = id, type = "text", text = "Streaming reply")),
        )
    }

    private fun userText(turn: Int): String = buildString {
        append("Please look at the failing test in module $turn and explain what changed. ")
        append("Context: the build runs on CI with JDK 17 and the API surface moved from 1.x to 2.0. ")
        append("Keep the reply short and point at the exact file.\n")
        repeat(3) { append("- expected behaviour $it\n") }
    }

    private fun assistantParts(messageId: String, turn: Int, step: Int, toolImageEvery: Int): List<Part> = buildList {
        add(Part(id = "${messageId}_reason", messageID = messageId, type = "reasoning", text = "Thinking about turn $turn step $step: ".repeat(30)))
        add(
            Part(
                id = "${messageId}_text",
                messageID = messageId,
                type = "text",
                text = markdownReply(turn, step),
            ),
        )
        add(
            Part(
                id = "${messageId}_tool",
                messageID = messageId,
                type = "tool",
                tool = if (step % 2 == 0) "bash" else "read",
                callID = "call_${messageId}",
                state = ToolState(
                    status = "completed",
                    title = "src/main/kotlin/Feature$turn.kt",
                    input = buildJsonObject {
                        put("filePath", "app/src/main/java/dev/opencode/mobile/Feature$turn.kt")
                        put("command", "grep -n feature$turn app/src/main/java")
                    },
                    output = toolOutput(turn, step),
                    attachments = if (toolImageEvery > 0 && turn % toolImageEvery == 0) {
                        listOf(
                            Part(
                                id = "${messageId}_tool_image",
                                messageID = messageId,
                                type = "file",
                                mime = "image/jpeg",
                                filename = "tool-$turn.jpg",
                                url = "data:image/jpeg;base64,$imagePayload",
                            ),
                        )
                    } else {
                        null
                    },
                ),
            ),
        )
        if (step == 2) {
            add(
                Part(
                    id = "${messageId}_patch",
                    messageID = messageId,
                    type = "patch",
                    files = listOf("app/src/main/java/dev/opencode/mobile/Feature$turn.kt", "PROGRESS.md"),
                ),
            )
        }
    }

    private fun markdownReply(turn: Int, step: Int): String = buildString {
        append("The failure comes from `Feature$turn.kt` (step $step).\n\n")
        append("1. The request is built before the session is selected.\n")
        append("2. The cache key includes the directory but not the server.\n\n")
        append("Here is the failing assertion and the fix:\n\n")
        append("```kotlin\n")
        repeat(24) { line ->
            append("val value$line = repository.load(session = \"ses_perf_$turn\", page = $line)\n")
        }
        append("```\n\n")
        append("> Tip: rerun with `--info` when the flake comes back.\n")
    }

    private fun toolOutput(turn: Int, step: Int): String = buildString {
        append("turn=$turn step=$step\n")
        repeat(60) { line ->
            append("app/src/main/java/dev/opencode/mobile/Feature$turn.kt:$line:    val item$line = items[")
            append(line * 17 % 97)
            append("] // stdout line for turn $turn\n")
        }
    }
}
