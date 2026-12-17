package dev.alge.mikage

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat
import dev.alge.mikage.data.CloneConfig
import dev.alge.mikage.data.CloneRepository
import dev.alge.mikage.data.Settings
import dev.alge.mikage.data.SourceKind
import dev.alge.mikage.engine.ApkSources
import dev.alge.mikage.engine.BuiltClone
import dev.alge.mikage.engine.CloneEngine
import dev.alge.mikage.engine.IconFactory
import dev.alge.mikage.engine.SourceApks
import dev.alge.mikage.install.InstallResult
import dev.alge.mikage.install.Installers
import dev.alge.mikage.install.SessionInstaller
import dev.alge.mikage.install.ShizukuInstaller
import dev.alge.mikage.sandbox.Sandbox
import java.io.File

/** Build + install pipeline shared by the UI and the background update worker. */
object CloneOperations {

    /**
     * Copies a build where another app can read it. Internal storage, not cache: Android may clear cache
     * while the other installer is still opening the file. The next hand-off clears the one before.
     */
    private fun keepOutputs(context: Context, outputs: List<File>): List<File> {
        val to = File(context.filesDir, "handoff").apply { deleteRecursively(); mkdirs() }
        return outputs.map { apk -> File(to, apk.name).also { apk.copyTo(it, overwrite = true) } }
    }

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

        // Kept, so the clone can be put back after an uninstall without building it again.
        BuiltClone.save(context, config, outputs)
        return installBuilt(context, config, outputs, allowPrompt, log)
    }

    /**
     * Puts an already-built clone on the phone without building it again: the same installer choice,
     * the same logs, and the same bookkeeping as a build that installs straight away.
     */
    suspend fun installExisting(
        context: Context,
        config: CloneConfig,
        allowPrompt: Boolean = true,
        log: (String) -> Unit,
    ): InstallResult {
        val apks = BuiltClone.apks(context, config)
        if (apks.isEmpty()) {
            val noBuild = InstallResult(false, "No build of this clone is kept. Build it first.")
            log("✗ ${noBuild.message}")
            return noBuild
        }
        log("Installing the build from ${apks.size} APK file(s)…")
        return installBuilt(context, config, apks, allowPrompt, log)
    }

    private suspend fun installBuilt(
        context: Context,
        config: CloneConfig,
        outputs: List<File>,
        allowPrompt: Boolean,
        log: (String) -> Unit,
    ): InstallResult {
        val settings = Settings(context)
        val installer = if (config.inSandbox) null else Installers.chosen(context)
        val result = if (config.inSandbox) {
            if (allowPrompt) {
                log("Installing into the sandbox…")
                Sandbox.install(context, config.clonePackage, outputs)
            } else {
                InstallResult(false, "Sandbox installs can't run in the background")
            }
        } else {
            if (settings.useShizuku && installer == null && ShizukuInstaller.isUsable(context)) {
                log("Installing with Shizuku…")
                ShizukuInstaller.install(context, outputs).also { if (!it.success) log("Shizuku couldn't install: ${it.message}") }
            } else if (installer != null) {
                // Moved out of the build folder, because the other app reads the APKs after this returns.
                log("Handing the clone to ${installer.label}…")
                val error = Installers.handOff(context, installer, keepOutputs(context, outputs))
                if (error != null) InstallResult(false, error) else InstallResult(true, "Opened in ${installer.label}")
            } else if (allowPrompt) {
                // Shizuku is switched on but can't be used: say why, or nobody knows what the prompt is for.
                if (settings.useShizuku) ShizukuInstaller.problem(context)?.let { log("$it Installing with Android's installer instead.") }
                log("Waiting for Android installer confirmation…")
                SessionInstaller.install(context, config.clonePackage, outputs)
            } else {
                InstallResult(false, "Shizuku is not available for a background install")
            }
        }

        // A handed-off build is the other installer's to read now, so it only goes once an installer of
        // ours has finished with it; the next hand-off clears the one before. A kept build is left alone.
        if (installer == null) outputs.firstOrNull()?.parentFile?.deleteRecursively()
        if (result.success) CloneRepository.get(context).upsert(withBuiltVersion(context, config, outputs))
        log(if (result.success) "✓ ${result.message}" else "✗ ${result.message}")
        return result
    }

    /**
     * [config] with the version it was built from filled in. A fresh build takes the source's version;
     * a kept build keeps the one it already records.
     */
    private fun withBuiltVersion(context: Context, config: CloneConfig, outputs: List<File>): CloneConfig {
        // A fresh build is still sitting in the engine's scratch folder, so its APKs aren't kept ones yet.
        if (outputs.firstOrNull()?.parentFile?.parentFile?.name == "built") {
            return config.takeIf { it.builtVersionCode > 0 } ?: config
        }
        val source = runCatching { resolveSource(context, config) }.getOrNull()
        return config.copy(builtVersionCode = source?.versionCode ?: config.builtVersionCode, builtVersionName = source?.versionName)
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
