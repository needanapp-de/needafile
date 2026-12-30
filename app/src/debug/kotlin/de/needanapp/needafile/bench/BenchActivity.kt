package de.needanapp.needafile.bench

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import com.hierynomus.security.Cipher.CryptMode
import com.hierynomus.security.SecurityProvider
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import de.needanapp.needafile.remote.AUTH_PASSWORD
import de.needanapp.needafile.remote.FTP_TLS_EXPLICIT
import de.needanapp.needafile.remote.FTP_TLS_NONE
import de.needanapp.needafile.remote.RemoteConnections
import de.needanapp.needafile.remote.RemoteServer
import de.needanapp.needafile.remote.RemoteServersStore
import de.needanapp.needafile.remote.SERVER_TYPE_FTP
import de.needanapp.needafile.remote.SERVER_TYPE_SFTP
import de.needanapp.needafile.remote.SERVER_TYPE_SMB
import de.needanapp.needafile.remote.SERVER_TYPE_WEBDAV
import de.needanapp.needafile.remote.ServerFileSystem
import de.needanapp.needafile.remote.SmbCryptoProvider
import de.needanapp.needafile.remote.TransferTuning
import de.needanapp.needafile.security.KnownHosts
import de.needanapp.needafile.transfer.ResumableCopy
import de.needanapp.needafile.transfer.SkippedFiles
import de.needanapp.needafile.transfer.TransferControl
import de.needanapp.needafile.transfer.TransferPausedException
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.net.Socket
import java.util.Locale
import java.util.Random
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/**
 * Measuring tool of debug builds, never in a release: how fast copies to and from servers go with which
 * [TransferTuning], and how fast the phone's crypto is. Started by adb, results in the log (tag NfBench) and on screen.
 *
 * - mode=crypto
 * - mode=tcp host port dir=down|up mb
 * - mode=smb|sftp (server=<saved name> | host port user pass [hostkey="type blob"]) path dir=down|up [mb] reps
 *   variants="crypto=bc,block=1024,depth=1;crypto=fast,block=1024,depth=4" (sftp: ciphers=bc|fast,depth=16)
 * - mode=smbinfo (server=<saved name> | host port): dialect, cipher and block sizes the server agrees to
 * - mode=list server=<saved name> path: files of a folder from 100 MB on, to find one to read
 * - mode=verify kind=smb|sftp host port user pass [hostkey] path=<server folder> mb variants: a file of odd size up
 *   and down again the way the app copies, pausing once each way; compares the checksums (on the server: by hand)
 * - mode=many kind=smb|sftp|webdav|ftp host port user pass [hostkey] path=<server folder> count kb [pause=1] variants: a folder of
 *   many small files (in folders of 50) up and down again the way the app copies, files a second and checksums
 *
 * Uploads go only to servers given by host, never to a saved one: those are real servers.
 */
class BenchActivity : Activity() {
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(24, 160, 24, 160)
        }
        setContentView(ScrollView(this).apply { addView(output) })
        val args = intent.extras ?: Bundle()
        thread(name = "bench") {
            val saved = Tuning.current()
            try {
                run(args)
            } catch (e: Throwable) {
                log("FEHLER ${e.stackTraceToString()}")
            } finally {
                saved.apply()
                log("ENDE")
            }
        }
    }

    private fun log(line: String) {
        Log.i(TAG, line)
        runOnUiThread { output.append(line + "\n") }
    }

    private fun run(args: Bundle) {
        when (val mode = args.getString("mode")) {
            "crypto" -> crypto()
            "tcp" -> tcp(args)
            "smb", "sftp" -> transfers(args, mode)
            "smbinfo" -> smbInfo(args)
            "verify" -> verify(args)
            "many" -> many(args)
            "list" -> list(args)
            "ftpprobe" -> ftpProbe(args)
            else -> log("unbekannter mode: $mode")
        }
    }

    // ---- crypto ------------------------------------------------------------------------------------------------

    private fun crypto() {
        val data = ByteArray(CHUNK).also(Random(1)::nextBytes)
        val key = ByteArray(16).also(Random(2)::nextBytes)
        val key32 = ByteArray(32).also(Random(3)::nextBytes)
        val aad = ByteArray(32)
        fun nonce(i: Int) = ByteArray(12).also { it[0] = i.toByte(); it[1] = (i shr 8).toByte() }

        fun smbAead(name: String, provider: SecurityProvider) = rate("SMB AES-GCM $name") { i ->
            val cipher = provider.getAEADBlockCipher("AES/GCM/NoPadding")
            cipher.init(CryptMode.ENCRYPT, key, GCMParameterSpec(128, nonce(i)))
            cipher.updateAAD(aad, 0, aad.size)
            cipher.doFinal(data, 0, data.size)
        }
        smbAead("BouncyCastle (bisher)", BCSecurityProvider())
        smbAead("Android (neu)", SmbCryptoProvider())
        rate("SMB AES-CCM BouncyCastle (SMB 3.0)") { i ->
            val cipher = BCSecurityProvider().getAEADBlockCipher("AES/CCM/NoPadding")
            cipher.init(CryptMode.ENCRYPT, key, GCMParameterSpec(128, nonce(i).copyOf(11)))
            cipher.updateAAD(aad, 0, aad.size)
            cipher.doFinal(data, 0, data.size)
        }
        rate("SSH ChaCha20-Poly1305 BouncyCastle (bisher)") { i ->
            val cipher = ChaCha20Poly1305()
            cipher.init(true, AEADParameters(KeyParameter(key32), 128, nonce(i)))
            val out = ByteArray(cipher.getOutputSize(data.size))
            val n = cipher.processBytes(data, 0, data.size, out, 0)
            cipher.doFinal(out, n)
        }
        rate("SSH AES-GCM BouncyCastle") { i ->
            val cipher = org.bouncycastle.crypto.modes.GCMBlockCipher.newInstance(AESEngine.newInstance())
            cipher.init(true, AEADParameters(KeyParameter(key), 128, nonce(i)))
            val out = ByteArray(cipher.getOutputSize(data.size))
            val n = cipher.processBytes(data, 0, data.size, out, 0)
            cipher.doFinal(out, n)
        }
        rate("SSH AES-GCM Android (neu)") { i ->
            val cipher = Cipher.getInstance("AES/GCM/NoPadding", "AndroidOpenSSL")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(i)))
            cipher.doFinal(data)
        }
        rate("HMAC-SHA256 Android") { _ ->
            val mac = Mac.getInstance("HmacSHA256", "AndroidOpenSSL")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            mac.doFinal(data)
        }
        log("AES-CMAC bei Android: " + runCatching { Mac.getInstance("AESCMAC", "AndroidOpenSSL") }.isSuccess)
        log("Anbieter: " + java.security.Security.getProviders().joinToString { it.name })
    }

    /** MB/s of [work] on [CHUNK] bytes, run [CRYPTO_CHUNKS] times after a warm-up. */
    private fun rate(name: String, work: (Int) -> Unit) {
        repeat(4) { work(it) }
        val start = SystemClock.elapsedRealtimeNanos()
        repeat(CRYPTO_CHUNKS) { work(it + 10) }
        val seconds = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
        log(String.format(Locale.ROOT, "%-44s %7.1f MB/s", name, CRYPTO_CHUNKS * CHUNK / seconds / 1e6))
    }

    // ---- plain network --------------------------------------------------------------------------------------------

    private fun tcp(args: Bundle) {
        val host = args.getString("host")!!
        val port = args.getString("port")!!.toInt()
        val upload = args.getString("dir") == "up"
        val total = args.getString("mb", "256").toLong() * MB
        repeat(args.getString("reps", "2").toInt()) {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 10_000)
                val buffer = ByteArray(64 * 1024)
                socket.getOutputStream().write((if (upload) "U" else "D").toByteArray())
                socket.getOutputStream().write("$total\n".toByteArray())
                val start = SystemClock.elapsedRealtime()
                var done = 0L
                if (upload) {
                    while (done < total) {
                        val n = minOf(buffer.size.toLong(), total - done).toInt()
                        socket.getOutputStream().write(buffer, 0, n)
                        done += n
                    }
                    socket.shutdownOutput()
                    socket.getInputStream().read()
                } else {
                    val input = socket.getInputStream()
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        done += n
                    }
                }
                report("TCP ${if (upload) "hoch" else "runter"}", done, SystemClock.elapsedRealtime() - start)
            }
        }
    }

    // ---- server copies ------------------------------------------------------------------------------------------

    private fun transfers(args: Bundle, mode: String) {
        val (server, isSaved) = serverFrom(args, if (mode == "smb") SERVER_TYPE_SMB else SERVER_TYPE_SFTP) ?: return
        val upload = args.getString("dir") == "up"
        if (upload && isSaved) {
            log("Hochladen nur auf Testserver mit host-Angabe, nie auf gespeicherte Server")
            return
        }
        val path = args.getString("path")!!
        val limit = args.getString("mb", if (upload) "256" else "0").toLong() * MB
        val reps = args.getString("reps", "2").toInt()
        val hostKey = args.getString("hostkey")
        val knownHosts = KnownHosts(this)
        if (mode == "sftp" && hostKey != null && !isSaved) {
            val (type, blob) = hostKey.trim().split(' ').let { it[0] to it[1] }
            knownHosts.trust(server.host, server.port, KnownHosts.HostKey(type, blob))
        }
        try {
            for (variant in args.getString("variants", "").split(';', '+').filter { it.isNotBlank() }) {
                Tuning.parse(variant, mode).apply()
                val results = (1..reps).map {
                    val fs = RemoteConnections.create(this, server) as ServerFileSystem
                    try {
                        copy(fs, path, upload, limit)
                    } finally {
                        fs.close()
                    }
                }
                results.forEach { (bytes, ms) -> report("$mode ${if (upload) "hoch" else "runter"} [$variant]", bytes, ms) }
                val best = results.maxOf { (bytes, ms) -> bytes * 1000.0 / ms / 1e6 }
                log(String.format(Locale.ROOT, "  => bestes %.1f MB/s", best))
            }
        } finally {
            if (mode == "sftp" && hostKey != null && !isSaved) knownHosts.forget(server.host, server.port)
        }
    }

    /** Bytes and milliseconds of one copy, timed from the opened file to the last byte confirmed. */
    private fun copy(fs: ServerFileSystem, path: String, upload: Boolean, limit: Long): Pair<Long, Long> {
        var start = 0L
        var done = 0L
        fs.openTransfer().use { connection ->
            val buffer = ByteArray(64 * 1024).also(Random(4)::nextBytes)
            if (upload) {
                connection.write(path, 0, limit, System.currentTimeMillis()) { output ->
                    start = SystemClock.elapsedRealtime()
                    while (done < limit) {
                        val n = minOf(buffer.size.toLong(), limit - done).toInt()
                        output.write(buffer, 0, n)
                        done += n
                    }
                }
            } else {
                connection.read(path, 0) { input ->
                    start = SystemClock.elapsedRealtime()
                    while (limit <= 0 || done < limit) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        done += n
                    }
                }
            }
            val ms = SystemClock.elapsedRealtime() - start
            if (upload) connection.deleteFile(path)
            return done to ms
        }
    }

    private fun verify(args: Bundle) {
        val kind = args.getString("kind")!!
        val (server, isSaved) = serverFrom(args, if (kind == "smb") SERVER_TYPE_SMB else SERVER_TYPE_SFTP) ?: return
        if (isSaved) {
            log("Prüfen schreibt auf den Server: nur auf Testserver mit host-Angabe")
            return
        }
        val folder = args.getString("path")!!
        val size = args.getString("mb", "64").toLong() * MB + ODD_BYTES
        val knownHosts = KnownHosts(this)
        args.getString("hostkey")?.let { key ->
            val (type, blob) = key.trim().split(' ').let { it[0] to it[1] }
            knownHosts.trust(server.host, server.port, KnownHosts.HostKey(type, blob))
        }
        val work = File(cacheDir, "nf-verify").apply { deleteRecursively(); mkdirs() }
        val source = File(work, "verify.bin")
        val expected = writeSample(source, size)
        log("Quelle ${source.length()} Bytes, SHA-256 $expected")
        try {
            for (variant in args.getString("variants", "").split(';', '+').filter { it.isNotBlank() }) {
                Tuning.parse(variant, kind).apply()
                val fs = RemoteConnections.create(this, server) as ServerFileSystem
                try {
                    val up = PauseOnce(size * 2 / 5)
                    ResumableCopy.upload(fs, listOf(source), folder, SkippedFiles.NONE, up) { up.done = it.bytesDone }
                    log("[$variant] hoch fertig, Pause bei ${up.pausedAt / MB} MB")
                    val remote = fs.openTransfer().use { connection -> connection.list(folder).first { it.name == source.name } }
                    val target = File(work, "down").apply { deleteRecursively(); mkdirs() }
                    val down = PauseOnce(size / 2)
                    val written = ResumableCopy.download(fs, listOf(remote), target, SkippedFiles.NONE, down) { down.done = it.bytesDone }
                    val actual = sha256(written.single())
                    log("[$variant] runter fertig, Pause bei ${down.pausedAt / MB} MB, Größe ${written.single().length()}: " + if (actual == expected) "OK" else "FALSCH $actual")
                } finally {
                    fs.close()
                }
            }
        } finally {
            args.getString("hostkey")?.let { knownHosts.forget(server.host, server.port) }
            work.deleteRecursively()
        }
        // what the rest of the app (vaults, backups) gets afterwards
        log("Danach: AES/CTR von ${Cipher.getInstance("AES/CTR/NoPadding").provider.name}, AES/GCM von ${Cipher.getInstance("AES/GCM/NoPadding").provider.name}")
    }

    private fun many(args: Bundle) {
        val kind = args.getString("kind")!!
        val type = when (kind) {
            "smb" -> SERVER_TYPE_SMB
            "webdav" -> SERVER_TYPE_WEBDAV
            "ftp" -> SERVER_TYPE_FTP
            else -> SERVER_TYPE_SFTP
        }
        val (server, isSaved) = serverFrom(args, type) ?: return
        if (isSaved) {
            log("Prüfen schreibt auf den Server: nur auf Testserver mit host-Angabe")
            return
        }
        val folder = args.getString("path")!!
        val count = args.getString("count", "500").toInt()
        val bytes = args.getString("kb", "100").toInt() * 1024
        val pause = args.getString("pause") == "1"
        val knownHosts = KnownHosts(this)
        args.getString("hostkey")?.let { key ->
            val (type, blob) = key.trim().split(' ').let { it[0] to it[1] }
            knownHosts.trust(server.host, server.port, KnownHosts.HostKey(type, blob))
        }
        val work = File(cacheDir, "nf-many").apply { deleteRecursively(); mkdirs() }
        val source = File(work, "many")
        val expected = HashMap<String, String>()
        repeat(count) { index ->
            val file = File(source, "d${index / FILES_PER_FOLDER}/f$index.bin").apply { parentFile!!.mkdirs() }
            expected[file.relativeTo(source).path] = writeSample(file, (bytes + index % 100).toLong(), index.toLong())
        }
        // large files go one after the other beside the small ones
        repeat(args.getString("large", "0").toInt()) { index ->
            val file = File(source, "big$index.bin")
            expected[file.name] = writeSample(file, args.getString("largemb", "20").toLong() * MB + index, LARGE_SEED + index)
        }
        val total = expected.keys.sumOf { File(source, it).length() }
        log("Quelle $count Dateien, ${total / 1024} KiB")
        try {
            for (variant in args.getString("variants", "").split(';', '+').filter { it.isNotBlank() }) {
                Tuning.parse(variant, kind).apply()
                val fs = RemoteConnections.create(this, server) as ServerFileSystem
                try {
                    val up = PauseOnce(if (pause) total * 2 / 5 else Long.MAX_VALUE)
                    val upWatch = ProgressWatch()
                    val downWatch = ProgressWatch()
                    var start = SystemClock.elapsedRealtime()
                    ResumableCopy.upload(fs, listOf(source), folder, SkippedFiles.NONE, up) { up.done = it.bytesDone; upWatch.see(it) }
                    val upMs = SystemClock.elapsedRealtime() - start
                    val remote = fs.openTransfer().use { connection -> connection.list(folder).first { it.name == source.name } }
                    val target = File(work, "down").apply { deleteRecursively(); mkdirs() }
                    val down = PauseOnce(if (pause) total / 2 else Long.MAX_VALUE)
                    start = SystemClock.elapsedRealtime()
                    ResumableCopy.download(fs, listOf(remote), target, SkippedFiles.NONE, down) { down.done = it.bytesDone; downWatch.see(it) }
                    val downMs = SystemClock.elapsedRealtime() - start
                    val copied = File(target, source.name)
                    val wrong = expected.count { (path, hash) -> File(copied, path).let { !it.isFile || sha256(it) != hash } }
                    val extra = copied.walk().count { it.isFile } - expected.size
                    fs.delete(listOf(remote.path)) {}
                    log(
                        String.format(
                            Locale.ROOT,
                            "[%s] hoch %.1f s = %.0f Dateien/s, runter %.1f s = %.0f Dateien/s%s: %s",
                            variant, upMs / 1000.0, count * 1000.0 / upMs, downMs / 1000.0, count * 1000.0 / downMs,
                            if (pause) ", Pausen bei ${up.pausedAt / 1024}/${down.pausedAt / 1024} KiB" else "",
                            if (wrong == 0 && extra == 0) "OK" else "FALSCH ($wrong falsch, $extra zu viel)",
                        ),
                    )
                    log("  Fortschritt hoch: ${upWatch.summary()}; runter: ${downWatch.summary()}")
                } finally {
                    fs.close()
                }
            }
        } finally {
            args.getString("hostkey")?.let { knownHosts.forget(server.host, server.port) }
            work.deleteRecursively()
        }
    }

    /** Fills [file] with [size] bytes that differ from block to block, so a block in the wrong place shows. */
    private fun writeSample(file: File, size: Long, seed: Long = SAMPLE_SEED): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val random = Random(seed)
        val buffer = ByteArray(CHUNK)
        file.outputStream().use { output ->
            var left = size
            while (left > 0) {
                val n = minOf(left, buffer.size.toLong()).toInt()
                random.nextBytes(buffer)
                output.write(buffer, 0, n)
                digest.update(buffer, 0, n)
                left -= n
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(CHUNK)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Counts the reports of a copy and how often its bytes or file number went back. */
    private class ProgressWatch {
        private var reports = 0
        private var bytesBack = 0
        private var mostBack = 0L
        private var filesBack = 0
        private var lastBytes = 0L
        private var lastFile = 0
        private var beyond = 0

        fun see(progress: de.needanapp.needafile.transfer.TransferProgress) {
            reports++
            if (progress.bytesDone < lastBytes) {
                bytesBack++
                mostBack = maxOf(mostBack, lastBytes - progress.bytesDone)
            }
            if (progress.fileIndex < lastFile) filesBack++
            if (progress.bytesDone > progress.bytesTotal || progress.fileIndex > progress.fileCount) beyond++
            lastBytes = progress.bytesDone
            lastFile = progress.fileIndex
        }

        fun summary() = "$reports Meldungen, Bytes ${bytesBack}× zurück (max ${mostBack / 1024} KiB), Datei ${filesBack}× zurück, ${beyond}× über Gesamt"
    }

    /** Pauses the copy once at [at] bytes and goes on at once, the way a pause and resume in the app does. */
    private class PauseOnce(private val at: Long) : TransferControl {
        @Volatile
        var done = 0L
        var pausedAt = -1L
            private set

        override fun checkpoint() {
            if (pausedAt < 0 && done >= at) {
                pausedAt = done
                throw TransferPausedException()
            }
        }

        override fun shouldWaitFor(error: Throwable) = false

        override fun awaitRetry(problem: Throwable?, outageStart: Long) {
            if (problem != null) throw problem
        }
    }

    private fun smbInfo(args: Bundle) {
        val (server, _) = serverFrom(args, SERVER_TYPE_SMB, needsLogin = false) ?: return
        for (provider in listOf("bc", "fast")) {
            val config = SmbConfig.builder()
                .withEncryptData(true)
                .withBufferSize(8 * MB.toInt())
                .apply { if (provider == "fast") withSecurityProvider(SmbCryptoProvider()) }
                .build()
            SMBClient(config).use { client ->
                client.connect(server.host, server.port.takeIf { it > 0 } ?: RemoteServer.DEFAULT_SMB_PORT).use { connection ->
                    val protocol = connection.negotiatedProtocol
                    log(
                        "SMB $provider: ${protocol.dialect}, Chiffre ${connection.connectionContext.cipherId}, " +
                            "max lesen ${protocol.maxReadSize / 1024} KiB, schreiben ${protocol.maxWriteSize / 1024} KiB",
                    )
                }
            }
        }
    }

    /** commons-net's client with its data connection open to the probe, which ends it in different ways. */
    private class ProbeFtp : org.apache.commons.net.ftp.FTPClient() {
        fun openData(command: String, path: String): Socket? = _openDataConnection_(command, path)
    }

    /** Times the steps of plain FTP uploads, ending the data connection in different ways. */
    private fun ftpProbe(args: Bundle) {
        val host = args.getString("host") ?: return log("host fehlt")
        val port = args.getString("port")!!.toInt()
        val data = ByteArray(100 * 1024).also { Random(1).nextBytes(it) }
        val ftp = ProbeFtp()
        ftp.isUseEPSVwithIPv4 = true
        ftp.connect(host, port)
        ftp.login(args.getString("user"), args.getString("pass"))
        ftp.enterLocalPassiveMode()
        ftp.setFileType(org.apache.commons.net.ftp.FTP.BINARY_FILE_TYPE)
        ftp.makeDirectory("/probe")
        val sink = args.getString("sink")?.toInt()
        for (kb in listOf(1, 10, 30, 100, 1000)) {
            val bytes = data.copyOf(kb * 1024).also { Random(2).nextBytes(it) }
            val count = 10
            var ftpMs = 0L
            var tcpMs = 0L
            repeat(count) { i ->
                val start = SystemClock.elapsedRealtime()
                val socket = ftp.openData("STOR", "/probe/p$i")!!
                socket.getOutputStream().write(bytes)
                socket.close()
                ftp.completePendingCommand()
                ftpMs += SystemClock.elapsedRealtime() - start
                if (sink != null) {
                    val begin = SystemClock.elapsedRealtime()
                    Socket().use { raw ->
                        raw.connect(InetSocketAddress(host, sink))
                        raw.getOutputStream().write(bytes)
                        raw.shutdownOutput()
                        raw.getInputStream().read()
                    }
                    tcpMs += SystemClock.elapsedRealtime() - begin
                }
            }
            log("[$kb KB] FTP-Hochladen je Datei ${ftpMs / count} ms" + if (sink != null) ", reines TCP je Verbindung ${tcpMs / count} ms" else "")
        }
        repeat(10) { ftp.deleteFile("/probe/p$it") }
        ftp.removeDirectory("/probe")
        ftp.logout()
        ftp.disconnect()
    }

    private fun list(args: Bundle) {
        val (server, _) = serverFrom(args, null) ?: return
        val fs = RemoteConnections.create(this, server) as ServerFileSystem
        try {
            fs.openTransfer().use { connection ->
                connection.list(args.getString("path", "/")).forEach {
                    if (it.isDirectory) log("[Ordner] ${it.path}") else if (it.size >= 100 * MB) log("${it.size / MB} MB ${it.path}")
                }
            }
        } finally {
            fs.close()
        }
    }

    /** The server to measure and whether it is a saved (real) one; null after logging why there is none. */
    private fun serverFrom(args: Bundle, type: String?, needsLogin: Boolean = true): Pair<RemoteServer, Boolean>? {
        args.getString("server")?.let { name ->
            val server = RemoteServersStore.getServers(this).firstOrNull { it.name == name }
            if (server == null || (type != null && server.type != type)) {
                log("kein gespeicherter Server \"$name\" dieser Art")
                return null
            }
            return server to true
        }
        val host = args.getString("host") ?: return null.also { log("host oder server fehlt") }
        val server = RemoteServer(
            name = "bench",
            host = host,
            port = args.getString("port")!!.toInt(),
            type = type ?: SERVER_TYPE_SMB,
            authType = AUTH_PASSWORD,
            username = if (needsLogin) args.getString("user").orEmpty() else "",
            password = if (needsLogin) args.getString("pass").orEmpty() else "",
            url = if (type == SERVER_TYPE_WEBDAV) "http://$host:${args.getString("port")}/" else "",
            ftpTls = if (type == SERVER_TYPE_FTP) FTP_TLS_NONE else FTP_TLS_EXPLICIT,
        )
        return server to false
    }

    private fun report(name: String, bytes: Long, ms: Long) {
        log(String.format(Locale.ROOT, "%-60s %6d MB in %6.1f s = %6.1f MB/s", name, bytes / MB, ms / 1000.0, bytes * 1000.0 / ms / 1e6))
    }

    /** The values of [TransferTuning] a measurement uses. */
    private data class Tuning(
        val smbPlatformCrypto: Boolean,
        val smbBlockSize: Int,
        val smbInFlight: Int,
        val sftpPlatformCiphers: Boolean,
        val sftpInFlight: Int,
        val parallelFiles: Int,
    ) {
        fun apply() {
            TransferTuning.smbPlatformCrypto = smbPlatformCrypto
            TransferTuning.smbBlockSize = smbBlockSize
            TransferTuning.smbInFlight = smbInFlight
            TransferTuning.sftpPlatformCiphers = sftpPlatformCiphers
            TransferTuning.sftpInFlight = sftpInFlight
            TransferTuning.parallelFiles = parallelFiles
        }

        companion object {
            fun current() = Tuning(
                TransferTuning.smbPlatformCrypto,
                TransferTuning.smbBlockSize,
                TransferTuning.smbInFlight,
                TransferTuning.sftpPlatformCiphers,
                TransferTuning.sftpInFlight,
                TransferTuning.parallelFiles,
            )

            /** "crypto=bc,block=1024,depth=4" for SMB, "ciphers=fast,depth=32" for SFTP; what's left out stays as it is now. */
            fun parse(variant: String, mode: String): Tuning {
                var tuning = current()
                variant.split(',').map { it.trim().split('=') }.filter { it.size == 2 }.forEach { (key, value) ->
                    tuning = when {
                        mode == "smb" && key == "crypto" -> tuning.copy(smbPlatformCrypto = value == "fast")
                        mode == "smb" && key == "block" -> tuning.copy(smbBlockSize = value.toInt() * 1024)
                        mode == "smb" && key == "depth" -> tuning.copy(smbInFlight = value.toInt())
                        mode == "sftp" && key == "ciphers" -> tuning.copy(sftpPlatformCiphers = value == "fast")
                        mode == "sftp" && key == "depth" -> tuning.copy(sftpInFlight = value.toInt())
                        key == "files" -> tuning.copy(parallelFiles = value.toInt())
                        else -> throw IllegalArgumentException("$key in $variant")
                    }
                }
                return tuning
            }
        }
    }

    companion object {
        private const val TAG = "NfBench"
        private const val MB = 1024L * 1024
        private const val CHUNK = 1024 * 1024
        private const val CRYPTO_CHUNKS = 48
        private const val ODD_BYTES = 12345L
        private const val SAMPLE_SEED = 77L
        private const val LARGE_SEED = 100_000L
        private const val FILES_PER_FOLDER = 50
    }
}
