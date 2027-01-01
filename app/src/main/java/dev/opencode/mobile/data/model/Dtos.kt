package dev.opencode.mobile.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class FileDiff(
    val file: String = "",
    val before: String = "",
    val after: String = "",
    val additions: Int = 0,
    val deletions: Int = 0,
    // V2 returns a unified diff patch instead of full before/after contents.
    val patch: String = "",
)

@Serializable
data class MessageTime(
    val created: Long = 0,
    val completed: Long? = null,
)

@Serializable
data class PartTime(
    val start: Long = 0,
    val end: Long? = null,
)

@Serializable
data class Cache(
    val read: Long = 0,
    val write: Long = 0,
)

@Serializable
data class Tokens(
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val cache: Cache = Cache(),
)

@Serializable
data class MessagePath(
    val cwd: String = "",
    val root: String = "",
)

@Serializable
data class MessageSummary(
    val title: String? = null,
    val body: String? = null,
    val diffs: List<FileDiff> = emptyList(),
)

@Serializable
data class MessageModel(
    val providerID: String = "",
    val modelID: String = "",
)

@Serializable
data class Message(
    val id: String = "",
    val sessionID: String = "",
    val role: String = "",
    val time: MessageTime? = null,
    val parentID: String? = null,
    val modelID: String? = null,
    val providerID: String? = null,
    val mode: String? = null,
    val path: MessagePath? = null,
    // user messages carry an object here; assistant messages carry a boolean — accept anything.
    val summary: JsonElement? = null,
    val agent: String? = null,
    val variant: String? = null,
    val model: MessageModel? = null,
    val error: JsonObject? = null,
    val cost: Double? = null,
    val tokens: Tokens? = null,
    val finish: String? = null,
)

@Serializable
data class ToolState(
    val status: String = "",
    val input: JsonObject? = null,
    val raw: String = "",
    val output: String = "",
    val error: String = "",
    val title: String = "",
    val metadata: JsonObject? = null,
    val time: PartTime? = null,
    val attachments: List<Part>? = null,
)

@Serializable
data class Part(
    val id: String = "",
    val sessionID: String = "",
    val messageID: String = "",
    val type: String = "",
    val text: String = "",
    val synthetic: Boolean? = null,
    val ignored: Boolean? = null,
    val time: PartTime? = null,
    val mime: String = "",
    val filename: String? = null,
    val url: String = "",
    val source: JsonObject? = null,
    val callID: String = "",
    val tool: String = "",
    val state: ToolState? = null,
    val prompt: String = "",
    val description: String = "",
    val agent: String = "",
    val snapshot: String = "",
    val hash: String = "",
    val files: List<String> = emptyList(),
    val reason: String = "",
    val cost: Double? = null,
    val tokens: Tokens? = null,
    val attempt: Int? = null,
    val error: JsonObject? = null,
    val auto: Boolean? = null,
    val name: String = "",
    val metadata: JsonObject? = null,
)

@Serializable
data class MessageData(
    val info: Message,
    val parts: List<Part> = emptyList(),
)

@Serializable
data class SessionTime(
    val created: Long = 0,
    val updated: Long = 0,
    val compacting: Long? = null,
)

@Serializable
data class SessionSummary(
    val additions: Int = 0,
    val deletions: Int = 0,
    val files: Int = 0,
    val diffs: List<FileDiff> = emptyList(),
)

@Serializable
data class SessionShare(
    val url: String = "",
)

@Serializable
data class SessionRevert(
    val messageID: String = "",
    val partID: String? = null,
)

@Serializable
data class ForkBody(
    val messageID: String? = null,
)

@Serializable
data class RevertBody(
    val messageID: String,
)

@Serializable
data class SummarizeBody(
    val providerID: String,
    val modelID: String,
    val auto: Boolean? = null,
)

@Serializable
data class PtyInfo(
    val id: String = "",
    val title: String = "",
    val command: String = "",
    val args: List<String> = emptyList(),
    val cwd: String = "",
    val status: String = "",
    val pid: Int = 0,
    val exitCode: Int? = null,
)

@Serializable
data class PtyCreateBody(
    val command: String? = null,
    val args: List<String>? = null,
    val cwd: String? = null,
    val title: String? = null,
    val env: Map<String, String>? = null,
)

@Serializable
data class PtySize(
    val rows: Int,
    val cols: Int,
)

@Serializable
data class PtyUpdateBody(
    val title: String? = null,
    val size: PtySize? = null,
)

@Serializable
data class PtyShell(
    val path: String = "",
    val name: String = "",
    val acceptable: Boolean = false,
)

@Serializable
data class Session(
    val id: String = "",
    val projectID: String = "",
    val directory: String = "",
    val parentID: String? = null,
    val summary: SessionSummary? = null,
    val title: String = "",
    val version: String = "",
    val time: SessionTime? = null,
    val share: SessionShare? = null,
    val revert: SessionRevert? = null,
    val cost: Double? = null,
    val tokens: Tokens? = null,
)

@Serializable
data class ProjectTime(
    val created: Long = 0,
    val initialized: Long? = null,
)

@Serializable
data class Project(
    val id: String = "",
    val worktree: String = "",
    val vcs: String? = null,
    val vcsDir: String? = null,
    val time: ProjectTime? = null,
)

@Serializable
data class VcsInfo(
    val branch: String? = null,
    @SerialName("default_branch") val defaultBranch: String? = null,
)

@Serializable
data class FileNode(
    val name: String = "",
    val path: String = "",
    val absolute: String = "",
    val type: String = "",
    val ignored: Boolean = false,
)

@Serializable
data class FileContent(
    val type: String = "text",
    val content: String = "",
    val encoding: String? = null,
    val mimeType: String? = null,
)

@Serializable
data class Todo(
    val id: String = "",
    val content: String = "",
    val status: String = "",
    val priority: String = "",
)

@Serializable
data class SessionStatus(
    val type: String = "idle",
    val attempt: Int? = null,
    val message: String? = null,
    val next: Long? = null,
)

@Serializable
data class FileStatus(
    val path: String = "",
    val added: Int = 0,
    val removed: Int = 0,
    val status: String = "",
)

@Serializable
data class FindText(val text: String = "")

@Serializable
data class FindSubmatch(
    val match: FindText = FindText(),
    val start: Int = 0,
    val end: Int = 0,
)

@Serializable
data class FindMatch(
    val path: FindText = FindText(),
    val lines: FindText = FindText(),
    @SerialName("line_number") val lineNumber: Int = 0,
    @SerialName("absolute_offset") val absoluteOffset: Long = 0,
    val submatches: List<FindSubmatch> = emptyList(),
)

@Serializable
data class Health(
    val healthy: Boolean = false,
    val version: String = "",
)

@Serializable
data class PartInput(
    val type: String = "text",
    val text: String = "",
    val synthetic: Boolean? = null,
    val mime: String? = null,
    val filename: String? = null,
    val url: String? = null,
    val source: JsonObject? = null,
)

@Serializable
data class PermissionTool(
    val messageID: String? = null,
    val callID: String? = null,
)

@Serializable
data class PermissionTime(
    val created: Long = 0,
)

// Accepts both legacy `permission.updated` and newer `permission.asked` payloads.
@Serializable
data class PermissionRequest(
    val id: String = "",
    val sessionID: String = "",
    val type: String = "",
    val permission: String = "",
    val title: String = "",
    val patterns: List<String> = emptyList(),
    val always: List<String> = emptyList(),
    val metadata: JsonObject? = null,
    val tool: PermissionTool? = null,
    val messageID: String? = null,
    val callID: String? = null,
    val time: PermissionTime? = null,
) {
    val label: String get() = title.ifBlank { permission }.ifBlank { type }.ifBlank { "Permission requested" }
}

@Serializable
data class PermissionReplyBody(
    val response: String,
)

@Serializable
data class PermissionReplyV2Body(
    val reply: String,
)

@Serializable
data class QuestionOption(
    val label: String = "",
    val description: String = "",
    val value: String = "",
)

@Serializable
data class QuestionInfo(
    val question: String = "",
    val header: String = "",
    val options: List<QuestionOption> = emptyList(),
    val multiple: Boolean = false,
    val custom: Boolean = false,
    val key: String = "",
)

@Serializable
data class QuestionTool(
    val messageID: String? = null,
    val callID: String? = null,
)

@Serializable
data class QuestionRequest(
    val id: String = "",
    val sessionID: String = "",
    val questions: List<QuestionInfo> = emptyList(),
    val tool: QuestionTool? = null,
)

@Serializable
data class QuestionReplyBody(
    val answers: List<List<String>>,
)

@Serializable
data class ModelRef(
    val providerID: String = "",
    val modelID: String = "",
    val variant: String? = null,
)

@Serializable
data class SendMessageBody(
    val messageID: String? = null,
    val model: ModelRef? = null,
    val agent: String? = null,
    val noReply: Boolean? = null,
    val system: String? = null,
    val parts: List<PartInput> = emptyList(),
)

@Serializable
data class CreateSessionBody(
    val parentID: String? = null,
    val title: String? = null,
)

@Serializable
data class SessionUpdateBody(
    val title: String? = null,
)

@Serializable
data class Command(
    val name: String = "",
    val description: String? = null,
    val agent: String? = null,
    val model: String? = null,
    val template: String = "",
    val subtask: Boolean = false,
)

@Serializable
data class CommandBody(
    val messageID: String? = null,
    val agent: String? = null,
    val model: String? = null,
    val providerID: String? = null,
    val variant: String? = null,
    val command: String,
    val arguments: String = "",
)

@Serializable
data class Agent(
    val name: String = "",
    val description: String? = null,
    val mode: String = "primary",
    val builtIn: Boolean = false,
    val color: String? = null,
)

@Serializable
data class ModelInfo(
    val id: String = "",
    val name: String = "",
    val limit: ModelLimit? = null,
    val variants: List<ModelVariant> = emptyList(),
)

@Serializable
data class ModelVariant(
    val id: String = "",
)

@Serializable
data class ModelLimit(
    val context: Long = 0,
    val output: Long = 0,
)

@Serializable
data class Provider(
    val id: String = "",
    val name: String = "",
    val source: String = "",
    val models: Map<String, ModelInfo> = emptyMap(),
)

@Serializable
data class ProviderList(
    val all: List<Provider> = emptyList(),
    val default: Map<String, String> = emptyMap(),
    val connected: List<String> = emptyList(),
)

@Serializable
data class GoUsageEnvelope(
    val usage: GoUsage = GoUsage(),
)

@Serializable
data class GoUsage(
    val rolling: UsageWindow? = null,
    val weekly: UsageWindow? = null,
    val monthly: UsageWindow? = null,
)

@Serializable
data class UsageWindow(
    val status: String = "",
    val percent: Int = 0,
    val resetsAt: String? = null,
)

/** One configured MCP server as the server reports it (`/api/mcp`, `/mcp`). */
data class McpServerInfo(
    val name: String = "",
    val status: String = "",
    val error: String? = null,
)
