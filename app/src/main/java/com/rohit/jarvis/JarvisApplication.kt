package com.rohit.jarvis

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Keeps a short log of errors that happened, so they can be read in Settings → Diagnostics. */
object CrashLog {
    @Volatile var dir: File? = null
    private val times = ArrayDeque<Long>()

    fun add(tag: String, t: Throwable) {
        try {
            val d = dir ?: return
            val f = File(d, "caught_errors.txt")
            val line = "[${SimpleDateFormat("dd MMM HH:mm:ss", Locale.ENGLISH).format(Date())}] $tag: ${Log.getStackTraceString(t).take(1400)}\n"
            val old = if (f.exists()) f.readText() else ""
            f.writeText((old + line).takeLast(7000))
        } catch (_: Exception) {}
    }

    /** True if errors come in a flood (many in 3 seconds): then it is better to let the app restart than to spin. */
    @Synchronized fun storm(): Boolean {
        val now = System.currentTimeMillis()
        times.addLast(now)
        while (times.isNotEmpty() && now - times.first() > 3000) times.removeFirst()
        return times.size > 25
    }

    fun read(ctx: Context): String {
        val f = File(ctx.filesDir, "caught_errors.txt")
        return if (f.exists()) f.readText() else ""
    }
}

class JarvisApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.dir = filesDir
        val prefs = Prefs(this)
        Bus.uiLang.value = prefs.uiLang
        Bus.name.value = prefs.assistantName

        // 1) errors on background threads / coroutines never kill the app; they are logged
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            CrashLog.add("thread ${t.name}", e)
            if (CrashLog.storm()) {
                try { File(filesDir, "last_crash.txt").writeText("${Date()}\nthread=${t.name}\n" + Log.getStackTraceString(e).take(3500)) } catch (_: Exception) {}
                old?.uncaughtException(t, e)
            }
        }

        // 2) errors on the main thread are caught too: the app (and the JARVIS service / island) keeps running
        Handler(Looper.getMainLooper()).post {
            while (true) {
                try {
                    Looper.loop()
                } catch (e: Throwable) {
                    CrashLog.add("main", e)
                    if (CrashLog.storm()) {
                        try { File(filesDir, "last_crash.txt").writeText("${Date()}\nmain thread storm\n" + Log.getStackTraceString(e).take(3500)) } catch (_: Exception) {}
                        throw e
                    }
                }
            }
        }
    }
}

/** Answers "why does my app close?": last crash + how Android says the last processes ended. */
object Diagnostics {
    fun report(ctx: Context): String {
        val sb = StringBuilder()
        sb.append("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n\n")

        val caught = CrashLog.read(ctx)
        if (caught.isNotBlank()) sb.append("ERRORS THAT WERE CAUGHT (app kept running):\n").append(caught.takeLast(2600)).append("\n\n")
        val crash = File(ctx.filesDir, "last_crash.txt")
        if (crash.exists()) sb.append("LAST CRASH (app bug):\n").append(crash.readText().take(1800)).append("\n\n")
        else sb.append("No app crash recorded. ✓\n\n")

        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val am = ctx.getSystemService(ActivityManager::class.java)
                val list = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 8)
                if (list.isEmpty()) sb.append("Android exit history: empty.\n")
                else {
                    sb.append("HOW ANDROID ENDED THE APP (latest first):\n")
                    val f = SimpleDateFormat("dd MMM HH:mm", Locale.ENGLISH)
                    list.forEach {
                        sb.append("• ${f.format(Date(it.timestamp))}  ${name(it.reason)}")
                        val hint = hint(it.reason)
                        if (hint.isNotEmpty()) sb.append("\n   → $hint")
                        if (!it.description.isNullOrBlank()) sb.append("\n   (${it.description})")
                        sb.append("\n")
                    }
                }
            } catch (e: Exception) { sb.append("Exit history unavailable: ${e.message}\n") }
        } else sb.append("Exit history needs Android 11+.\n")
        return sb.toString()
    }

    private fun name(r: Int) = when (r) {
        1 -> "EXIT_SELF"; 2 -> "SIGNALED (killed)"; 3 -> "LOW_MEMORY"; 4 -> "CRASH"; 5 -> "CRASH_NATIVE"
        6 -> "ANR (not responding)"; 7 -> "INIT_FAILURE"; 8 -> "PERMISSION_CHANGE"; 9 -> "EXCESSIVE_RESOURCE_USAGE"
        10 -> "USER_REQUESTED"; 11 -> "USER_STOPPED"; 12 -> "DEPENDENCY_DIED"; 13 -> "OTHER"; 14 -> "FREEZER"
        15 -> "PACKAGE_STATE_CHANGE"; 16 -> "PACKAGE_UPDATED"; else -> "UNKNOWN($r)"
    }

    private fun hint(r: Int) = when (r) {
        2, 14, 12 -> "Phone chya battery-manager ne app band kela. Battery → No restriction + Autostart ON kara."
        3 -> "Phone chi RAM kami padli, Android ne app band kela."
        4, 5 -> "App crash zala. Var 'LAST CRASH' text mala pathva."
        6 -> "App respond karat navhta (ANR)."
        8 -> "Permission badallyamule Android ne app restart kela."
        9 -> "Jast battery/CPU vaparla mhanun Android ne band kela."
        10, 11 -> "Tumhi (Force stop / swipe / Stop button) ne band kela."
        16 -> "App update zala."
        else -> ""
    }
}
