package com.soniclab.fx.audio

import rikka.shizuku.Shizuku
import android.content.pm.PackageManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Read-only, fixed shell commands. Never falls back to app privileges. */
object PrivilegedScan {
    data class Result(val ids: Set<Int>, val report: String)
    private fun command(vararg args: String): String {
        val method = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        method.isAccessible = true
        val process = method.invoke(null, args, null, null) as Process
        val readers = Executors.newFixedThreadPool(3)
        try {
            val out = readers.submit<String> { process.inputStream.bufferedReader().use { it.readText() } }
            val err = readers.submit<String> { process.errorStream.bufferedReader().use { it.readText() } }
            val exit = readers.submit<Int> { process.waitFor() }
            val status = exit.get(15, TimeUnit.SECONDS)
            val stdout = out.get(2, TimeUnit.SECONDS)
            val stderr = err.get(2, TimeUnit.SECONDS)
            check(status == 0) { "Code $status : ${stderr.take(300)}" }
            return stdout
        } catch (e: Exception) {
            val cause = e.cause ?: e
            throw IllegalStateException("${args.joinToString(" ")} : ${cause.message ?: cause.javaClass.simpleName}", e)
        } finally {
            try { process.destroy() } catch (_: Exception) {}
            readers.shutdownNow()
        }
    }
    fun parse(audio: String, uid: Int): Set<Int> {
        val uidPattern = Regex("(?:uid|u/pid)\\s*[:=]\\s*(\\d+)", RegexOption.IGNORE_CASE)
        val sessionPattern = Regex("(?:sessionId|session id|session)\\s*[:=]\\s*(\\d+)", RegexOption.IGNORE_CASE)
        val started = Regex("(?:state|state:)\\s*[:=]?\\s*started\\b", RegexOption.IGNORE_CASE)
        return audio.lineSequence().filter { started.containsMatchIn(it) && uidPattern.find(it)?.groupValues?.get(1)?.toIntOrNull() == uid }
            .mapNotNull { sessionPattern.find(it)?.groupValues?.get(1)?.toIntOrNull() }.filter { it > 0 }.toSet()
    }
    fun scan(): Result = try {
        check(Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) { "Shizuku indisponible ou non autorisé" }
        val identity = command("id", "-u").trim()
        check(identity == "2000" || identity == "0") { "UID inattendu : $identity" }
        val packages = command("pm", "list", "packages", "-U", "com.spotify.music")
        val uid = Regex("package:com\\.spotify\\.music\\s+uid:(\\d+)").find(packages)?.groupValues?.get(1)?.toIntOrNull() ?: error("UID Spotify introuvable")
        val audio = command("dumpsys", "audio")
        val ids = parse(audio, uid)
        val relevant = audio.lineSequence().filter { it.contains("piid", true) && it.contains(uid.toString()) }.take(12).joinToString("\n").take(2500)
        Result(ids, "Shizuku UID=$identity ; Spotify UID=$uid\nSessions Spotify actives : $ids\nExtrait audio :\n$relevant")
    } catch (e: Exception) { Result(emptySet(), "Scan privilégié : ${e.message ?: e.javaClass.simpleName}") }
}
