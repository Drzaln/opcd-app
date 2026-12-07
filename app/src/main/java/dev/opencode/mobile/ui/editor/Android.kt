package dev.opencode.mobile.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencode.mobile.data.net.HelperManager
import dev.opencode.mobile.data.net.HelperState
import dev.opencode.mobile.ui.common.Banner
import dev.opencode.mobile.ui.common.EmptyState
import dev.opencode.mobile.ui.common.OcIconButton
import dev.opencode.mobile.ui.common.OcSheet
import dev.opencode.mobile.ui.common.SearchField
import dev.opencode.mobile.ui.common.Segmented
import dev.opencode.mobile.ui.common.StatusPill
import dev.opencode.mobile.ui.theme.OcSpace
import dev.opencode.mobile.ui.theme.OcTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.Inet4Address
import java.net.NetworkInterface

data class AdbDevice(val serial: String, val state: String, val model: String?, val transport: String) {
    val ready: Boolean get() = state == "device"
    val label: String get() = when (transport) {
        "emulator" -> "Emulator ${serial.removePrefix("emulator-")}"
        "wifi" -> "${model ?: "Device"} · Wi-Fi"
        "ios" -> "${model ?: "Simulator"} · iOS"
        else -> "${model ?: serial} · USB"
    }
}

data class Avd(val name: String, val serial: String?)

/** An iOS simulator on the Mac (`sim.list`); [slim] is only known while it runs. */
data class IosSim(val udid: String, val name: String, val runtime: String, val booted: Boolean, val slim: Boolean?, val memory: Long?)

/** How "Start simulator" boots one (remembered for the session). */
data class SimOptions(val slim: Boolean = true, val window: Boolean = false)

/** iOS simulators are addressed by UDID where Android devices have an adb serial. */
fun isSimulatorSerial(serial: String) = Regex("^[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}$").matches(serial)

/** How "Start emulator" launches an AVD (remembered for the session). */
data class EmuOptions(val headless: Boolean = true, val cold: Boolean = false, val ram: Int = 1536, val slim: Boolean = true)

enum class LogcatMode(val wire: String, val label: String) { APP("app", "App JS"), ERRORS("errors", "Errors"), ALL("all", "All") }

/**
 * A QR wireless-debugging pairing in progress (helper `adb.qrStart`): the target phone scans [payload]
 * in Developer options → Wireless debugging → Pair device with QR code.
 * [state]: waiting · pairing · connecting · connected · failed · cancelled (helper's words).
 */
data class QrPairUi(
    val id: String,
    val payload: String,
    val state: String = "waiting",
    val address: String? = null,
    val serial: String? = null,
    val message: String? = null,
) {
    val active: Boolean get() = state == "waiting" || state == "pairing" || state == "connecting"
}

data class AndroidUi(
    val devices: List<AdbDevice> = emptyList(),
    val selected: String? = null,
    val adbMissing: Boolean = false,
    /** idle · running · succeeded · failed · stopped (helper's words). */
    val runState: String = "idle",
    val runCommand: String? = null,
    val runDetected: String? = null,
    val runDetectError: String? = null,
    val runLines: List<MetroLine> = emptyList(),
    val logcatMode: LogcatMode = LogcatMode.APP,
    val logcatLines: List<MetroLine> = emptyList(),
    val logcatSkipped: Int = 0,
    val unseenErrors: Int = 0,
    val busy: Boolean = false,
    val message: String? = null,
    val info: String? = null,
    /** AVDs on the Mac (name → serial when running) and whether starts go through avdslim. */
    val avds: List<Avd> = emptyList(),
    val avdslim: Boolean = false,
    /** AVD name → starting / booted / failed while an emulator start is in flight. */
    val emuStates: Map<String, String> = emptyMap(),
    /** The helper can drive iOS simulators (Xcode on the Mac). */
    val ios: Boolean = false,
    val sims: List<IosSim> = emptyList(),
    val simslim: Boolean = false,
    /** UDID → starting / booted / failed while a simulator start is in flight. */
    val simStates: Map<String, String> = emptyMap(),
    val runDetectedIos: String? = null,
    val runDetectIosError: String? = null,
    /** The Connect dialog's QR pairing, while it's open. */
    val qr: QrPairUi? = null,
    val qrStarting: Boolean = false,
) {
    val device: AdbDevice? get() = devices.firstOrNull { it.serial == selected }
    val iosSelected: Boolean get() = device?.transport == "ios"
    /** The build command (or why there isn't one) for the selected device's platform. */
    val detected: String? get() = if (iosSelected) runDetectedIos else runDetected
    val detectError: String? get() = if (iosSelected) runDetectIosError else runDetectError
    val running: Boolean get() = runState == "running"
}

/**
 * The Mac's adb through the helper: devices + wireless connect/pair, "build & run" (helper-owned, per
 * project, mirrored here like Metro) and logcat (a stream this panel opens while it's on screen).
 */
class AndroidController(
    private val scope: CoroutineScope,
    private val helper: HelperManager,
    private val projectRoot: suspend () -> String?,
) {
    private val _ui = MutableStateFlow(AndroidUi())
    val ui: StateFlow<AndroidUi> = _ui
    val helperState: StateFlow<HelperState> = helper.state
    @Volatile private var root: String? = null
    @Volatile private var refreshing = false
    @Volatile private var logcatId: String? = null
    /** Lines that arrived before `logcat.start` replied with their id (the backlog races the reply). */
    private val early = java.util.concurrent.ConcurrentHashMap<String, MutableList<MetroLine>>()
    private var logcatSeq = 0L
    /** `adb.qr` progress that arrived before `adb.qrStart` replied with its id. */
    private val earlyQr = java.util.concurrent.ConcurrentHashMap<String, JsonObject>()
    var panelVisible = false
        set(value) {
            field = value
            if (value) _ui.update { it.copy(unseenErrors = 0) }
        }

    init {
        scope.launch {
            helper.state.collect { state -> if (available(state)) refresh() else logcatId = null }
        }
        scope.launch {
            helper.notifications.collect { msg ->
                val method = (msg["method"] as? JsonPrimitive)?.content ?: return@collect
                val params = msg["params"] as? JsonObject ?: return@collect
                when (method) {
                    "run.log" -> if (params.str("root") == root) params["line"]?.let(::parseLine)?.let { line ->
                        _ui.update { it.copy(runLines = (it.runLines + line).takeLast(MAX), unseenErrors = it.unseenErrors + if (line.level == MetroLevel.ERROR && !panelVisible) 1 else 0) }
                    }
                    "run.status" -> if (params.str("root") == root) _ui.update { ui ->
                        val next = applyRun(ui, params)
                        if (next.runState == "running" && ui.runState != "running") next.copy(runLines = emptyList()) else next
                    }
                    "logcat.lines" -> {
                        val id = params.str("id") ?: return@collect
                        val lines = runCatching { params["lines"]!!.jsonArray.map { e ->
                            val o = e.jsonObject
                            MetroLine(++logcatSeq, level(o.str("level")), compactLogcat(o.str("text").orEmpty()))
                        } }.getOrDefault(emptyList())
                        val skipped = (params["skipped"] as? JsonPrimitive)?.intOrNull ?: 0
                        if (id == logcatId) _ui.update { it.copy(logcatLines = (it.logcatLines + lines).takeLast(MAX), logcatSkipped = it.logcatSkipped + skipped) }
                        else if (early.size < 8) early.getOrPut(id) { mutableListOf() }.addAll(lines)
                    }
                    "emu.log" -> {
                        val avd = params.str("avd") ?: return@collect
                        val text = params.str("text") ?: return@collect
                        if (_ui.value.emuStates[avd] == "starting") _ui.update { it.copy(info = "$avd: $text") }
                    }
                    "emu.status" -> {
                        val avd = params.str("avd") ?: return@collect
                        val state = params.str("state") ?: return@collect
                        _ui.update { it.copy(
                            emuStates = it.emuStates + (avd to state),
                            info = when (state) { "booted" -> "$avd is up"; "failed" -> null; else -> it.info },
                            message = if (state == "failed") "$avd didn't start: ${params.str("message") ?: "see the Mac"}" else it.message,
                        ) }
                        if (state == "booted") { pendingSelect = avd; refresh() }
                    }
                    "sim.log" -> {
                        val udid = params.str("udid") ?: return@collect
                        val text = params.str("text") ?: return@collect
                        if (_ui.value.simStates[udid] == "starting") _ui.update { it.copy(info = "${params.str("name") ?: "Simulator"}: $text") }
                    }
                    "sim.status" -> {
                        val udid = params.str("udid") ?: return@collect
                        val state = params.str("state") ?: return@collect
                        val name = params.str("name") ?: "The simulator"
                        _ui.update { it.copy(
                            simStates = it.simStates + (udid to state),
                            info = when (state) { "booted" -> "$name is up"; "failed" -> null; else -> it.info },
                            message = if (state == "failed") "$name didn't start: ${params.str("message") ?: "see the Mac"}" else it.message,
                        ) }
                        if (state == "booted") { pendingSelect = udid; refresh() }
                    }
                    "adb.qr" -> {
                        val id = params.str("id") ?: return@collect
                        if (_ui.value.qr?.id == id) applyQr(params)
                        else if (earlyQr.size < 4) earlyQr[id] = params
                    }
                    "logcat.exit" -> if (params.str("id") == logcatId) {
                        logcatId = null
                        _ui.update { it.copy(info = "Logcat stopped (device gone?)") }
                    }
                }
            }
        }
    }

    private suspend fun root(): String? = root ?: projectRoot()?.trimEnd('/')?.ifEmpty { "/" }?.also { root = it }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            try {
                runCatching {
                    val features = HelperManager.features(helper.state.value)
                    val res = if ("adb" in features) helper.request("adb.devices").jsonObject else null
                    val adbDevices = res?.get("devices")?.jsonArray?.map { e ->
                        val o = e.jsonObject
                        AdbDevice(o.str("serial").orEmpty(), o.str("state").orEmpty(), o.str("model"), o.str("transport") ?: "usb")
                    } ?: emptyList()
                    val emu = if ("adb" in features) runCatching { helper.request("emu.list").jsonObject }.getOrNull() else null
                    val avds = emu?.get("avds")?.jsonArray?.map { e -> val o = e.jsonObject; Avd(o.str("name").orEmpty(), o.str("serial")) } ?: emptyList()
                    val ios = "ios" in features
                    val simRes = if (ios) runCatching { helper.request("sim.list", timeoutMs = 40_000).jsonObject }.getOrNull() else null
                    val sims = simRes?.get("sims")?.jsonArray?.mapNotNull { e ->
                        val o = e.jsonObject
                        IosSim(o.str("udid") ?: return@mapNotNull null, o.str("name").orEmpty(), o.str("runtime").orEmpty(),
                            (o["booted"] as? JsonPrimitive)?.content == "true",
                            (o["slim"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull(),
                            (o["memory"] as? JsonPrimitive)?.longOrNull)
                    } ?: emptyList()
                    // Running simulators are devices too: Run and Logs work on them like on an emulator.
                    val devices = adbDevices + sims.filter { it.booted }.map { AdbDevice(it.udid, "device", it.name, "ios") }
                    val booted = pendingSelect?.let { p ->
                        avds.firstOrNull { it.name == p }?.serial ?: sims.firstOrNull { it.udid == p && it.booted }?.udid
                            ?: adbDevices.firstOrNull { it.serial == p && it.ready }?.serial
                    }
                    if (booted != null) pendingSelect = null
                    _ui.update { ui ->
                        val keep = booted ?: ui.selected?.takeIf { s -> devices.any { it.serial == s } }
                        ui.copy(devices = devices, avds = avds, avdslim = (emu?.get("avdslim") as? JsonPrimitive)?.content == "true",
                            adbMissing = res == null || res["adb"] !is JsonPrimitive || (res["adb"] as JsonPrimitive).contentOrNull == null,
                            ios = ios, sims = sims, simslim = (simRes?.get("simslim") as? JsonPrimitive)?.content == "true",
                            selected = keep ?: devices.firstOrNull { it.ready }?.serial)
                    }
                }.onFailure { e -> _ui.update { it.copy(message = e.message) } }
                val r = root() ?: return@launch
                runCatching {
                    val res = helper.request("run.status", buildJsonObject { put("root", r); put("tail", 500) }).jsonObject
                    _ui.update { applyRun(it, res).copy(runLines = res["lines"]?.let(::parseLines) ?: emptyList()) }
                }
            } finally {
                refreshing = false
            }
        }
    }

    @Volatile private var pendingSelect: String? = null
    var emuOptions = EmuOptions()

    /** Starts an AVD on the Mac (avdslim when installed); selects it once it has booted. */
    fun startEmulator(avd: String, options: EmuOptions) {
        emuOptions = options
        scope.launch {
            _ui.update { it.copy(message = null, info = "Starting $avd…", emuStates = it.emuStates + (avd to "starting")) }
            try {
                helper.request("emu.start", buildJsonObject {
                    put("avd", avd); put("headless", options.headless); put("cold", options.cold); put("ram", options.ram); put("slim", options.slim)
                }, timeoutMs = 30_000)
            } catch (e: Exception) {
                _ui.update { it.copy(message = e.message, info = null, emuStates = it.emuStates - avd) }
            }
        }
    }

    fun stopEmulator(serial: String) {
        scope.launch {
            _ui.update { it.copy(message = null, info = "Stopping $serial…") }
            runCatching { helper.request("emu.stop", buildJsonObject { put("serial", serial) }, timeoutMs = 70_000) }
                .onSuccess { _ui.update { it.copy(info = "Stopped $serial") } }
                .onFailure { e -> _ui.update { it.copy(message = e.message, info = null) } }
            refresh()
        }
    }

    var simOptions = SimOptions()

    /** Boots an iOS simulator on the Mac (simslim when installed); selects it once it's up. */
    fun startSimulator(sim: IosSim, options: SimOptions) {
        simOptions = options
        scope.launch {
            _ui.update { it.copy(message = null, info = "Starting ${sim.name}…", simStates = it.simStates + (sim.udid to "starting")) }
            try {
                helper.request("sim.start", buildJsonObject { put("udid", sim.udid); put("slim", options.slim); put("window", options.window) }, timeoutMs = 60_000)
            } catch (e: Exception) {
                _ui.update { it.copy(message = e.message, info = null, simStates = it.simStates - sim.udid) }
            }
        }
    }

    fun stopSimulator(sim: IosSim) {
        scope.launch {
            _ui.update { it.copy(message = null, info = "Stopping ${sim.name}…") }
            runCatching { helper.request("sim.stop", buildJsonObject { put("udid", sim.udid) }, timeoutMs = 100_000) }
                .onSuccess { _ui.update { it.copy(info = "Stopped ${sim.name}", simStates = it.simStates - sim.udid) } }
                .onFailure { e -> _ui.update { it.copy(message = e.message, info = null) } }
            refresh()
        }
    }

    fun select(serial: String) {
        if (serial == _ui.value.selected) return
        _ui.update { it.copy(selected = serial, logcatLines = emptyList(), logcatSkipped = 0) }
    }

    fun run() = withRoot("Couldn't start the build") { r ->
        val serial = _ui.value.device?.takeIf { it.ready }?.serial ?: throw IllegalStateException("Pick a connected device")
        val res = helper.request("run.start", buildJsonObject { put("root", r); put("serial", serial) }, timeoutMs = 30_000).jsonObject
        _ui.update { applyRun(it, res) }
    }

    fun stopRun() = withRoot("Couldn't stop") { r ->
        (helper.request("run.stop", buildJsonObject { put("root", r) }) as? JsonObject)?.let { res -> _ui.update { applyRun(it, res) } }
    }

    fun connect(host: String, port: Int, pairPort: Int?, code: String?) {
        scope.launch {
            _ui.update { it.copy(busy = true, message = null, info = null) }
            try {
                if (pairPort != null && !code.isNullOrBlank()) {
                    helper.request("adb.pair", buildJsonObject { put("host", host); put("port", pairPort); put("code", code) }, timeoutMs = 40_000)
                }
                val out = helper.request("adb.connect", buildJsonObject { put("host", host); put("port", port) }, timeoutMs = 30_000)
                _ui.update { it.copy(info = out.jsonObject.str("output")) }
                refresh()
            } catch (e: Exception) {
                _ui.update { it.copy(message = e.message) }
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    /** Whether this helper can pair with a QR code (older helpers only take a pairing code). */
    fun qrSupported() = "adbqr" in HelperManager.features(helper.state.value)

    /** Asks the helper for a QR pairing: it waits for the target phone to scan, then pairs and connects. */
    fun startQr() {
        cancelQr()
        scope.launch {
            _ui.update { it.copy(qrStarting = true, qr = null) }
            try {
                val res = helper.request("adb.qrStart").jsonObject
                val id = res.str("id") ?: throw IllegalStateException("The Mac helper didn't start a QR pairing")
                _ui.update { it.copy(qr = QrPairUi(id, res.str("payload").orEmpty())) }
                earlyQr.remove(id)?.let(::applyQr)
                earlyQr.clear()
            } catch (e: Exception) {
                _ui.update { it.copy(qr = QrPairUi("", "", state = "failed", message = e.message ?: "Couldn't start QR pairing")) }
            } finally {
                _ui.update { it.copy(qrStarting = false) }
            }
        }
    }

    /** Stops a QR pairing that's still waiting (dialog closed or tab switched) and forgets it. */
    fun cancelQr() {
        val qr = _ui.value.qr ?: return
        _ui.update { it.copy(qr = null) }
        if (qr.active && qr.id.isNotEmpty()) scope.launch { runCatching { helper.request("adb.qrCancel", buildJsonObject { put("id", qr.id) }) } }
    }

    private fun applyQr(params: JsonObject) {
        val state = params.str("state") ?: return
        _ui.update { ui ->
            val qr = ui.qr ?: return@update ui
            ui.copy(qr = qr.copy(state = state, address = params.str("address") ?: qr.address, serial = params.str("serial"), message = params.str("message")))
        }
        if (state == "connected") {
            params.str("serial")?.let { pendingSelect = it }
            _ui.update { it.copy(info = "Paired and connected ${params.str("serial") ?: "the device"}") }
            refresh()
        }
    }

    /** Opens a logcat stream for the selected device (the panel calls this while Logcat is on screen). */
    fun startLogcat(mode: LogcatMode) {
        val serial = _ui.value.device?.takeIf { it.ready }?.serial ?: return
        stopLogcat()
        _ui.update { it.copy(logcatLines = emptyList(), logcatSkipped = 0, info = null) }
        scope.launch {
            runCatching {
                val res = helper.request("logcat.start", buildJsonObject { put("serial", serial); put("mode", mode.wire) })
                val id = res.jsonObject.str("id")
                logcatId = id
                val waiting = id?.let { early.remove(it) }.orEmpty()
                early.clear()
                if (waiting.isNotEmpty()) _ui.update { it.copy(logcatLines = (waiting + it.logcatLines).takeLast(MAX)) }
            }.onFailure { e -> _ui.update { it.copy(message = e.message) } }
        }
    }

    /** The panel's effect restarts the stream when the mode changes. */
    fun setLogcatMode(mode: LogcatMode) = _ui.update { it.copy(logcatMode = mode) }

    fun stopLogcat() {
        val id = logcatId ?: return
        logcatId = null
        helper.send("logcat.stop", buildJsonObject { put("id", id) })
    }

    fun clearLogcat() = _ui.update { it.copy(logcatLines = emptyList(), logcatSkipped = 0) }
    fun dismiss() = _ui.update { it.copy(message = null, info = null) }

    /** A helper-required panel's "Check again": re-probe and re-read devices/projects. */
    fun retryHelper() {
        helper.refresh()
        refresh()
    }

    private fun withRoot(failure: String, block: suspend (String) -> Unit) {
        scope.launch {
            val r = root()
            if (r == null) { _ui.update { it.copy(message = "Pick a project folder first") }; return@launch }
            _ui.update { it.copy(busy = true, message = null) }
            try { block(r) } catch (e: Exception) { _ui.update { it.copy(message = "$failure: ${e.message}") } } finally { _ui.update { it.copy(busy = false) } }
        }
    }

    private fun applyRun(ui: AndroidUi, o: JsonObject) = ui.copy(
        runState = o.str("state") ?: ui.runState,
        runCommand = if (o.containsKey("command")) o.str("command") else ui.runCommand,
        runDetected = if (o.containsKey("detected")) o.str("detected") else ui.runDetected,
        runDetectError = if (o.containsKey("detectError")) o.str("detectError") else ui.runDetectError,
        runDetectedIos = if (o.containsKey("detectedIos")) o.str("detectedIos") else ui.runDetectedIos,
        runDetectIosError = if (o.containsKey("detectIosError")) o.str("detectIosError") else ui.runDetectIosError,
    )

    private fun parseLines(e: JsonElement) = runCatching { e.jsonArray.mapNotNull(::parseLine) }.getOrDefault(emptyList())
    private fun parseLine(e: JsonElement): MetroLine? = runCatching {
        val o = e.jsonObject
        MetroLine(o["seq"]?.jsonPrimitive?.longOrNull ?: 0, level(o.str("level")), o.str("text").orEmpty())
    }.getOrNull()
    private fun level(s: String?) = when (s) { "error" -> MetroLevel.ERROR; "warn" -> MetroLevel.WARN; else -> MetroLevel.INFO }
    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    companion object {
        const val MAX = 3000
        private val THREADTIME = Regex("""^\d\d-\d\d (\d\d:\d\d:\d\d)\.\d+\s+\d+\s+\d+\s+([VDIWEF])\s+(.*)$""")

        /** "11-18 17:46:29.042  4561 16184 I ReactNativeJS: hi" → "17:46:29 I ReactNativeJS: hi" (phone width). */
        fun compactLogcat(line: String): String =
            THREADTIME.matchEntire(line)?.destructured?.let { (time, level, rest) -> "$time $level $rest" } ?: line
        /** The panel needs adb or (for iOS simulators) Xcode on the Mac. */
        fun available(state: HelperState) = HelperManager.features(state).let { "adb" in it || "ios" in it }

        /** This phone's Tailscale IPv4 (100.64.0.0/10), to prefill "connect to this phone". */
        fun tailscaleIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .map { it.hostAddress.orEmpty() }
                .firstOrNull { ip -> ip.split('.').let { it.size == 4 && it[0] == "100" && (it[1].toIntOrNull() ?: 0) in 64..127 } }
        }.getOrNull()
    }
}

private enum class AndroidTab { RUN, LOGCAT, SCREEN }

/** Device row, then Run (build & install output) or Logcat. */
@Composable
fun AndroidPanel(
    android: AndroidController,
    modifier: Modifier = Modifier,
    /** The live screen, when the helper offers it and no other pane is already showing it. */
    screen: ScreenController? = null,
    /** "Ask agent" from the logcat: the lines become a prefilled chat prompt. */
    onAskAgent: ((String) -> Unit)? = null,
    helperState: HelperState? = null,
    onRetryHelper: (() -> Unit)? = null,
) {
    val liveHelper by android.helperState.collectAsState()
    val helper = helperState ?: liveHelper
    if (!AndroidController.available(helper)) {
        HelperRequired(
            feature = HelperFeature.ANDROID,
            state = helper,
            modifier = modifier,
            onRetry = onRetryHelper ?: android::retryHelper,
        )
        return
    }
    val ui by android.ui.collectAsState()
    val c = OcTheme.colors
    var tab by rememberSaveable { mutableStateOf(AndroidTab.RUN) }
    var connectOpen by remember { mutableStateOf(false) }
    var startAvd by remember { mutableStateOf<String?>(null) }
    var startSim by remember { mutableStateOf<IosSim?>(null) }
    if (screen == null && tab == AndroidTab.SCREEN) tab = AndroidTab.RUN
    var filter by rememberSaveable { mutableStateOf("") }
    DisposableEffect(Unit) {
        android.panelVisible = true
        onDispose { android.panelVisible = false; android.stopLogcat() }
    }
    LaunchedEffect(Unit) { android.refresh() }
    // Logcat runs only while it's on screen, for the selected device and mode.
    val logcatSerial = ui.device?.takeIf { it.ready }?.serial
    DisposableEffect(tab, logcatSerial, ui.logcatMode) {
        if (tab == AndroidTab.LOGCAT && logcatSerial != null) android.startLogcat(ui.logcatMode)
        onDispose { android.stopLogcat() }
    }

    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 640.dp
        Column(Modifier.fillMaxSize()) {
            // Device + device actions. Tabs move to their own row when the panel is narrow.
            Row(
                Modifier.fillMaxWidth().padding(start = OcSpace.sm, end = OcSpace.xs, top = OcSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DevicePicker(
                    ui,
                    onSelect = android::select,
                    onStartAvd = { startAvd = it },
                    onStopEmulator = android::stopEmulator,
                    onStartSim = { startSim = it },
                    onStopSim = android::stopSimulator,
                    modifier = Modifier.weight(1f),
                )
                OcIconButton(Icons.Outlined.Refresh, contentDescription = "Refresh devices", onClick = { android.refresh() })
                if (wide) {
                    TextButton(onClick = { connectOpen = true }) { Text("Connect…") }
                    Spacer(Modifier.width(OcSpace.xs))
                    Tabs(tab, screen != null, ui.iosSelected) { tab = it }
                } else {
                    OcIconButton(Icons.Outlined.Cable, contentDescription = "Connect a device", onClick = { connectOpen = true })
                }
            }
            if (!wide) {
                Row(Modifier.fillMaxWidth().padding(horizontal = OcSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    Tabs(tab, screen != null, ui.iosSelected) { tab = it }
                    Spacer(Modifier.weight(1f))
                }
            }
            (ui.message ?: ui.info)?.let { text ->
                Banner(text, error = ui.message != null, onDismiss = { android.dismiss() }, modifier = Modifier.padding(horizontal = OcSpace.sm, vertical = OcSpace.xs))
            }
            when {
                ui.adbMissing && !ui.ios -> EmptyState(
                    icon = Icons.Outlined.PhoneAndroid,
                    title = "adb isn't installed on the Mac",
                    body = "Install Android platform-tools (Android Studio → SDK Manager), then check again. iOS simulators still work when Xcode is installed.",
                    action = "Check again",
                    onAction = { android.retryHelper() },
                    tint = c.warning,
                    modifier = Modifier.fillMaxSize(),
                )
                tab == AndroidTab.RUN -> RunView(android, ui)
                tab == AndroidTab.SCREEN && screen != null -> DeviceScreen(
                    screen = screen,
                    serial = ui.device?.takeIf { it.ready }?.serial,
                    deviceLabel = ui.device?.label,
                    isThisPhone = ui.device?.let { isThisPhone(it) } == true,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> LogcatView(android, ui, filter, onFilter = { filter = it }, onAskAgent = onAskAgent)
            }
        }
    }
    startSim?.let { sim ->
        StartSimulatorDialog(sim, ui.simslim, android.simOptions, onDismiss = { startSim = null }, onStart = { opts -> startSim = null; android.startSimulator(sim, opts) })
    }
    startAvd?.let { avd ->
        StartEmulatorDialog(avd, ui.avdslim, android.emuOptions, onDismiss = { startAvd = null }, onStart = { opts -> startAvd = null; android.startEmulator(avd, opts) })
    }
    if (connectOpen) ConnectDialog(
        qr = ui.qr,
        qrStarting = ui.qrStarting,
        qrSupported = android.qrSupported(),
        onStartQr = android::startQr,
        onCancelQr = android::cancelQr,
        onDismiss = { android.cancelQr(); connectOpen = false },
        onConnect = { host, port, pairPort, code ->
            connectOpen = false
            android.connect(host, port, pairPort, code)
        },
    )
}

@Composable
private fun Tabs(tab: AndroidTab, withScreen: Boolean, ios: Boolean, onTab: (AndroidTab) -> Unit) {
    val tabs = listOfNotNull(AndroidTab.RUN, AndroidTab.LOGCAT, AndroidTab.SCREEN.takeIf { withScreen })
    Segmented(
        labels = tabs.map { when (it) { AndroidTab.RUN -> "Run"; AndroidTab.LOGCAT -> if (ios) "Logs" else "Logcat"; AndroidTab.SCREEN -> "Screen" } },
        selected = tabs.indexOf(tab).coerceAtLeast(0),
        onSelect = { onTab(tabs[it]) },
    )
}

@Composable
private fun DevicePicker(
    ui: AndroidUi,
    onSelect: (String) -> Unit,
    onStartAvd: (String) -> Unit,
    onStopEmulator: (String) -> Unit,
    onStartSim: (IosSim) -> Unit,
    onStopSim: (IosSim) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = OcTheme.colors
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.surfaceVariant.copy(alpha = 0.6f))
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { open = true }
                .heightIn(min = dev.opencode.mobile.ui.theme.OcSize.touch).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val d = ui.device
            Box(Modifier.size(8.dp).clip(CircleShape).background(when { d == null -> c.textSecondary; d.ready -> c.green; else -> c.warning }))
            Spacer(Modifier.width(8.dp))
            Text(
                d?.let { if (it.ready) it.label else "${it.label} (${it.state})" } ?: if (ui.devices.isEmpty()) "No devices" else "Pick a device",
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, tint = c.textSecondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (ui.devices.isEmpty()) DropdownMenuItem(text = { Text(if (ui.adbMissing) "No devices — start a simulator below" else "No devices — plug one in or use Connect…") }, onClick = { open = false }, enabled = false)
            for (d in ui.devices) {
                DropdownMenuItem(
                    text = { Text(if (d.ready) d.label + simNote(ui, d) else "${d.label} (${d.state})") },
                    onClick = { open = false; onSelect(d.serial) },
                    enabled = d.ready,
                )
            }
            if (ui.avds.isNotEmpty()) {
                androidx.compose.material3.HorizontalDivider()
                Text(
                    if (ui.avdslim) "Emulators on the Mac · avdslim" else "Emulators on the Mac",
                    fontSize = 11.sp, color = c.textSecondary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                for (avd in ui.avds) {
                    val starting = ui.emuStates[avd.name] == "starting"
                    if (avd.serial != null) {
                        DropdownMenuItem(text = { Text("Stop ${avd.name}") }, onClick = { open = false; onStopEmulator(avd.serial) })
                    } else {
                        DropdownMenuItem(
                            text = { Text(if (starting) "${avd.name} — starting…" else "Start ${avd.name}…") },
                            onClick = { open = false; onStartAvd(avd.name) },
                            enabled = !starting,
                        )
                    }
                }
            }
            if (ui.sims.isNotEmpty()) {
                androidx.compose.material3.HorizontalDivider()
                Text(
                    if (ui.simslim) "iOS simulators on the Mac · simslim" else "iOS simulators on the Mac",
                    fontSize = 11.sp, color = c.textSecondary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                for (sim in ui.sims) {
                    val starting = ui.simStates[sim.udid] == "starting"
                    if (sim.booted) {
                        DropdownMenuItem(text = { Text("Stop ${sim.name}") }, onClick = { open = false; onStopSim(sim) })
                    } else {
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(if (starting) "${sim.name} — starting…" else "Start ${sim.name}…")
                                    Text(sim.runtime, fontSize = 11.sp, color = c.textSecondary)
                                }
                            },
                            onClick = { open = false; onStartSim(sim) },
                            enabled = !starting,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RunView(android: AndroidController, ui: AndroidUi) {
    val c = OcTheme.colors
    Row(Modifier.fillMaxWidth().padding(start = OcSpace.sm, end = OcSpace.xs, top = OcSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        val (pill, color) = when (ui.runState) {
            "running" -> "Building" to c.warning
            "succeeded" -> "Installed" to c.green
            "failed" -> "Failed" to c.errorText
            "stopped" -> "Stopped" to c.textSecondary
            else -> "Build & run" to c.textSecondary
        }
        StatusPill(pill, color)
        Spacer(Modifier.width(OcSpace.sm))
        Column(Modifier.weight(1f)) {
            val sub = ui.runCommand ?: ui.detected?.replace("<device>", ui.selected ?: "<device>") ?: ui.detectError
            Text(
                sub ?: "Run builds the app on the Mac and installs it on the selected device.",
                fontSize = 11.sp,
                lineHeight = 15.sp,
                fontFamily = if (sub != null) FontFamily.Monospace else FontFamily.Default,
                color = if (ui.detected == null && ui.runCommand == null && ui.detectError != null) c.errorText else c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (ui.running) TextButton(onClick = { android.stopRun() }, enabled = !ui.busy) { Text("Stop", color = c.errorText) }
        else Button(
            onClick = { android.run() },
            enabled = !ui.busy && ui.device?.ready == true && ui.detected != null,
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
            contentPadding = PaddingValues(horizontal = 18.dp),
        ) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (ui.runState == "running") "Building…" else "Run")
        }
    }
    LogList(
        lines = ui.runLines,
        icon = Icons.Outlined.PlayArrow,
        title = when {
            ui.detectError != null -> "Can't build this folder"
            ui.device?.ready != true -> "Pick a device"
            else -> "Build & run"
        },
        body = when {
            ui.detectError != null -> ui.detectError!!
            ui.device?.ready != true -> if (ui.adbMissing) "Start an iOS simulator from the device list; Run then builds and installs the app on it."
                else "Connect a device (USB on the Mac, an emulator, or Connect… for this phone over Wi-Fi), then Run builds the app and installs it."
            else -> "Run builds ${if (ui.iosSelected) "the iOS app" else "the Android app"} on the Mac and installs it on ${ui.device?.label}. Start Metro first for React Native / Expo."
        },
    )
}

@Composable
private fun LogcatView(
    android: AndroidController,
    ui: AndroidUi,
    filter: String,
    onFilter: (String) -> Unit,
    onAskAgent: ((String) -> Unit)? = null,
) {
    val c = OcTheme.colors
    val shown = remember(ui.logcatLines, filter) { if (filter.isBlank()) ui.logcatLines else ui.logcatLines.filter { it.text.contains(filter, ignoreCase = true) } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 560.dp
        if (narrow) {
            Row(Modifier.fillMaxWidth().padding(horizontal = OcSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                Segmented(
                    labels = LogcatMode.values().map { it.label },
                    selected = ui.logcatMode.ordinal,
                    onSelect = { android.setLogcatMode(LogcatMode.values()[it]) },
                )
                Spacer(Modifier.weight(1f))
                LogActions(android, shown, onAskAgent)
            }
            SearchField(
                value = filter,
                onValueChange = onFilter,
                placeholder = "Filter log",
                modifier = Modifier.padding(horizontal = OcSpace.sm, vertical = OcSpace.xs),
            )
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = OcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OcSpace.xs),
            ) {
                Segmented(
                    labels = LogcatMode.values().map { it.label },
                    selected = ui.logcatMode.ordinal,
                    onSelect = { android.setLogcatMode(LogcatMode.values()[it]) },
                )
                SearchField(
                    value = filter,
                    onValueChange = onFilter,
                    placeholder = "Filter log",
                    modifier = Modifier.weight(1f),
                )
                LogActions(android, shown, onAskAgent)
            }
        }
    }
    if (ui.logcatSkipped > 0) {
        Text(
            "${ui.logcatSkipped} lines skipped (too fast) — try App JS or Errors",
            fontSize = 11.sp,
            color = c.warning,
            modifier = Modifier.padding(horizontal = OcSpace.sm, vertical = OcSpace.xs),
        )
    }
    LogList(
        lines = shown,
        icon = Icons.AutoMirrored.Outlined.Article,
        title = when {
            ui.device?.ready != true -> "Pick a device"
            ui.logcatLines.isEmpty() -> "Waiting for log lines…"
            else -> "No lines match the filter"
        },
        body = when {
            ui.device?.ready != true -> "Logcat streams the selected device's log while this tab is open."
            ui.logcatLines.isEmpty() -> "The stream starts when this tab is open. App JS shows React Native's console output."
            else -> "Clear the filter to see the whole stream."
        },
    )
}

@Composable
private fun LogActions(android: AndroidController, shown: List<MetroLine>, onAskAgent: ((String) -> Unit)?) {
    val c = OcTheme.colors
    if (onAskAgent != null) {
        TextButton(
            onClick = {
                val text = shown.joinToString("\n") { it.text }
                if (text.isNotBlank()) onAskAgent(dev.opencode.mobile.ui.common.AgentPrompt.logcat(text))
            },
            enabled = shown.isNotEmpty(),
            contentPadding = PaddingValues(horizontal = 10.dp),
        ) { Text("Ask", color = if (shown.isNotEmpty()) c.link else c.faint) }
    }
    OcIconButton(
        icon = Icons.Outlined.DeleteSweep,
        contentDescription = "Clear log",
        onClick = { android.clearLogcat() },
        enabled = shown.isNotEmpty() || android.ui.value.logcatLines.isNotEmpty(),
    )
}

/** Streamed log lines (build output, logcat) with a tail follow and a real empty state. */
@Composable
private fun LogList(lines: List<MetroLine>, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    val c = OcTheme.colors
    val list = rememberLazyListState()
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.drop(1).collect { scrolling ->
            if (!scrolling) {
                val info = list.layoutInfo
                follow = info.visibleItemsInfo.lastOrNull()?.let { it.index >= info.totalItemsCount - 1 } ?: true
            }
        }
    }
    LaunchedEffect(lines.size, lines.lastOrNull()?.seq, follow) { if (follow && lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
    Box(Modifier.fillMaxSize().background(c.bg)) {
        if (lines.isEmpty()) EmptyState(icon = icon, title = title, body = body, modifier = Modifier.fillMaxSize())
        else LazyColumn(state = list, modifier = Modifier.fillMaxSize()) { items(lines, key = { it.seq }) { LogLineRow(it) } }
    }
}

/**
 * adb connect (and optionally Android 11+ "pair with code" first; host defaults to this phone), or, on
 * the QR code tab, pairing by scanning a code the Mac helper generated.
 */
@Composable
private fun ConnectDialog(
    qr: QrPairUi?,
    qrStarting: Boolean,
    qrSupported: Boolean,
    onStartQr: () -> Unit,
    onCancelQr: () -> Unit,
    onDismiss: () -> Unit,
    onConnect: (String, Int, Int?, String?) -> Unit,
) {
    val mine = remember { AndroidController.tailscaleIp() }
    var host by rememberSaveable { mutableStateOf(mine.orEmpty()) }
    var port by rememberSaveable { mutableStateOf("5555") }
    var pairPort by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var qrTab by rememberSaveable { mutableStateOf(false) }
    val showQr = qrTab && qrSupported
    // The QR pairing runs while its tab is open; switching back to the code form cancels it.
    LaunchedEffect(showQr) {
        if (showQr) { if (qr == null && !qrStarting) onStartQr() } else if (qr != null) onCancelQr()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect a device") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (qrSupported) dev.opencode.mobile.ui.common.Segmented(
                    labels = listOf("Pairing code", "QR code"),
                    selected = if (showQr) 1 else 0,
                    onSelect = { qrTab = it == 1 },
                )
                if (showQr) QrPairing(qr, qrStarting, onRetry = onStartQr)
                else {
                    Text(
                        if (mine != null) "Host is this phone's Tailscale address. On the phone: Developer options → Wireless debugging (needs Wi-Fi). " +
                            "First time: tap \"Pair device with pairing code\" and enter its port and code below; then use the IP & port shown on the Wireless debugging screen."
                        else "Enter the device's IP. For Android 11+ wireless debugging, pair first with the code from Developer options → Wireless debugging.",
                        fontSize = 12.sp, color = OcTheme.colors.textSecondary,
                    )
                    OutlinedTextField(host, { host = it.trim() }, label = { Text("Host") }, singleLine = true)
                    OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(pairPort, { pairPort = it.filter(Char::isDigit) }, label = { Text("Pairing port") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("Code") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                }
            }
        },
        confirmButton = {
            if (showQr) TextButton(onClick = onDismiss) { Text(if (qr?.state == "connected") "Done" else "Close") }
            else TextButton(
                onClick = { onConnect(host, port.toIntOrNull() ?: 5555, pairPort.toIntOrNull(), code.takeIf { it.length == 6 }) },
                enabled = host.isNotBlank() && port.isNotBlank(),
            ) { Text(if (code.length == 6 && pairPort.isNotBlank()) "Pair & connect" else "Connect") }
        },
        dismissButton = { if (!showQr) TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The QR code to scan on the target phone, and how far the helper got. */
@Composable
private fun QrPairing(qr: QrPairUi?, starting: Boolean, onRetry: () -> Unit) {
    val c = OcTheme.colors
    Text(
        "On the phone to connect: Developer options → Wireless debugging → Pair device with QR code, then scan this. " +
            "That phone and the Mac must be on the same Wi-Fi.",
        fontSize = 12.sp, color = c.textSecondary,
    )
    val payload = qr?.payload?.takeIf { it.isNotEmpty() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (payload != null && qr.state != "failed") QrImage(payload, Modifier.size(220.dp))
        else if (starting) Text("Starting…", fontSize = 13.sp, color = c.textSecondary, modifier = Modifier.padding(24.dp))
    }
    val status = when (qr?.state) {
        null -> null
        "waiting" -> "Waiting for the phone to scan…"
        "pairing" -> "Pairing with ${qr.address ?: "the phone"}…"
        "connecting" -> "Paired. Connecting…"
        "connected" -> "Connected: ${qr.serial ?: "the phone"}"
        "cancelled" -> "Cancelled"
        else -> qr.message ?: "Pairing failed"
    }
    status?.let { Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = if (qr?.state == "failed") c.errorText else c.textPrimary) }
    if (qr?.state == "failed" || qr?.state == "cancelled") TextButton(onClick = onRetry) { Text("Try again") }
}

/** Black-on-white modules (scanners want a light background, even in dark theme), with a quiet zone. */
@Composable
private fun QrImage(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) {
        runCatching {
            com.google.zxing.qrcode.QRCodeWriter().encode(
                text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 2, com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M),
            )
        }.getOrNull()
    } ?: return
    androidx.compose.foundation.Canvas(modifier.background(androidx.compose.ui.graphics.Color.White).semantics { contentDescription = "Pairing QR code" }) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(androidx.compose.ui.graphics.Color.Black, topLeft = androidx.compose.ui.geometry.Offset(x * cell, y * cell), size = androidx.compose.ui.geometry.Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

/** Phone sheet (app-bar button). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AndroidSheet(android: AndroidController, onDismiss: () -> Unit, screen: ScreenController? = null) {
    OcSheet(title = "Android", onDismissRequest = onDismiss) {
        AndroidPanel(android = android, screen = screen, modifier = Modifier.fillMaxWidth().heightIn(min = 420.dp, max = 680.dp))
    }
}

/** Phone app-bar button: build state dot / unseen error count. Only while the helper offers adb. */
@Composable
fun AndroidAction(appVm: dev.opencode.mobile.AppViewModel, vm: EditorViewModel) {
    val helperState by appVm.helper.collectAsState()
    if (!AndroidController.available(helperState)) return
    val ui by vm.android.ui.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Box {
            Icon(Icons.Outlined.PhoneAndroid, contentDescription = "Android", tint = if (ui.unseenErrors > 0) OcTheme.colors.errorText else OcTheme.colors.textSecondary)
            if (ui.unseenErrors > 0 || ui.running) {
                Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(if (ui.unseenErrors > 0) OcTheme.colors.errorText else OcTheme.colors.warning))
            }
        }
    }
    val screen = vm.screen.takeIf { ScreenController.available(helperState) }
    if (open) AndroidSheet(android = vm.android, onDismiss = { open = false }, screen = screen)
}

/** Badge next to the wide layout's Android tab. */
@Composable
fun AndroidTabBadge(ui: AndroidUi) {
    val c = OcTheme.colors
    when {
        ui.unseenErrors > 0 -> Text(
            if (ui.unseenErrors > 99) "99+" else ui.unseenErrors.toString(),
            fontSize = 10.sp, fontWeight = FontWeight.Bold, color = c.errorText,
            modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(8.dp)).background(c.errorBg).padding(horizontal = 6.dp, vertical = 2.dp),
        )
        ui.running -> Box(Modifier.padding(start = 6.dp).size(6.dp).clip(CircleShape).background(c.warning))
    }
}

/** adb reports the model with underscores; Build.MODEL has spaces. A USB/Wi-Fi device with our model is us. */
internal fun isThisPhone(d: AdbDevice): Boolean =
    d.transport != "emulator" && d.transport != "ios" && d.model != null && d.model.replace(' ', '_').equals(android.os.Build.MODEL.replace(' ', '_'), ignoreCase = true)

@Composable
private fun StartEmulatorDialog(avd: String, avdslim: Boolean, initial: EmuOptions, onDismiss: () -> Unit, onStart: (EmuOptions) -> Unit) {
    var headless by rememberSaveable { mutableStateOf(initial.headless) }
    var cold by rememberSaveable { mutableStateOf(initial.cold) }
    var slim by rememberSaveable { mutableStateOf(initial.slim) }
    var ram by rememberSaveable { mutableStateOf(initial.ram.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start $avd") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (avdslim) "Runs avdslim on the Mac: low-memory host flags, then slims the emulator after boot."
                    else "Runs the Android emulator on the Mac. (Install avdslim for a lighter emulator.)",
                    fontSize = 12.sp, color = OcTheme.colors.textSecondary,
                )
                SwitchRow("Headless (no window on the Mac)", headless) { headless = it }
                SwitchRow("Cold boot", cold) { cold = it }
                if (avdslim) SwitchRow("Slim after boot", slim) { slim = it }
                OutlinedTextField(ram, { ram = it.filter(Char::isDigit).take(5) }, label = { Text("RAM (MB)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        },
        confirmButton = { TextButton(onClick = { onStart(EmuOptions(headless, cold, (ram.toIntOrNull() ?: 1536).coerceIn(1024, 8192), slim)) }) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** " · slim · 0.9 GB" after a running simulator's name, when simslim has measured it. */
private fun simNote(ui: AndroidUi, d: AdbDevice): String {
    if (d.transport != "ios") return ""
    val sim = ui.sims.firstOrNull { it.udid == d.serial } ?: return ""
    val parts = listOfNotNull(
        when (sim.slim) { true -> "slim"; false -> "stock"; null -> null },
        sim.memory?.let { "%.1f GB".format(it / 1e9) },
    )
    return if (parts.isEmpty()) "" else " · " + parts.joinToString(" · ")
}

@Composable
private fun StartSimulatorDialog(sim: IosSim, simslim: Boolean, initial: SimOptions, onDismiss: () -> Unit, onStart: (SimOptions) -> Unit) {
    var slim by rememberSaveable { mutableStateOf(initial.slim) }
    var window by rememberSaveable { mutableStateOf(initial.window) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start ${sim.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (simslim) "${sim.runtime}. Boots through simslim on the Mac. Slim turns off ~170 background services the simulator " +
                        "doesn't need for development (Siri, Spotlight, iCloud…), about 4× less memory. Turn it off to boot it stock (it's slower to switch)."
                    else "${sim.runtime}. Boots the simulator with simctl. (Install simslim on the Mac for a much lighter simulator.)",
                    fontSize = 12.sp, color = OcTheme.colors.textSecondary,
                )
                if (simslim) SwitchRow("Slim", slim) { slim = it }
                SwitchRow("Show the Simulator window on the Mac", window) { window = it }
            }
        },
        confirmButton = { TextButton(onClick = { onStart(SimOptions(slim, window)) }) { Text("Start") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
