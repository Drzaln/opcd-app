package dev.opencode.mobile.data.net

/** Pure rules/scripts for creating, renaming and deleting project entries over the one-shot PTY. */
object FileOpsScripts {
    const val MAX_NAME_LENGTH = 255

    sealed interface NameCheck {
        data class Ok(val name: String) : NameCheck
        data class Rejected(val reason: String) : NameCheck
    }

    sealed interface PathCheck {
        data class Ok(val relative: String) : PathCheck
        data class Rejected(val reason: String) : PathCheck
    }

    /** A single new entry name (no slashes, no `.`/`..`, no control characters). */
    fun checkName(name: String): NameCheck {
        if (name.isBlank()) return NameCheck.Rejected("Enter a name")
        if (name.length > MAX_NAME_LENGTH) return NameCheck.Rejected("Name is too long")
        if (name == "." || name == "..") return NameCheck.Rejected("That name isn't allowed")
        if ('/' in name || '\\' in name) return NameCheck.Rejected("Name can't contain a slash")
        if (name.any { it == '\u0000' || it == '\n' || it == '\r' }) return NameCheck.Rejected("Name contains a control character")
        return NameCheck.Ok(name)
    }

    /** [dir] + [name] as a project-relative (or project-absolute) path, or null when it could escape. */
    fun childPath(dir: String, name: String): String? {
        val cleanName = (checkName(name) as? NameCheck.Ok)?.name ?: return null
        val clean = dir.trim().trimEnd('/')
        if (clean.isEmpty()) return cleanName
        if (clean.any { it == '\u0000' || it == '\n' || it == '\r' || it == '\\' }) return null
        val absolute = clean.startsWith("/")
        val body = clean.trimStart('/')
        val segments = body.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        val parent = if (absolute) "/$body" else body
        return "$parent/$cleanName"
    }

    /** [oldPath]'s folder + [name]; absolute paths inside the project keep their prefix. */
    fun renamePath(oldPath: String, name: String): String? {
        val cleanName = (checkName(name) as? NameCheck.Ok)?.name ?: return null
        if (oldPath.isBlank() || oldPath.any { it == '\u0000' || it == '\n' || it == '\r' }) return null
        if (oldPath.split('/').any { it == ".." }) return null
        val slash = oldPath.lastIndexOf('/')
        if (slash < 0) return cleanName
        val parent = oldPath.substring(0, slash)
        return if (parent.isEmpty()) "/$cleanName" else "$parent/$cleanName"
    }

    /** The folder of [path] (project-relative or absolute), or null when unsafe. */
    fun parentDirectory(path: String): String? = childPath(path.substringBeforeLast('/', ""), "x")?.substringBeforeLast('/', "")

    fun createFileScript(relative: String): String = """
        stty -echo 2>/dev/null
        F=${EditorFiles.shellQuote("./$relative")}
        main() {
          if [ -e "${'$'}F" ] || [ -L "${'$'}F" ]; then printf '__OC_ERR__exists\n'; return 4; fi
          D=${'$'}(dirname "${'$'}F")
          if [ "${'$'}D" != "." ] && [ ! -d "${'$'}D" ]; then mkdir -p "${'$'}D" || return 5; fi
          : > "${'$'}F" || return 6
          printf '__OC_OK__\n'
          return 0
        }
        main; r=${'$'}?
        printf '__OC_EXIT__%s\n' ${'$'}r
        sleep 60
    """.trimIndent()

    fun createDirectoryScript(relative: String): String = """
        stty -echo 2>/dev/null
        F=${EditorFiles.shellQuote("./$relative")}
        main() {
          if [ -e "${'$'}F" ] || [ -L "${'$'}F" ]; then printf '__OC_ERR__exists\n'; return 4; fi
          mkdir -p "${'$'}F" || return 5
          printf '__OC_OK__\n'
          return 0
        }
        main; r=${'$'}?
        printf '__OC_EXIT__%s\n' ${'$'}r
        sleep 60
    """.trimIndent()

    fun renameScript(from: String, to: String): String = """
        stty -echo 2>/dev/null
        S=${EditorFiles.shellQuote("./$from")}
        T=${EditorFiles.shellQuote("./$to")}
        main() {
          if [ ! -e "${'$'}S" ] && [ ! -L "${'$'}S" ]; then printf '__OC_ERR__missing\n'; return 4; fi
          if [ -e "${'$'}T" ] || [ -L "${'$'}T" ]; then printf '__OC_ERR__exists\n'; return 5; fi
          mv "${'$'}S" "${'$'}T" || return 6
          printf '__OC_OK__\n'
          return 0
        }
        main; r=${'$'}?
        printf '__OC_EXIT__%s\n' ${'$'}r
        sleep 60
    """.trimIndent()

    fun deleteScript(relative: String): String = """
        stty -echo 2>/dev/null
        F=${EditorFiles.shellQuote("./$relative")}
        main() {
          if [ ! -e "${'$'}F" ] && [ ! -L "${'$'}F" ]; then printf '__OC_ERR__missing\n'; return 4; fi
          rm -rf "${'$'}F" || return 7
          printf '__OC_OK__\n'
          return 0
        }
        main; r=${'$'}?
        printf '__OC_EXIT__%s\n' ${'$'}r
        sleep 60
    """.trimIndent()

    fun errorMessage(code: String): String = when (code) {
        "exists" -> "An entry with that name already exists"
        "missing" -> "That entry no longer exists on the Mac"
        else -> "The Mac didn't complete the change ($code)"
    }
}

/** Create/rename/delete project entries. opencode has no route for these on 1.x or 2.x, so they run
 *  as one-shot PTY commands; paths are validated client-side with [EditorFiles.resolve] first. */
class FileOps(
    server: ServerConfig,
    private val api: OpenCodeApi,
) {
    sealed interface Result {
        data object Ok : Result
        data class Failed(val reason: String) : Result
    }

    private val pty = PtyOneShot(server, api)
    private val writer = FileWriter(server, api)

    suspend fun createFile(path: String, dir: String?): Result = run("New file", path, dir) { FileOpsScripts.createFileScript(it) }

    suspend fun createDirectory(path: String, dir: String?): Result = run("New folder", path, dir) { FileOpsScripts.createDirectoryScript(it) }

    suspend fun delete(path: String, dir: String?): Result = run("Delete", path, dir) { FileOpsScripts.deleteScript(it) }

    suspend fun rename(from: String, to: String, dir: String?): Result {
        val root = writer.projectRoot(dir) ?: return Result.Failed("Pick a project folder first")
        val source = resolve(root, from) ?: return Result.Failed("Invalid source path")
        val target = resolve(root, to) ?: return Result.Failed("Invalid target path")
        if (source == target) return Result.Ok
        return execute("Rename", root, FileOpsScripts.renameScript(source, target))
    }

    private suspend fun run(
        title: String,
        path: String,
        dir: String?,
        script: (String) -> String,
    ): Result {
        val root = writer.projectRoot(dir) ?: return Result.Failed("Pick a project folder first")
        val relative = resolve(root, path) ?: return Result.Failed("Invalid file name")
        return execute(title, root, script(relative))
    }

    private fun resolve(root: String, path: String): String? =
        (EditorFiles.resolve(root, path) as? EditorFiles.PathCheck.Ok)?.relative

    private suspend fun execute(title: String, root: String, script: String): Result {
        val run = try {
            pty.run(script, root, title = title, timeoutMs = 30_000)
        } catch (e: Exception) {
            return Result.Failed(e.message ?: e.javaClass.simpleName)
        }
        val output = PtyOneShot.stripAnsi(run.output)
        Regex("__OC_ERR__(\\w+)").find(output)?.let {
            return Result.Failed(FileOpsScripts.errorMessage(it.groupValues[1]))
        }
        if (run.timedOut) return Result.Failed("Timed out talking to the Mac")
        if (run.failure != null && output.isEmpty()) return Result.Failed(run.failure!!)
        val exit = PtyOneShot.exitCode(output)
        if (exit != 0) return Result.Failed("The Mac rejected the change (exit ${exit ?: "?"})")
        if (!output.contains("__OC_OK__")) return Result.Failed("The Mac didn't confirm the change")
        return Result.Ok
    }
}
