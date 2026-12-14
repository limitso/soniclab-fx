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
    private const val RATE = 44100
    private const val MAX_SECONDS = 30
    private data class Hrir(val x: Double, val y: Double, val z: Double, val l: FloatArray, val r: FloatArray)
    private fun load(context: Context): List<Hrir> {
        val b = ByteBuffer.wrap(context.assets.open("kemar.bin").use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)
        val n = b.int; val taps = b.int
        require(n == 710 && taps == 512)
        val coords = Array(n) { doubleArrayOf(b.float.toDouble()*PI/180, b.float.toDouble()*PI/180) }
        return List(n) { i ->
            val (a,e) = coords[i]
            Hrir(cos(e)*cos(a), cos(e)*sin(a), sin(e), FloatArray(taps){b.float}, FloatArray(taps){b.float})
        }
    }
    private fun wav(context: Context, uri: Uri): FloatArray {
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
                f.seek(start); val mono=FloatArray(frames){ var s=0; repeat(channels){s+=java.lang.Short.reverseBytes(f.readShort()).toInt()}; s/(32768f*channels) }
                return FloatArray((frames.toLong()*RATE/rate).toInt()) { i -> val p=i.toDouble()*rate/RATE; val j=p.toInt().coerceAtMost(frames-1); val frac=(p-j).toFloat(); mono[j]*(1-frac)+mono[min(j+1,frames-1)]*frac }
            }
        } finally { tmp.delete() }
    }
    fun render(context: Context, uri: Uri, mode: Int, progress: (Int)->Unit): File {
        val input=wav(context,uri); val bank=load(context); val taps=512; val block=512
        val output=FloatArray((input.size+taps-1)*2)
        var previous=bank.first(); var peak=0f
        for (base in 0 until output.size/2 step block) {
            if(Thread.currentThread().isInterrupted) throw InterruptedException()
            val t=base.toDouble()/RATE
            val az=if(mode==0) 0.0 else 2*PI*t/12
            val el=when(mode){0-> PI/180*(25+60*sin(2*PI*t/8)); 2-> PI/180*(25+60*sin(2*PI*t/9)); else->0.0}
            val x=cos(el)*cos(az); val y=cos(el)*sin(az); val z=sin(el)
            val target=bank.maxByOrNull{it.x*x+it.y*y+it.z*z}!!
            if(base==0) previous=target
            val distance=if(mode==2) (1.0/(1.5+0.5*sin(2*PI*t/7))).toFloat() else 1f
            for (i in base until min(base+block,output.size/2)) {
                val mix=(i-base).toFloat()/block; var l=0f; var r=0f
                for(k in max(0,i-input.size+1)..min(taps-1,i)) {
                    val s=input[i-k]; l+=s*(previous.l[k]+mix*(target.l[k]-previous.l[k])); r+=s*(previous.r[k]+mix*(target.r[k]-previous.r[k]))
                }
                output[2*i]=l*distance; output[2*i+1]=r*distance; peak=max(peak,max(abs(l*distance),abs(r*distance)))
            }
            previous=target
            if(base%(block*32)==0) progress((base.toLong()*100/(output.size/2)).toInt())
        }
        val scale=min(1f,0.85f/max(peak,0.00001f)); val file=File.createTempFile("binaural-", ".wav",context.cacheDir)
        val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36+output.size*2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(RATE).putInt(RATE*4).putShort(4).putShort(16).put("data".toByteArray()).putInt(output.size*2)
        file.outputStream().buffered().use { out -> out.write(header.array()); val b=ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN); for(s in output){if(b.remaining()<2){out.write(b.array(),0,b.position());b.clear()};b.putShort((s*scale*32767).toInt().coerceIn(-32768,32767).toShort())};out.write(b.array(),0,b.position()) }
        progress(100); return file
    }
}
