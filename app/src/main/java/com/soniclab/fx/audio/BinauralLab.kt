package com.soniclab.fx.audio

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Offline mono point-source rendering using measured MIT KEMAR HRIRs. */
object BinauralLab {
    private const val RATE = BinauralRenderer.RATE
    private const val MAX_SECONDS = 30
    private data class Stereo(val left: FloatArray, val right: FloatArray)

    private fun wav(context: Context, uri: Uri): Stereo {
        val tmp = File.createTempFile("lab-input", ".wav", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { out ->
                val buf = ByteArray(65536); var total = 0L
                while (true) { val n = input.read(buf); if(n < 0) break; total += n; require(total <= 100_000_000) { "WAV trop volumineux (100 Mo maximum)" }; out.write(buf,0,n) }
            } }
            RandomAccessFile(tmp,"r").use { f ->
                fun tag(): String { val b=ByteArray(4); f.readFully(b); return String(b, Charsets.US_ASCII) }
                fun u16() = java.lang.Short.reverseBytes(f.readShort()).toInt() and 65535
                fun u32() = Integer.reverseBytes(f.readInt()).toLong() and 0xffffffffL
                require(tag()=="RIFF") { "WAV RIFF requis" }; u32(); require(tag()=="WAVE")
                var channels=0; var rate=0; var bits=0; var format=0; var start=0L; var size=0L
                while(f.filePointer+8<=f.length()) {
                    val id=tag(); val len=u32(); val at=f.filePointer; require(at+len<=f.length())
                    if(id=="fmt ") { require(len>=16); format=u16(); channels=u16(); rate=u32().toInt(); u32(); u16(); bits=u16() }
                    if(id=="data") { start=at; size=len }
                    f.seek((at+len+(len and 1)).coerceAtMost(f.length()))
                }
                require(format==1 && bits==16 && channels in 1..2 && rate in 8000..96000 && size>0) { "WAV PCM 16 bits mono/stéréo requis" }
                val frames=min(size/(channels*2),rate.toLong()*MAX_SECONDS).toInt(); require(frames>1)
                f.seek(start)
                fun pcm() = java.lang.Short.reverseBytes(f.readShort()) / 32768f
                val left = FloatArray(frames)
                val right = if (channels == 1) left else FloatArray(frames)
                for (i in 0 until frames) {
                    left[i] = pcm()
                    if (channels == 2) right[i] = pcm()
                }
                fun resample(input: FloatArray): FloatArray {
                    if (rate == RATE) return input
                    return FloatArray((frames.toLong() * RATE / rate).toInt()) { i ->
                        val p = i.toDouble() * rate / RATE
                        val j = p.toInt().coerceAtMost(frames - 1)
                        val frac = (p - j).toFloat()
                        input[j] * (1 - frac) + input[min(j + 1, frames - 1)] * frac
                    }
                }
                val converted = resample(left)
                return Stereo(converted, if (channels == 1) converted else resample(right))
            }
        } finally { tmp.delete() }
    }
    fun render(context: Context, uri: Uri, mode: BinauralMode, interval: Double, depth: Float): File {
        val input = wav(context, uri)
        val output = if (mode == BinauralMode.RHYTHM) {
            BinauralRenderer.rhythm(input.left, input.right, interval, depth)
        } else if (mode == BinauralMode.PAN) {
            BinauralRenderer.pan(input.left, input.right, interval, depth)
        } else {
            val mono = if (input.left === input.right) input.left else
                FloatArray(input.left.size) { (input.left[it] + input.right[it]) * 0.5f }
            val bank = context.assets.open("explorer-kemar.bhrtf").use {
                BinauralRenderer.decode(it.readBytes())
            }
            BinauralRenderer.render(mono, bank, mode, interval)
        }
        var peak = 0f
        for (sample in output) peak = max(peak, abs(sample))
        val scale=min(1f,0.85f/max(peak,0.00001f)); val file=File.createTempFile("binaural-", ".wav",context.cacheDir)
        val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36+output.size*2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(RATE).putInt(RATE*4).putShort(4).putShort(16).put("data".toByteArray()).putInt(output.size*2)
        file.outputStream().buffered().use { out -> out.write(header.array()); val b=ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN); for(s in output){if(b.remaining()<2){out.write(b.array(),0,b.position());b.clear()};b.putShort((s*scale*32767).toInt().coerceIn(-32768,32767).toShort())};out.write(b.array(),0,b.position()) }
        return file
    }
}
