package de.needanapp.needafile.remote

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import com.hierynomus.smbj.share.File as SmbFile

/**
 * Reads an SMB file with several requests of [blockSize] on their way at once. SMBJ's own stream asks for the next
 * block only once the last one arrived, so the line stands still for a round trip every block. The first block goes
 * alone: a small file stays one request, more follow only while the file goes on.
 */
internal class SmbParallelInput(
    private val file: SmbFile,
    start: Long,
    private val blockSize: Int,
    private val inFlight: Int,
) : InputStream() {
    private class Block(val bytes: ByteArray, val length: Int)

    // SMBJ only offers blocking reads to apps, so every request waiting for its answer needs a thread
    private val executor: ExecutorService = Executors.newFixedThreadPool(inFlight) { task ->
        Thread(task, "smb-read").apply { isDaemon = true }
    }
    private val pending = ArrayDeque<Future<Block>>()
    private val spare = ArrayDeque<ByteArray>()
    private var nextOffset = start
    private var current: Block? = null
    private var position = 0
    private var isEnd = false
    private var isClosed = false

    init {
        request()
    }

    private fun request() {
        val offset = nextOffset
        val bytes = spare.removeFirstOrNull() ?: ByteArray(blockSize)
        nextOffset += blockSize
        pending.addLast(executor.submit<Block> { readBlock(bytes, offset) })
    }

    /** Fills [bytes] from [offset] on; less only at the end of the file. */
    private fun readBlock(bytes: ByteArray, offset: Long): Block {
        var filled = 0
        while (filled < blockSize) {
            val read = file.read(bytes, offset + filled, filled, blockSize - filled)
            if (read <= 0) break
            filled += read
        }
        return Block(bytes, filled)
    }

    /** The next block in order, null after the end of the file. */
    private fun nextBlock(): Block? {
        if (isEnd) return null
        val block = awaitResult(pending.removeFirst())
        if (block.length < blockSize) {
            isEnd = true
        } else {
            while (pending.size < inFlight) request()
        }
        return block
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (isClosed) throw IOException("Stream closed")
        if (len == 0) return 0
        var block = current
        while (block == null || position >= block.length) {
            block?.let { spare.addLast(it.bytes) }
            block = nextBlock()
            current = block
            position = 0
            if (block == null) return -1
        }
        val count = minOf(len, block.length - position)
        System.arraycopy(block.bytes, position, b, off, count)
        position += count
        return count
    }

    /** Requests still on their way are left to finish on their own; closing the file ends them anyway. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        pending.forEach { it.cancel(false) }
        pending.clear()
        executor.shutdown()
    }
}

/**
 * Writes an SMB file with several requests of [blockSize] on their way at once, where SMBJ's own stream waits for every
 * block's answer before it sends the next. The server may keep a later block while an earlier one fails, see
 * [TransferConnection.rewriteMargin].
 */
internal class SmbParallelOutput(
    private val file: SmbFile,
    start: Long,
    private val blockSize: Int,
    private val inFlight: Int,
) : OutputStream() {
    private class Write(val answer: Future<Long>, val bytes: ByteArray, val offset: Long, val length: Int)

    private val pending = ArrayDeque<Write>()
    private val spare = ArrayDeque<ByteArray>()
    private var buffer = ByteArray(blockSize)
    private var filled = 0
    private var offset = start
    private var isClosed = false

    override fun write(b: Int) {
        if (filled == blockSize) send()
        buffer[filled++] = b.toByte()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (isClosed) throw IOException("Stream closed")
        var from = off
        var left = len
        while (left > 0) {
            val count = minOf(left, blockSize - filled)
            System.arraycopy(b, from, buffer, filled, count)
            filled += count
            from += count
            left -= count
            if (filled == blockSize) send()
        }
    }

    private fun send() {
        if (filled == 0) return
        while (pending.size >= inFlight) finishOldest()
        pending.addLast(Write(file.writeAsync(buffer, offset, 0, filled), buffer, offset, filled))
        offset += filled
        buffer = spare.removeFirstOrNull() ?: ByteArray(blockSize)
        filled = 0
    }

    private fun finishOldest() {
        val write = pending.removeFirst()
        val written = awaitResult(write.answer)
        // a server taking less than asked gets the rest right after, waiting for it
        if (written < write.length) {
            val done = written.toInt()
            file.write(write.bytes, write.offset + done, done, write.length - done)
        }
        spare.addLast(write.bytes)
    }

    override fun flush() {
        send()
        while (pending.isNotEmpty()) finishOldest()
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        flush()
    }
}

/** The result of [answer], with the error of the request itself thrown as it was. */
private fun <T> awaitResult(answer: Future<T>): T = try {
    answer.get()
} catch (e: ExecutionException) {
    when (val cause = e.cause) {
        is IOException -> throw cause
        is RuntimeException -> throw cause
        is Error -> throw cause
        else -> throw IOException(cause)
    }
} catch (e: InterruptedException) {
    Thread.currentThread().interrupt()
    throw InterruptedIOException()
}
