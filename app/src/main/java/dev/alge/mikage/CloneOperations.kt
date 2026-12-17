package dev.alge.mikage

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat
import dev.alge.mikage.data.CloneConfig
import dev.alge.mikage.data.CloneRepository
import dev.alge.mikage.data.Settings
import dev.alge.mikage.data.SourceKind
import dev.alge.mikage.engine.ApkSources
import dev.alge.mikage.engine.CloneEngine
import dev.alge.mikage.engine.IconFactory
import dev.alge.mikage.engine.SourceApks
import dev.alge.mikage.install.InstallResult
import dev.alge.mikage.install.SessionInstaller
import dev.alge.mikage.install.ShizukuInstaller
import dev.alge.mikage.sandbox.Sandbox

/** Build + install pipeline shared by the UI and the background update worker. */
object CloneOperations {

    fun resolveSource(context: Context, config: CloneConfig): SourceApks = when (config.sourceKind) {
        SourceKind.INSTALLED -> ApkSources.installed(context, config.sourcePackage)
        SourceKind.FILE -> ApkSources.stored(context, ApkSources.sourceDir(context, config.id))
    }

    suspend fun buildAndInstall(
        context: Context,
        config: CloneConfig,
        allowPrompt: Boolean = true,
        log: (String) -> Unit,
    ): InstallResult {
        val source = resolveSource(context, config)
        log("Source: ${source.label} ${source.versionName ?: ""} (${source.files.size} APK file(s))")

        val iconPng = IconFactory.render(config, source.icon)?.let(IconFactory::toPng)
        val outputs = CloneEngine(context, config).build(config, source.files, iconPng, log)

        val settings = Settings(context)
        val result = if (config.inSandbox) {
            if (allowPrompt) {
                log("Installing into the sandbox…")
                Sandbox.install(context, config.clonePackage, outputs)
            } else {
                InstallResult(false, "Sandbox installs can't run in the background")
            }
        } else if (settings.useShizuku && ShizukuInstaller.hasPermission()) {
            log("Installing with Shizuku…")
            ShizukuInstaller.install(context, outputs).also { if (!it.success) log("Shizuku couldn't install: ${it.message}") }
        } else if (allowPrompt) {
            // Shizuku is switched on but can't be used: say why, or nobody knows what the prompt is for.
            if (settings.useShizuku) ShizukuInstaller.problem(context)?.let { log("$it Installing with Android's installer instead.") }
            log("Waiting for Android installer confirmation…")
            SessionInstaller.install(context, config.clonePackage, outputs)
        } else {
            InstallResult(false, "Shizuku is not available for a background install")
        }

        outputs.firstOrNull()?.parentFile?.deleteRecursively()
        if (result.success) {
            CloneRepository.get(context).upsert(
                config.copy(builtVersionCode = source.versionCode, builtVersionName = source.versionName),
            )
        }
        log(if (result.success) "✓ ${result.message}" else "✗ ${result.message}")
        return result
    }

    /** Installed version code of a package, or null when it is not installed. */
    fun installedVersion(context: Context, packageName: String): Long? = try {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(packageName, 0))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** Like [installedVersion], but looks inside the sandbox for clones that live there. */
    fun installedVersion(context: Context, config: CloneConfig): Long? =
        if (config.inSandbox) config.builtVersionCode.takeIf { Sandbox.contains(context, config.clonePackage) }
        else installedVersion(context, config.clonePackage)

    /** Clones whose original app has a newer version than the one they were built from. */
    fun outdated(context: Context): List<CloneConfig> =
        CloneRepository.get(context).clones.value.filter { c ->
            c.sourceKind == SourceKind.INSTALLED && c.builtVersionCode > 0 &&
                installedVersion(context, c) != null &&
                (installedVersion(context, c.sourcePackage) ?: 0) > c.builtVersionCode
        }
}
