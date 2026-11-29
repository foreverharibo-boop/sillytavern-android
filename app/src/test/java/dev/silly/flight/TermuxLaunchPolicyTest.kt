package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test

class TermuxLaunchPolicyTest {
    @Test fun remoteAndMalformedAddressesNeverLaunchPhoneCommands() {
        for (url in listOf("https://example.com:8000", "http://127.0.0.1.example.com", "file:///tmp/x", "http://localhost:0", "http://localhost:65536", "nonsense"))
            assertNull(TermuxLaunchPolicy.endpoint(url))
        assertEquals(8000, TermuxLaunchPolicy.endpoint("http://127.0.0.1:8000/")?.port)
        assertEquals("::1", TermuxLaunchPolicy.endpoint("http://[::1]:8000/")?.host)
        assertEquals(443, TermuxLaunchPolicy.endpoint("https://localhost/")?.port)
    }
    @Test fun installationPathIsAnArgumentNotExecutableShellText() {
        val path = "/data/data/com.termux/files/home/strange ' folder; touch /tmp/bad"
        val args = TermuxLaunchPolicy.arguments(path)
        assertEquals(path, args.last())
        assertFalse(args[1].contains("touch"))
        assertEquals(TermuxLaunchPolicy.DEFAULT_DIRECTORY, TermuxLaunchPolicy.directory("~/SillyTavern"))
    }
    @Test fun rejectsCommandsInsteadOfPaths() {
        for (path in listOf("psta", "cd ~/SillyTavern", "/path\ncommand", "~/path\u0000")) {
            try { TermuxLaunchPolicy.directory(path); fail("Accepted invalid path") }
            catch (_: IllegalArgumentException) { }
        }
    }
}
