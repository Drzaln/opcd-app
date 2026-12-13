package dev.opencode.mobile.ui.chat

import androidx.compose.runtime.Immutable
import dev.opencode.mobile.data.model.Message
import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.model.Part
import dev.opencode.mobile.data.model.Tokens
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The chat list is a sequence of *turns*: a user message followed by every assistant step it
 * produced. Both API generations store one message per model step (1.x puts step parts in each
 * message, 2.x stores each step as its own `assistant` message), so grouping consecutive assistant
 * messages is what turns a tool-heavy reply into one byline and one usage line.
 *
 * Pure so the reducer is unit-tested without Android or a server.
 */
@Immutable
sealed interface ChatEntry {
    /** Stable key for the lazy list: paging in older messages must not move a visible turn. */
    val key: String

    @Immutable
    data class User(val message: MessageData) : ChatEntry {
        override val key: String get() = "user:${message.info.id}"
    }

    @Immutable
    data class Turn(val steps: List<MessageData>) : ChatEntry {
        override val key: String get() = "turn:${steps.first().info.id}"
    }
}

fun groupChatTurns(messages: List<MessageData>): List<ChatEntry> {
    val entries = ArrayList<ChatEntry>(messages.size)
    var steps: MutableList<MessageData>? = null
    fun flush() {
        steps?.takeIf { it.isNotEmpty() }?.let { entries += ChatEntry.Turn(it.toList()) }
        steps = null
    }
    for (message in messages) {
        when (message.info.role) {
            "assistant" -> (steps ?: ArrayList<MessageData>().also { steps = it }) += message
            "user" -> {
                flush()
                entries += ChatEntry.User(message)
            }
            else -> {
                // opencode 2.x also lists turn markers (`idle`, sometimes `system`) with no content.
                // Keep a row only when it actually has something to show; a blank bubble would read
                // like an empty user message between every turn.
                val visible = message.parts.any {
                    (it.type == "text" && it.text.isNotBlank()) || it.type == "file" ||
                        it.type == "tool" || it.type == "reasoning"
                }
                if (visible) {
                    flush()
                    entries += ChatEntry.User(message)
                }
            }
        }
    }
    flush()
    return entries
}

/** Every text part of a turn, in step order, for copy/share. */
fun turnText(turn: ChatEntry.Turn): String =
    turn.steps.flatMap { message -> message.parts.filter { it.type == "text" }.map { it.text } }
        .joinToString("\n").trim()

/** The agent shown in the turn's single byline: the first non-blank one, else the first mode. */
fun turnAgent(turn: ChatEntry.Turn): String? {
    for (step in turn.steps) {
        step.info.agent?.takeIf { it.isNotBlank() }?.let { return it }
        step.info.mode?.takeIf { it.isNotBlank() }?.let { return it }
        step.parts.firstOrNull { it.agent.isNotBlank() }?.agent?.let { return it }
    }
    return null
}

/** Provider/model used for the byline: the last step that knows one (they are normally all equal). */
fun turnModel(turn: ChatEntry.Turn): Message? =
    turn.steps.lastOrNull { !it.info.providerID.isNullOrBlank() || !it.info.modelID.isNullOrBlank() }?.info

/** Summed usage for the whole turn; context percentage comes from the last step's token counts. */
data class TurnUsage(
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
    val cost: Double = 0.0,
    val contextTokens: Long = 0,
    val contextLimit: Long = 0,
) {
    val hasTokens: Boolean get() = input + output + reasoning + cacheRead + cacheWrite > 0
    val contextPercent: Int? get() = if (contextLimit > 0) ((contextTokens * 100.0) / contextLimit).roundToInt() else null
}

fun turnUsage(turn: ChatEntry.Turn, contextLimit: (providerId: String?, modelId: String?) -> Long = { _, _ -> 0L }): TurnUsage {
    var input = 0L
    var output = 0L
    var reasoning = 0L
    var cacheRead = 0L
    var cacheWrite = 0L
    var cost = 0.0
    var last: Message? = null
    for (step in turn.steps) {
        val info = step.info
        info.tokens?.let { tokens ->
            input += tokens.input
            output += tokens.output
            reasoning += tokens.reasoning
            cacheRead += tokens.cache.read
            cacheWrite += tokens.cache.write
            last = info
        }
        cost += info.cost ?: 0.0
    }
    val contextTokens = last?.tokens?.let(::tokenTotal)
        ?: (input + output + reasoning + cacheRead + cacheWrite)
    val limit = last?.let { contextLimit(it.providerID, it.modelID) } ?: 0L
    return TurnUsage(input, output, reasoning, cacheRead, cacheWrite, cost, contextTokens, limit)
}

fun tokenTotal(tokens: Tokens): Long =
    tokens.input + tokens.output + tokens.reasoning + tokens.cache.read + tokens.cache.write

/** One compact usage line ("in 1,240 · out 318 · ctx 23% · $0.0042"), null when there is nothing. */
fun formatUsage(usage: TurnUsage): String? {
    if (!usage.hasTokens && usage.cost <= 0.0) return null
    val bits = ArrayList<String>(4)
    if (usage.hasTokens) {
        bits += "in ${formatCount(usage.input)}"
        bits += "out ${formatCount(usage.output)}"
    }
    usage.contextPercent?.let { bits += "ctx $it%" }
    if (usage.cost > 0.0) bits += formatCost(usage.cost)
    return bits.joinToString(" · ")
}

fun formatCount(value: Long): String = String.format(Locale.US, "%,d", value)

fun formatCost(value: Double): String =
    "$" + if (value >= 0.01) String.format(Locale.US, "%.2f", value) else String.format(Locale.US, "%.4f", value)

/** What the collapsed activity card summarises for a turn. */
data class TurnStats(
    val steps: Int = 0,
    val toolCalls: Int = 0,
    val filesChanged: Int = 0,
    val running: Boolean = false,
    val failed: Boolean = false,
    val hasReasoning: Boolean = false,
)

fun turnStats(turn: ChatEntry.Turn): TurnStats {
    val files = LinkedHashSet<String>()
    var failed = false
    val activity = ArrayList<Part>()
    for (step in turn.steps) {
        if (step.info.error != null) failed = true
        for (part in step.parts) {
            when (part.type) {
                "tool", "reasoning" -> activity += part
                "patch" -> files += part.files
            }
        }
    }
    val stats = collectActivityStats(activity, files)
    return stats.copy(steps = turn.steps.size, failed = stats.failed || failed)
}

/** Summary for one collapsible run of tool/reasoning parts (each turn may have several). */
fun activityStats(parts: List<Part>): TurnStats = collectActivityStats(parts, LinkedHashSet())

private fun collectActivityStats(parts: List<Part>, files: MutableSet<String>): TurnStats {
    var tools = 0
    var running = false
    var failed = false
    var reasoning = false
    for (part in parts) {
        when (part.type) {
            "tool" -> {
                tools++
                val status = part.state?.status.orEmpty()
                if (status == "running" || status == "pending") running = true
                if (status == "error") failed = true
                if (isEditTool(part.tool)) {
                    toolSubjectPath(part.state?.input)?.let { files += it }
                }
            }
            "reasoning" -> if (part.text.isNotBlank()) reasoning = true
        }
    }
    return TurnStats(
        toolCalls = tools,
        filesChanged = files.size,
        running = running,
        failed = failed,
        hasReasoning = reasoning,
    )
}

/** Tool names that change files (used for the activity summary's "N files changed"). */
fun isEditTool(tool: String): Boolean =
    tool.substringAfterLast('_').lowercase() in setOf("edit", "write", "patch", "multiedit", "applypatch")

/** The path a tool worked on, from its input. */
fun toolSubjectPath(input: JsonObject?): String? {
    val obj = input ?: return null
    for (key in listOf("filePath", "path", "file", "filename")) {
        val value = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
        if (value.isNotBlank()) return value
    }
    return null
}

/** The one-line subject shown next to a tool name: title, else path tail, command, pattern, … */
fun toolSubject(input: JsonObject?): String {
    val obj = input ?: return ""
    for (key in listOf("filePath", "path", "command", "pattern", "url", "query", "description")) {
        val value = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: continue
        if (value.isNotBlank()) {
            return if (key == "filePath" || key == "path") {
                value.trimEnd('/').split('/').takeLast(3).joinToString("/")
            } else {
                value.lineSequence().first()
            }
        }
    }
    return ""
}

/** Event filtering: a stream event without a session id belongs to the instance-scoped stream. */
fun belongsToSession(eventSessionId: String?, sessionId: String): Boolean =
    eventSessionId.isNullOrEmpty() || eventSessionId == sessionId

/** Text lengths that should move the tail: new part, new message, or another ~120 streamed chars. */
data class TailSignature(val lastId: String?, val parts: Int, val streamedBucket: Int)

fun tailSignature(messages: List<MessageData>): TailSignature {
    val last = messages.lastOrNull()
    val length = last?.parts?.sumOf { part -> part.text.length + (part.state?.output?.length ?: 0) } ?: 0
    return TailSignature(last?.info?.id, last?.parts?.size ?: 0, length / 120)
}

/**
 * One rendered piece of a turn, in stream order: content parts stay where the model emitted
 * them, and each consecutive run of tool/reasoning parts collapses into its own activity card.
 */
@Immutable
sealed interface TurnBlock {
    @Immutable
    data class Content(val part: Part) : TurnBlock

    @Immutable
    data class Activity(val parts: List<Part>) : TurnBlock
}

fun turnBlocks(turn: ChatEntry.Turn): List<TurnBlock> {
    val blocks = ArrayList<TurnBlock>()
    for (step in turn.steps) {
        for (part in step.parts) {
            when {
                part.type == "tool" || part.type == "reasoning" -> {
                    val last = blocks.lastOrNull()
                    if (last is TurnBlock.Activity) {
                        blocks[blocks.lastIndex] = last.copy(parts = last.parts + part)
                    } else {
                        blocks += TurnBlock.Activity(listOf(part))
                    }
                }
                part.type == "text" && part.text.isBlank() -> Unit
                else -> blocks += TurnBlock.Content(part)
            }
        }
    }
    return blocks
}
