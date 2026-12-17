package dev.alge.mikage.install

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Shizuku user service. Runs as the shell user, so it can drive `pm install-*` directly — this is
 * what makes installs silent. APK contents are streamed in over file descriptors.
 */
@Keep
class ShellService() : IShellService.Stub() {

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : this()

    override fun destroy() = exitProcess(0)

    override fun installApks(apks: List<ParcelFileDescriptor>, sizes: LongArray): String {
        if (apks.isEmpty() || apks.size != sizes.size) return "Failure: nothing to install"
        // Not merged streams: Android 14+ writes the session id on stderr while it also prints status on
        // stdout, so reading one stream can miss it. Both are kept and searched.
        val create = exec(ShellArgs.SLOW_SECONDS, "pm", "install-create", "--user", "current", "-r", "-S", sizes.sum().toString())
        val session = ShellArgs.sessionId(create.output) ?: return ShellArgs.createFailure(create.output)
        var committed = false
        try {
            apks.forEachIndexed { i, fd ->
                val proc = ProcessBuilder("pm", "install-write", "-S", sizes[i].toString(), session, "$i.apk", "-")
                    .redirectErrorStream(true)
                    .start()
                // A broken pipe here means pm rejected the write (session gone, storage full); its own
                // message is read below and is the one worth reporting.
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                        proc.outputStream.use { input.copyTo(it) }
                    }
                } catch (_: java.io.IOException) {
                    proc.outputStream.close()
                }
                val out = proc.inputStream.bufferedReader().readText()
                if (!proc.waitFor(ShellArgs.SLOW_SECONDS, TimeUnit.SECONDS)) {
                    proc.destroyForcibly()
                    return "Failure: install-write timed out"
                }
                if (!out.contains("Success")) return ShellArgs.writeFailure(out)
            }
            // Reading pm's "Success" doesn't install anything by itself; the commit below does.
            committed = true
            val commit = run(ShellArgs.SLOW_SECONDS, "pm", "install-commit", session)
            return if (commit.startsWith("Failure:")) ShellArgs.writeFailure(commit) else commit
        } catch (t: Throwable) {
            return "Failure: ${t.message ?: t.javaClass.simpleName}"
        } finally {
            // Only an abandoned session is dropped; a committed one is the system's business now.
            if (!committed) run("pm", "install-abandon", session)
        }
    }

    override fun allowAppOp(packageName: String, op: String): String {
        // Only the special-access ops Mikage offers, and only a well-formed package name, so this
        // can't be used to run anything else as the shell user.
        val byUid = ALLOWED_OPS[op] ?: return "Failure: op not allowed"
        if (!ShellArgs.isPackageName(packageName)) return "Failure: bad package name"
        val args = buildList {
            add("appops"); add("set")
            if (byUid) add("--uid")
            add(packageName); add(op); add("allow")
        }
        val out = run(*args.toTypedArray())
        return if (out.isEmpty()) "Success" else if (out.startsWith("Failure:")) out else "Failure: $out"
    }

    // Spaces: clone profiles Mikage creates. Every call that touches one first checks that the user
    // really is a clone profile named by Mikage, so none of this can reach the personal profile,
    // the sandbox, Secure Folder or anyone else's profiles.

    override fun cloneLimit(): Int = UserDump.cloneLimit(run("dumpsys", "user"))

    override fun createSpace(parentUserId: Int, number: Int): String {
        if (parentUserId < 0 || number !in 1..99) return "Failure: bad arguments"
        val out = run(ShellArgs.SLOW_SECONDS, "pm", "create-user", "--profileOf", parentUserId.toString(), "--user-type", UserDump.CLONE_TYPE, "${UserDump.SPACE_PREFIX} $number")
        val id = Regex("created user id (\\d+)").find(out)?.groupValues?.get(1) ?: return if (out.startsWith("Failure:")) out else "Failure: $out"
        run("am", "start-user", id)
        return "Success:$id"
    }

    override fun removeSpace(userId: Int): String {
        if (!isOurSpace(userId)) return "Failure: not a Mikage space"
        return run(ShellArgs.SLOW_SECONDS, "pm", "remove-user", userId.toString())
    }

    override fun installExisting(packageName: String, userId: Int): String {
        if (!ShellArgs.isPackage(packageName)) return "Failure: bad package name"
        if (!isOurSpace(userId)) return "Failure: not a Mikage space"
        return run(ShellArgs.SLOW_SECONDS, "pm", "install-existing", "--user", userId.toString(), packageName)
    }

    override fun uninstallFromSpace(packageName: String, userId: Int): String {
        if (!ShellArgs.isPackageName(packageName)) return "Failure: bad package name"
        if (!isOurSpace(userId)) return "Failure: not a Mikage space"
        return run(ShellArgs.SLOW_SECONDS, "pm", "uninstall", "--user", userId.toString(), packageName)
    }

    override fun trimSpace(userId: Int, keep: List<String>): String {
        if (!isOurSpace(userId)) return "Failure: not a Mikage space"
        if (keep.any { !ShellArgs.isPackageName(it) }) return "Failure: bad package name"
        val user = userId.toString()
        val intent = arrayOf("-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER")
        // Direct-boot aware and unaware both, so a space that's still locked lists everything it has
        var launcher = run("cmd", "package", "query-activities", "--components", "--query-flags", "786432", "--user", user, *intent)
        if (!launcher.contains('/')) launcher = run("cmd", "package", "query-activities", "--components", "--user", user, *intent)
        val system = run("pm", "list", "packages", "-s", "--user", user)
        if (system.startsWith("Failure")) return system
        val removed = SpaceTrim.extras(launcher, system, keep.toSet()).count { pkg ->
            run(ShellArgs.SLOW_SECONDS, "pm", "uninstall", "--user", user, pkg).contains("Success")
        }
        return "Success:$removed"
    }

    override fun startSpace(userId: Int): String {
        if (!isOurSpace(userId)) return "Failure: not a Mikage space"
        return run("am", "start-user", userId.toString())
    }

    override fun listSpaces(): String {
        val dump = run("dumpsys", "user")
        val users = run("pm", "list", "users")
        return UserDump.spaceNumbers(users).filterKeys { UserDump.isClone(dump, it) }.entries.joinToString("\n") { (id, number) ->
            val apps = run("pm", "list", "packages", "--user", id.toString(), "-3").lines()
                .map { it.removePrefix("package:").trim() }.filter { ShellArgs.isPackageName(it) }
            "$id|$number|${apps.joinToString(",")}"
        }
    }

    override fun stopSpace(userId: Int): String {
        if (!isOurSpace(userId)) return "Failure: not a Mikage space"
        // No -w: its wait has no timeout. Prints nothing when it works.
        val out = run("am", "stop-user", "-f", userId.toString())
        return if (out.isEmpty()) "Success" else if (out.startsWith("Failure:")) out else "Failure: $out"
    }

    override fun runningUsers(): String {
        val users = UserDump.runningUsers(run("dumpsys", "user"))
        // User 0 always runs, so nothing at all means the dump couldn't be read
        return if (users.isNullOrEmpty()) "Failure: unknown" else users.sorted().joinToString(",")
    }

    override fun testLaunch(component: String, seconds: Int): String {
        if (!ShellArgs.isComponent(component)) return "Failure: bad component"
        val pkg = component.substringBefore('/')
        // The phone's own clock, since this runs on the phone
        val since = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(System.currentTimeMillis()))
        val started = run("am", "start", "-W", "-n", component)
        val amLines = started.lines().map { it.trim() }.filter { it.startsWith("Error:") || it.startsWith("Warning:") }.map { "AM: $it" }
        try { Thread.sleep(ShellArgs.clampSeconds(seconds) * 1000L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        // Only processes of the main user, so the same app running in a space or the sandbox can't pass for this one
        val pids = LaunchLog.parsePids(run("pidof", pkg)).filter { pid ->
            val uid = try { LaunchLog.uidOf(File("/proc/$pid/status").readText()) } catch (_: Exception) { null }
            uid != null && LaunchLog.isUser0(uid)
        }.toSet()
        // Only system_server's own "Start proc" lines are believed; any app can log a fake one
        val systemPids = LaunchLog.parsePids(run("pidof", "system_server"))
        // Read only: never clears the log
        val log = run("logcat", "-d", "-b", "crash,main,system", "-T", since, "-v", "threadtime")
        val kept = LaunchLog.filter(log.lines(), pkg, pids, systemPids)
        // Binder carries about 1 MB, so the reply is cut to whole lines well below that
        return LaunchLog.capReply(listOf(if (pids.isEmpty()) "DEAD" else "ALIVE") + amLines + kept)
    }

    /** Runs a settings command from the fixed list in DeviceSettings. */
    override fun deviceSetting(id: String): String {
        val cmd = DeviceSettings.COMMANDS[id] ?: return "Failure: setting not allowed"
        val out = run(*cmd.toTypedArray())
        return if (out.isEmpty()) "Success" else if (out.startsWith("Failure:")) out else "Failure: $out"
    }

    private fun isOurSpace(userId: Int): Boolean = UserDump.isSpace(run("dumpsys", "user"), run("pm", "list", "users"), userId)

    private companion object {
        // op -> whether Android tracks it per uid (true) or per package (false)
        val ALLOWED_OPS = mapOf(
            "MANAGE_EXTERNAL_STORAGE" to true,
            "REQUEST_INSTALL_PACKAGES" to false,
            "SYSTEM_ALERT_WINDOW" to false,
        )
    }

    /** What a command printed, with its two streams kept apart. */
    class Exec(val stdout: String, val stderr: String, val timedOut: Boolean) {
        val output: String get() = listOf(stdout, stderr).filter { it.isNotEmpty() }.joinToString("\n")
        val success: Boolean get() = !timedOut && stderr.isEmpty() && !stdout.startsWith("Failure")
    }

    /** Runs a fixed command with the quick time limit. */
    private fun run(vararg cmd: String): String = run(ShellArgs.QUICK_SECONDS, *cmd)

    /** Runs a fixed command and returns its output. Gives up after [seconds] and then returns [ShellArgs.TIMED_OUT]. */
    private fun run(seconds: Long, vararg cmd: String): String {
        val result = exec(seconds, *cmd)
        return ShellArgs.result(result.output.trim(), result.timedOut)
    }

    /**
     * Runs a fixed command with both streams read separately. Reading them merged loses output when a
     * command writes to stderr and Android kills it straight after.
     */
    private fun exec(seconds: Long, vararg cmd: String): Exec {
        val proc = ProcessBuilder(*cmd).start()
        val out = StringBuffer()
        val err = StringBuffer()
        // Read on the side so a full pipe can't stall the command
        val readers = listOf(
            Thread { try { proc.inputStream.bufferedReader().forEachLine { out.append(it).append('\n') } } catch (_: Exception) {} },
            Thread { try { proc.errorStream.bufferedReader().forEachLine { err.append(it).append('\n') } } catch (_: Exception) {} },
        ).onEach { it.isDaemon = true; it.start() }
        var timedOut = false
        try {
            if (!proc.waitFor(seconds, TimeUnit.SECONDS)) { timedOut = true; proc.destroyForcibly() }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            timedOut = true
            proc.destroyForcibly()
        }
        readers.forEach { it.join(2000) }
        return Exec(out.toString().trim(), err.toString().trim(), timedOut)
    }
}
