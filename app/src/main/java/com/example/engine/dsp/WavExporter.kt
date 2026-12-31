package com.example.engine.dsp

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Exports locally synthesized 16-bit PCM mono speech into standard RIFF/WAVE files
 * inside app cache storage and exposes a zero-permission FileProvider URI.
 */
object WavExporter {

    fun encodeWavBytes(samples: ShortArray, sampleRate: Int): ByteArray {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataSize = samples.size * 2
        val totalSize = 36 + dataSize

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // AudioFormat PCM = 1
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort()) // BlockAlign
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        val pcmBytes = ByteArray(dataSize)
        ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples)

        val out = ByteArrayOutputStream(44 + dataSize)
        out.write(header)
        out.write(pcmBytes)
        return out.toByteArray()
    }

    fun exportToCacheUri(
        context: Context,
        samples: ShortArray,
        sampleRate: Int,
        fileNamePrefix: String = "avaz_persian"
    ): Uri {
        val audioDir = File(context.cacheDir, "audio").apply { mkdirs() }
        val file = File(audioDir, "${fileNamePrefix}_${System.currentTimeMillis()}.wav")
        val bytes = encodeWavBytes(samples, sampleRate)
        FileOutputStream(file).use { it.write(bytes) }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }
}
