package dev.alge.mikage.install

/**
 * Checks for anything the shell service is about to pass to a command. The service runs with shell
 * rights, so every value that comes in over the binder has to pass one of these first.
 */
object ShellArgs {
    const val SELF = "dev.alge.mikage"

    private const val IDENT = "[A-Za-z_$][A-Za-z0-9_$]*"
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val CLASS_NAME = Regex("^\\.?$IDENT(\\.$IDENT)*$")

    /** A well-formed package name, whatever it is. */
    fun isPackageName(s: String): Boolean = PACKAGE.matches(s)

    /** A well-formed package name that isn't Mikage itself. Its clones are fine. */
    fun isPackage(s: String): Boolean = isPackageName(s) && s != SELF

    /** `package/.Class` or `package/full.Class`, nothing else. */
    fun isComponent(s: String): Boolean {
        val parts = s.split('/')
        return parts.size == 2 && isPackage(parts[0]) && CLASS_NAME.matches(parts[1])
    }

    /** Seconds a quick command may run (dumpsys, pidof, am start, logcat, stop-user) before it is killed. */
    const val QUICK_SECONDS = 15L

    /** Seconds a command that writes packages or users may run. Big clone installs are slow on weak phones. */
    const val SLOW_SECONDS = 600L

    /** What the service returns when it had to kill a command. Starts with `Failure:`, so no caller reads it as success. */
    const val TIMED_OUT = "Failure: timed out"

    /** The reply for a finished command: its output, or [TIMED_OUT] when it was killed (partial output is dropped). */
    fun result(output: String, timedOut: Boolean): String = if (timedOut) TIMED_OUT else output

    /** `pm install-create` writes its session id as `Success: created install session [1234]`, on either stream. */
    private val SESSION_ID = Regex("\\[(\\d+)]")

    /** The session id in [output], or null when there isn't one (the session was never made). */
    fun sessionId(output: String): String? = SESSION_ID.find(output)?.groupValues?.get(1)

    /** Why `pm install-create` gave no session id, or [TIMED_OUT] when it was killed. */
    fun createFailure(output: String): String = failure(output, "couldn't create an install session")

    /** Why `pm install-write`/`install-commit` said no, in one line the user can read. */
    fun writeFailure(output: String): String = failure(output, "the install failed")

    /**
     * `pm` puts the useful part of a failure in its message, but its output also carries the Java stack
     * that raised it. The first two useful lines are kept and the stack is dropped.
     */
    fun failure(output: String, fallback: String): String {
        val lines = output.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("at ") && !it.startsWith("java.lang.") && it != "Caused by:" }
            .dropWhile { isDiagnostic(it) }
            .toList()
        return lines.firstOrNull()?.let { first ->
            val message = lines.drop(1).firstOrNull { !it.equals(first) }
            if (message != null) "$first $message" else first
        } ?: "$fallback (no output from the installer)"
    }

    /** SELinux denials and the like come before (or instead of) what pm actually said. */
    private fun isDiagnostic(line: String): Boolean =
        line.startsWith("avc:") || line.startsWith("W/") || line.startsWith("E/") || line.startsWith("I/") ||
            line.startsWith("D/") || line.startsWith("V/")

    /** How long a test launch may wait: 3 to 10 seconds. */
    fun clampSeconds(n: Int): Int = n.coerceIn(3, 10)
}
