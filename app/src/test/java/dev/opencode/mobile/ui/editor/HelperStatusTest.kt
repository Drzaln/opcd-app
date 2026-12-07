package dev.opencode.mobile.ui.editor

import dev.opencode.mobile.data.net.HelperInfo
import dev.opencode.mobile.data.net.HelperManager
import dev.opencode.mobile.data.net.HelperState
import dev.opencode.mobile.data.net.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperStatusTest {
    private fun ready(vararg features: String) =
        HelperState.Ready(HelperInfo(hostname = "mac-studio", features = features.toList()))

    @Test
    fun mapsAdvertisedFeatures() {
        val all = ready("lsp", "format", "search", "metro", "adb", "screen", "ios", "simscreen")
        for (feature in HelperFeature.values()) assertTrue(feature.name, HelperStatus.available(all, feature))
        assertFalse(HelperStatus.available(ready("lsp"), HelperFeature.METRO))
    }

    @Test
    fun androidAndScreenAggregateTheirFeatures() {
        assertTrue(HelperStatus.available(ready("ios"), HelperFeature.ANDROID))
        assertTrue(HelperStatus.available(ready("adb"), HelperFeature.ANDROID))
        assertFalse(HelperStatus.available(ready("metro"), HelperFeature.ANDROID))
        assertTrue(HelperStatus.available(ready("simscreen"), HelperFeature.SCREEN))
        assertFalse(HelperStatus.available(ready("adb"), HelperFeature.SCREEN))
    }

    @Test
    fun detailsNameTheFix() {
        val absent = HelperStatus.detail(HelperState.Absent("http://100.64.0.2:4097"), HelperFeature.METRO)
        assertTrue(absent.contains("100.64.0.2:4097"))
        assertTrue(absent.contains("npm start"))

        val unpaired = HelperStatus.detail(HelperState.Unpaired(HelperInfo(hostname = "mac-studio")), HelperFeature.LSP)
        assertTrue(unpaired.contains("mac-studio"))
        assertTrue(unpaired.contains("Settings → Mac helper"))

        val failed = HelperStatus.detail(HelperState.Failed("Helper disconnected: bye"), HelperFeature.SEARCH)
        assertTrue(failed.contains("Helper disconnected: bye"))

        val missingTool = HelperStatus.detail(ready("lsp"), HelperFeature.ANDROID)
        assertTrue(missingTool.contains("mac-studio"))
        assertTrue(missingTool.contains("adb"))

        val pairing = HelperStatus.detail(HelperState.Pairing("1234"), HelperFeature.METRO)
        assertTrue(pairing.contains("1234"))
    }

    @Test
    fun busyOnlyWhileLookingOrPairing() {
        assertTrue(HelperStatus.busy(HelperState.Checking))
        assertTrue(HelperStatus.busy(HelperState.Connecting(HelperInfo())))
        assertTrue(HelperStatus.busy(HelperState.Pairing("1234")))
        assertFalse(HelperStatus.busy(HelperState.Idle))
        assertFalse(HelperStatus.busy(HelperState.Absent("http://mac:4097")))
        assertFalse(HelperStatus.busy(ready("metro")))
    }

    @Test
    fun summariesAreShortAndStable() {
        assertEquals("Not running", HelperStatus.summary(HelperState.Absent("http://mac:4097")))
        assertEquals("Not paired", HelperStatus.summary(HelperState.Unpaired(HelperInfo())))
        assertEquals("Connected", HelperStatus.summary(ready("metro")))
        assertEquals("Not connected", HelperStatus.summary(HelperState.Failed("x")))
    }

    @Test
    fun helperHostComesFromTheServer() {
        assertEquals("100.64.0.2", HelperManager.hostOf(ServerConfig(baseUrl = "http://100.64.0.2:4096")))
        assertEquals("::1", HelperManager.hostOf(ServerConfig(baseUrl = "http://[::1]:4096")))
    }
}

class HelperPanelStateTest {
    private val udid = "0C0FFEE0-1111-4222-8333-944455556666"

    @Test
    fun runDetectedFollowsTheSelectedPlatform() {
        val android = AndroidUi(
            devices = listOf(AdbDevice("emulator-5554", "device", "sdk", "emulator")),
            selected = "emulator-5554",
            runDetected = "./gradlew installDebug",
            runDetectedIos = "npx expo run:ios --device <device>",
        )
        assertEquals("./gradlew installDebug", android.detected)

        val ios = android.copy(
            devices = listOf(AdbDevice(udid, "device", "iPhone 17", "ios")),
            selected = udid,
            runDetectIosError = "This folder is not an Expo or React Native project",
        )
        assertEquals("This folder is not an Expo or React Native project", ios.detectError)
        assertTrue(ios.iosSelected)
    }

    @Test
    fun simulatorSerialsAreUuids() {
        assertTrue(isSimulatorSerial(udid))
        assertFalse(isSimulatorSerial("emulator-5554"))
        assertFalse(isSimulatorSerial("192.168.0.42:41234"))
    }

    @Test
    fun metroProblemsIgnoreCodeFramesAndExternalIsRunning() {
        val ui = MetroUi(
            state = "external",
            lines = listOf(
                MetroLine(1, MetroLevel.ERROR, "Unable to resolve"),
                MetroLine(2, MetroLevel.ERROR, "  at Module._resolveFilename", frame = true),
                MetroLine(3, MetroLevel.WARN, "deprecated"),
                MetroLine(4, MetroLevel.INFO, "Bundled"),
            ),
        )
        assertTrue(ui.running)
        assertEquals(2, ui.problems)
        assertFalse(MetroUi(state = "stopped").running)
        assertTrue(MetroUi(state = "starting").running)
    }
}
