package dev.opencode.mobile.ui.common

import dev.opencode.mobile.data.model.PermissionRequest
import dev.opencode.mobile.data.model.QuestionInfo
import dev.opencode.mobile.data.model.QuestionOption
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptLogicTest {
    @Test
    fun permissionDecisionsUseTheWireValuesTheServerExpects() {
        assertEquals("once", PermissionDecision.ONCE.wire)
        assertEquals("always", PermissionDecision.ALWAYS.wire)
        assertEquals("reject", PermissionDecision.DENY.wire)
        assertEquals(PermissionDecision.ONCE, PermissionDecision.fromWire("once"))
        assertEquals(PermissionDecision.DENY, PermissionDecision.fromWire("reject"))
        assertNull(PermissionDecision.fromWire("yes"))
        assertNull(PermissionDecision.fromWire(null))
    }

    @Test
    fun permissionDetailsReadCommandAndPatterns() {
        val request = PermissionRequest(
            metadata = buildJsonObject {
                put("command", "rm -rf build")
                put("description", "Delete the build output")
            },
            patterns = listOf(" build/* ", ""),
            always = listOf("build/*"),
        )
        assertEquals("rm -rf build", PromptDetails.command(request))
        assertEquals("Delete the build output", PromptDetails.description(request))
        assertEquals(listOf("build/*"), PromptDetails.patterns(request))
        assertEquals(listOf("build/*"), PromptDetails.always(request))
    }

    @Test
    fun pendingBadgeOnlyShowsForMoreThanOneRequest() {
        assertNull(PromptAnswers.pendingLabel(1))
        assertEquals("1 more waiting", PromptAnswers.pendingLabel(2))
        assertEquals("4 more waiting", PromptAnswers.pendingLabel(5))
    }

    @Test
    fun singleChoiceKeepsOptionOrderAndPrefersTypedCustomAnswer() {
        val question = QuestionInfo(
            question = "Which branch?",
            options = listOf(QuestionOption("main"), QuestionOption("dev")),
            custom = true,
        )
        assertEquals(listOf("main"), PromptAnswers.answer(question, setOf("dev", "main"), ""))
        assertEquals(listOf("release/1.2"), PromptAnswers.answer(question, setOf("main"), " release/1.2 "))
    }

    @Test
    fun multipleChoiceCombinesOptionsAndCustomWithoutDuplicates() {
        val question = QuestionInfo(
            question = "What should change?",
            options = listOf(QuestionOption("tests"), QuestionOption("docs"), QuestionOption("build")),
            multiple = true,
            custom = true,
        )
        assertEquals(
            listOf("tests", "build"),
            PromptAnswers.answer(question, setOf("build", "tests"), ""),
        )
        assertEquals(
            listOf("docs", "deploy"),
            PromptAnswers.answer(question, setOf("docs"), "deploy"),
        )
        assertEquals(
            listOf("docs"),
            PromptAnswers.answer(question, setOf("docs"), "docs"),
        )
    }

    @Test
    fun validationNeedsAnAnswerForEveryQuestion() {
        val single = QuestionInfo("One?", options = listOf(QuestionOption("A"), QuestionOption("B")))
        val multi = QuestionInfo("Two?", options = listOf(QuestionOption("C")), multiple = true, custom = true)
        val questions = listOf(single, multi)
        val empty = listOf(emptySet<String>(), emptySet<String>())
        assertFalse(PromptAnswers.canSubmit(questions, empty, listOf("", "")))
        assertEquals(listOf(0, 1), PromptAnswers.unanswered(questions, empty, listOf("", "")))

        val partial = listOf(setOf("A"), emptySet())
        assertFalse(PromptAnswers.canSubmit(questions, partial, listOf("", "")))
        assertEquals(listOf(1), PromptAnswers.unanswered(questions, partial, listOf("", "")))

        val full = listOf(setOf("B"), emptySet())
        assertTrue(PromptAnswers.canSubmit(questions, full, listOf("", "custom")))
        assertEquals(listOf(listOf("B"), listOf("custom")), PromptAnswers.build(questions, full, listOf("", "custom")))
    }

    @Test
    fun emptyQuestionRequestCannotBeSubmitted() {
        assertFalse(PromptAnswers.canSubmit(emptyList(), emptyList(), emptyList()))
    }
}
