package dev.alge.mikage.install

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSettingsTest {
    @Test
    fun everyCommandIsSettingsPutGlobal() {
        // The shell service runs these as-is, so none of them may be anything but a plain settings write.
        for ((id, cmd) in DeviceSettings.COMMANDS) {
            assertEquals(id, "settings", cmd[0])
            assertEquals(id, "put", cmd[1])
            assertEquals(id, "global", cmd[2])
            assertEquals(id, 5, cmd.size)
        }
    }

    @Test
    fun offAndOnAreExactOpposites() {
        val off = DeviceSettings.COMMANDS.getValue("checker_off")
        val on = DeviceSettings.COMMANDS.getValue("checker_on")
        assertEquals(off.dropLast(1), on.dropLast(1))
        assertEquals("0", off.last())
        assertEquals("1", on.last())

        val adbOff = DeviceSettings.COMMANDS.getValue("adb_installs_off")
        val adbOn = DeviceSettings.COMMANDS.getValue("adb_installs_on")
        assertEquals("0", adbOff.last())
        assertEquals("1", adbOn.last())
    }

    @Test
    fun unknownIdIsNotACommand() {
        assertNull(DeviceSettings.COMMANDS["reboot"])
        assertNull(DeviceSettings.COMMANDS[""])
        assertNotNull(DeviceSettings.COMMANDS["checker_off"])
    }

    @Test
    fun keysAreStable() {
        // These names are written on the phone; changing one silently would leave a setting half-applied.
        val keys = DeviceSettings.COMMANDS.values.map { it[3] }.toSet()
        assertTrue(keys.containsAll(setOf("package_verifier_enable", "verifier_verify_adb_installs", "package_verifier_user_consent")))
    }
}
