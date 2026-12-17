package dev.alge.mikage.install

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellArgsTest {
    @Test
    fun packages() {
        assertTrue(ShellArgs.isPackage("com.example.app"))
        // Mikage itself is never a target, its clones are fine
        assertFalse(ShellArgs.isPackage("dev.alge.mikage"))
        assertTrue(ShellArgs.isPackage("dev.alge.mikage.clone.x"))
        for (bad in listOf("a", "com.foo;reboot", "../x", "com.foo bar", "", "com.foo\nreboot", "com.foo-bar.x")) {
            assertFalse(bad, ShellArgs.isPackage(bad))
        }
    }

    @Test
    fun components() {
        assertTrue(ShellArgs.isComponent("com.foo/.Main"))
        assertTrue(ShellArgs.isComponent("com.foo/com.foo.Main"))
        assertTrue(ShellArgs.isComponent("com.foo/.Outer\$Inner"))
        for (bad in listOf(
            "com.foo", "com.foo/", "com.foo/.Main --user 0", "dev.alge.mikage/.MainActivity", "/.Main",
            "com.foo/.Main;reboot", "com.foo/..Main", "com.foo/.Main.", "com.foo/a/b", "com.foo/.Main\n", "com.foo/ .Main", "com.foo/-n",
        )) {
            assertFalse(bad, ShellArgs.isComponent(bad))
        }
    }

    @Test
    fun timeoutNeverLooksLikeSuccess() {
        assertEquals("Failure: timed out", ShellArgs.result("partial output", true))
        assertTrue(ShellArgs.result("", true).startsWith("Failure:"))
        assertEquals("Success", ShellArgs.result("Success", false))
        assertEquals("", ShellArgs.result("", false))
    }

    @Test
    fun sessionIdFromEitherStream() {
        // The shape every Android version prints, stdout or stderr alike
        assertEquals("1234", ShellArgs.sessionId("Success: created install session [1234]"))
        assertEquals("42", ShellArgs.sessionId("avc:  denied  { x } \nSuccess: created install session [42]"))
        // Nothing to install yet
        assertNull(ShellArgs.sessionId("Failure: session already exists"))
        assertNull(ShellArgs.sessionId("Failure: timed out"))
    }

    @Test
    fun createFailureExplains() {
        assertTrue(ShellArgs.createFailure("Failure: timed out").startsWith("Failure:"))
        assertTrue(ShellArgs.createFailure("").contains("couldn't create"))
        // pm's stack trace is not shown to the user, only the first useful line
        val out = "Failure: [INSTALL_FAILED_INSUFFICIENT_STORAGE]\n\tat com.android.server.pm.PackageManagerShellCommand.runInstallCreate"
        assertEquals("Failure: [INSTALL_FAILED_INSUFFICIENT_STORAGE]", ShellArgs.createFailure(out))
    }

    @Test
    fun writeFailureKeepsTheReason() {
        assertEquals(
            "Failure: [INSTALL_FAILED_UPDATE_INCOMPATIBLE] Package dev.alge.mikage.clone.x signatures do not match",
            ShellArgs.writeFailure(
                "avc: denied { foo }\nFailure: [INSTALL_FAILED_UPDATE_INCOMPATIBLE]\n" +
                    "Package dev.alge.mikage.clone.x signatures do not match\n" +
                    "\tat com.android.server.pm.PackageManagerService.lambda\$installPackage",
            ),
        )
        // Only stack, no message: the fallback still says what happened
        assertTrue(ShellArgs.writeFailure("at com.android.server.pm.Foo.bar").contains("install failed"))
        assertTrue(ShellArgs.writeFailure("").contains("install failed"))
    }

    @Test
    fun seconds() {
        assertEquals(3, ShellArgs.clampSeconds(0))
        assertEquals(5, ShellArgs.clampSeconds(5))
        assertEquals(10, ShellArgs.clampSeconds(99))
        assertEquals(3, ShellArgs.clampSeconds(-4))
    }
}
