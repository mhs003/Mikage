package dev.alge.mikage.install

import android.content.Context

/**
 * Android's install checker: the service that looks at a sideloaded APK and quietly deletes it when it
 * dislikes the app. Two of the three switches behind it are only writable by the shell, so changing
 * them needs Shizuku. Nothing here is guessed: each value is a constant, and nothing a caller passes
 * is ever run.
 */
object DeviceSettings {
    /** Ids the shell service accepts. Kept here so the service and the app agree on one list. */
    const val INSTALL_CHECK = "install_check"

    /** What each id does, as `settings put global <key> <value>`. */
    val COMMANDS: Map<String, List<String>> = mapOf(
        // The checker itself.
        "checker_off" to listOf("settings", "put", "global", "package_verifier_enable", "0"),
        "checker_on" to listOf("settings", "put", "global", "package_verifier_enable", "1"),
        // Whether installs made over adb are checked at all.
        "adb_installs_off" to listOf("settings", "put", "global", "verifier_verify_adb_installs", "0"),
        "adb_installs_on" to listOf("settings", "put", "global", "verifier_verify_adb_installs", "1"),
        // Its own consent prompt, which otherwise blocks every install with a dialog.
        "consent_hide" to listOf("settings", "put", "global", "package_verifier_user_consent", "-1"),
        "consent_show" to listOf("settings", "put", "global", "package_verifier_user_consent", "0"),
    )

    /** One [INSTALL_CHECK] action turns the checker off for good, or back on. */
    private val OFF = listOf("checker_off", "adb_installs_off", "consent_hide")
    private val ON = listOf("checker_on", "adb_installs_on", "consent_show")

    /** True when Mikage can change these at all, which needs a working Shizuku. */
    fun canChange(context: Context): Boolean = ShizukuInstaller.isUsable(context)

    /**
     * Turns Android's sideload checking off (or back on). Returns null on success, or what stopped it,
     * in words a user can act on.
     */
    suspend fun setInstallCheck(context: Context, enabled: Boolean): String? {
        ShizukuInstaller.problem(context)?.let { return it }
        for (id in if (enabled) ON else OFF) {
            val problem = ShizukuInstaller.runDeviceSetting(context, id)
            if (problem != null) return problem
        }
        return null
    }
}
