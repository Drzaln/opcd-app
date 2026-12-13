package dev.opencode.mobile.ui.chat

import dev.opencode.mobile.data.model.MessageData
import dev.opencode.mobile.data.cache.CachePolicy
import dev.opencode.mobile.ui.common.CodeHighlighter
import dev.opencode.mobile.ui.common.parseBlocks
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Big-session benchmark: a deterministic 1000-message transcript (see [SyntheticSession]) timed
 * through every path the chat runs on load and on each stream delta. It writes
 * `build/reports/perf/chat-perf.txt` so before/after runs can be compared; JUnit keeps it green by
 * asserting only correctness plus generous absolute budgets (a failure means a path regressed by an
 * order of magnitude, not that a busy CI box was 2x slower).
 *
 * Run: `./gradlew :app:testDebugUnitTest --tests '*ChatBigSessionPerfTest*'`
 */
class ChatBigSessionPerfTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun syntheticBigSessionBenchmarks() {
        val messages = SyntheticSession.messages(1_000)
        assertEquals(1_000, messages.size)
        val imageHeavy = SyntheticSession.messages(1_000, imageEvery = 4, toolImageEvery = 5)
        val page = messages.takeLast(50)
        val encodedPage = json.encodeToJsonElement(page).let { it as JsonArray }
        val encodedAll = json.encodeToJsonElement(messages).let { it as JsonArray }

        // Inputs used by the per-delta benchmarks: a patched tail and one new assistant step.
        val streamed = SyntheticSession.withStreamedTail(messages, " and the build is green.")
        val nextStep = SyntheticSession.withNextStep(messages, created = 1_800_000_000_000L)

        val lines = ArrayList<String>()
        fun bench(label: String, iterations: Int = 12, block: () -> Any?) {
            val ms = medianMs(iterations, block)
            lines += "${label.padEnd(52)} ${"%.3f".format(ms)} ms"
        }

        bench("json.decode 50-message page") { decode(encodedPage) }
        bench("json.decode 1000 messages", iterations = 6) { decode(encodedAll) }

        bench("groupChatTurns(1000) cold") { groupChatTurns(messages) }
        bench("groupChatTurns(1000) after tail delta") { groupChatTurns(streamed) }
        bench("groupChatTurns(1000) after new step") { groupChatTurns(nextStep) }

        val turnSequence = medianMs(6) {
            val cache = ChatTurnCache()
            var current = messages
            cache.entries(current)
            repeat(25) { i ->
                current = SyntheticSession.withStreamedTail(current, " delta $i")
                cache.entries(current)
            }
        }
        lines += "ChatTurnCache: 25 streaming deltas (total)".padEnd(52) + " " + "%.3f".format(turnSequence) + " ms"
        lines += "ChatTurnCache: per streaming delta".padEnd(52) + " " + "%.4f".format(turnSequence / 25) + " ms"

        val entries = groupChatTurns(messages)
        bench("derive all turns (text/stats/blocks/usage)", iterations = 6) { derive(entries) }
        bench("derive last turn only (streaming frame)") { deriveLast(entries) }

        bench("sessionImages(1000) cold", iterations = 6) { sessionImages(messages) }
        bench("sessionImages(1000) after tail delta", iterations = 6) { sessionImages(streamed) }
        bench("sessionImages(image-heavy 1000)", iterations = 6) { sessionImages(imageHeavy) }
        bench("sessionImages(image-heavy) after delta", iterations = 6) {
            sessionImages(SyntheticSession.withStreamedTail(imageHeavy, " tail"))
        }
        val imageSequence = medianMs(6) {
            val cache = SessionImagesCache()
            var current = imageHeavy
            cache.images(current)
            repeat(25) { i ->
                current = SyntheticSession.withStreamedTail(current, " delta $i")
                cache.images(current)
            }
        }
        lines += "SessionImagesCache: 25 streaming deltas (total)".padEnd(52) + " " + "%.3f".format(imageSequence) + " ms"
        lines += "SessionImagesCache: per streaming delta".padEnd(52) + " " + "%.4f".format(imageSequence / 25) + " ms"

        val reply = (messages.first { it.info.role == "assistant" }.parts.first { it.type == "text" }).text
        bench("markdown parse per assistant reply") { parseBlocks(reply) }
        bench("code highlight per fenced block (kotlin)") {
            CodeHighlighter.highlight(reply.substringAfter("```kotlin\n").substringBefore("```"), "kotlin")
        }
        bench("searchChat(1000, common word)", iterations = 6) { searchChat(messages, "feature") }

        bench("mergeNewestMessages(1000, page 6)") {
            mergeNewestMessages(messages, messages.takeLast(6).map { it.copy(info = it.info.copy(cost = 0.1)) })
        }
        bench("cache encode last 50 messages") { json.encodeToString(ListSerializer(MessageData.serializer()), page) }
        val imagePage = imageHeavy.takeLast(50)
        val imagePageJson = json.encodeToString(ListSerializer(MessageData.serializer()), imagePage)
        val capped = chatCachePayload(json, imagePage)!!
        lines += "cache page bytes (normal 50)".padEnd(52) + " " + CachePolicy.payloadBytes(json.encodeToString(ListSerializer(MessageData.serializer()), page)) + " B"
        lines += "cache page bytes (image-heavy 50)".padEnd(52) + " " + CachePolicy.payloadBytes(imagePageJson) + " B"
        lines += "cache payload cap: image-heavy page stored".padEnd(52) + " " + CachePolicy.payloadBytes(capped) + " B / limit ${CachePolicy.MAX_PAYLOAD_BYTES} B"
        bench("chatCachePayload(image-heavy 50)") { chatCachePayload(json, imagePage) }
        // A tool-heavy page (100 KB outputs) is the case that used to produce an unreadable row.
        val hugePage = page.map { m ->
            m.copy(parts = m.parts.map { p -> p.state?.let { s -> p.copy(state = s.copy(output = "x".repeat(100_000))) } ?: p })
        }
        val hugeJson = json.encodeToString(ListSerializer(MessageData.serializer()), hugePage)
        val hugeCapped = chatCachePayload(json, hugePage)!!
        val kept = json.decodeFromString(ListSerializer(MessageData.serializer()), hugeCapped).size
        lines += "cache page bytes (100 KB tool page).".padEnd(52) + " " + CachePolicy.payloadBytes(hugeJson) + " B"
        lines += "cache payload cap: 100 KB page stored".padEnd(52) + " " + CachePolicy.payloadBytes(hugeCapped) + " B ($kept/${hugePage.size} messages)"

        bench("frame: group+images+last-turn after delta") {
            val grouped = groupChatTurns(streamed)
            val images = sessionImages(streamed)
            deriveLast(grouped)
            images
        }
        val cachedFrame = medianMs(6) {
            val turns = ChatTurnCache()
            val images = SessionImagesCache()
            var current = imageHeavy
            turns.entries(current)
            images.images(current)
            repeat(25) { i ->
                current = SyntheticSession.withStreamedTail(current, " delta $i")
                val grouped = turns.entries(current)
                images.images(current)
                deriveLast(grouped)
            }
        }
        lines += "frame (cached): 25 streaming deltas".padEnd(52) + " " + "%.3f".format(cachedFrame) + " ms"
        lines += "frame (cached): per streaming delta".padEnd(52) + " " + "%.4f".format(cachedFrame / 25) + " ms"

        val report = buildString {
            appendLine("# chat big-session benchmark")
            appendLine("messages=1000 entries=${entries.size} images=${sessionImages(messages).size}")
            lines.forEach { appendLine(it) }
        }
        val file = File("build/reports/perf/chat-perf.txt")
        file.parentFile.mkdirs()
        file.writeText(report)
        println(report)

        // Generous ceilings: catch an accidental O(n^2)/full-refetch regression, not noise.
        assertTrue("grouping a 1000-message list must stay well under a second", medianMs(1) { groupChatTurns(messages) } < 1_000.0)
        assertTrue("a delta frame must stay well under a second", medianMs(1) {
            val grouped = groupChatTurns(streamed)
            sessionImages(streamed)
            deriveLast(grouped)
        } < 1_000.0)
        assertEquals(entries.map { it.key }, groupChatTurns(messages).map { it.key })

        // The incremental paths must be indistinguishable from a full rebuild.
        val turnCache = ChatTurnCache()
        assertEquals(groupChatTurns(messages), turnCache.entries(messages))
        assertEquals(groupChatTurns(streamed), turnCache.entries(streamed))
        assertEquals(groupChatTurns(nextStep), turnCache.entries(nextStep))
        val streamedImages = SyntheticSession.withStreamedTail(imageHeavy, " tail")
        val imageCache = SessionImagesCache()
        assertEquals(sessionImages(imageHeavy), imageCache.images(imageHeavy))
        assertEquals(sessionImages(streamedImages), imageCache.images(streamedImages))
    }

    private fun decode(array: JsonArray): List<MessageData> =
        array.mapNotNull { element -> runCatching { json.decodeFromJsonElement<MessageData>(element) }.getOrNull() }

    private fun derive(entries: List<ChatEntry>): Int {
        var sink = 0
        for (entry in entries) {
            if (entry !is ChatEntry.Turn) continue
            sink += turnText(entry).length
            sink += turnStats(entry).toolCalls
            sink += turnBlocks(entry).size
            sink += turnUsage(entry) { _, _ -> 200_000L }.contextTokens.toInt()
            for (block in turnBlocks(entry)) {
                if (block is TurnBlock.Activity) sink += activityStats(block.parts).toolCalls
            }
        }
        return sink
    }

    private fun deriveLast(entries: List<ChatEntry>): Int {
        val turn = entries.lastOrNull { it is ChatEntry.Turn } as? ChatEntry.Turn ?: return 0
        var sink = turnText(turn).length
        sink += turnStats(turn).toolCalls
        sink += turnUsage(turn) { _, _ -> 200_000L }.contextTokens.toInt()
        for (block in turnBlocks(turn)) {
            if (block is TurnBlock.Activity) sink += activityStats(block.parts).toolCalls
        }
        return sink
    }

    /** Median wall time of [iterations] calls after a short warmup, in ms. */
    private fun medianMs(iterations: Int, block: () -> Any?): Double {
        var sink = 0
        repeat(3) { sink += (block()?.hashCode() ?: 0) }
        val times = DoubleArray(iterations)
        for (i in 0 until iterations) {
            val start = System.nanoTime()
            sink += (block()?.hashCode() ?: 0)
            times[i] = (System.nanoTime() - start) / 1_000_000.0
        }
        Buffer.consume(sink)
        times.sort()
        return times[times.size / 2]
    }

    /** Keeps the JIT from eliminating benchmark work whose result is not inspected. */
    private object Buffer {
        @Volatile private var value = 0
        fun consume(v: Int) { value = value xor v }
    }
}
