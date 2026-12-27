// WHY: 保护：官方 tar.gz 压缩包中最大 ELF 提取与 tar 八进制/GNU base-256 尺寸解析，避免内核热更新解压出错误文件。
package com.niki914.zafiro.acp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPOutputStream

class AcpKernelSupportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun extractLargestElfFromTarGz_picksLargestElfAndIgnoresNonElf() {
        val smallElf = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 1, 2)
        val largeNonElf = ByteArray(1024) { 0x41 }
        val targetElf = ByteArray(256) { idx ->
            when (idx) {
                0 -> 0x7F
                1 -> 'E'.code.toByte()
                2 -> 'L'.code.toByte()
                3 -> 'F'.code.toByte()
                else -> (idx and 0xFF).toByte()
            }
        }
        val archive = writeTarGz(
            tempFolder.newFile("kernel.tar.gz"),
            listOf(
                "small-bin" to smallElf,
                "readme.txt" to largeNonElf,
                "bin/agy" to targetElf,
            ),
        )
        val output = File(tempFolder.root, "agy-bin")

        AcpKernelSupport.extractLargestElfFromTarGz(archive, output, minElfBytes = 64L)

        assertArrayEquals(targetElf, output.readBytes())
    }

    @Test
    fun parseTarSize_handlesOctalAndGnuBase256() {
        val octalHeader = ByteArray(512)
        "00000012345\u0000".toByteArray().copyInto(octalHeader, 124)
        assertEquals(0x14E5L, AcpKernelSupport.parseTarSize(octalHeader, 124, 12))

        val base256Header = ByteArray(512)
        base256Header[124] = 0x80.toByte()
        base256Header[134] = 0x01
        base256Header[135] = 0x00
        assertEquals(256L, AcpKernelSupport.parseTarSize(base256Header, 124, 12))
    }

    private fun writeTarGz(dest: File, entries: List<Pair<String, ByteArray>>): File {
        val tarBytes = ByteArrayOutputStream()
        entries.forEach { (name, payload) ->
            val header = ByteArray(512)
            name.toByteArray().copyInto(header, 0)
            String.format("%011o\u0000", payload.size).toByteArray().copyInto(header, 124)
            header[156] = '0'.code.toByte()
            tarBytes.write(header)
            tarBytes.write(payload)
            val pad = (512 - (payload.size % 512)) % 512
            if (pad > 0) tarBytes.write(ByteArray(pad))
        }
        tarBytes.write(ByteArray(1024))
        GZIPOutputStream(FileOutputStream(dest)).use { it.write(tarBytes.toByteArray()) }
        return dest
    }
}
