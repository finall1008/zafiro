package com.niki914.zafiro.acp

import android.content.Context
import android.util.Base64
import com.niki914.logging.Logger
import com.niki914.zafiro.api.util.runCatchingCancellable
import com.niki914.zafiro.settings.model.RuntimeSkillMetadata
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.KeyStore
import java.util.zip.GZIPInputStream
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal object AcpKernelSupport {
    private const val LOG_TAG = "niki914_zafiro_AcpKernelSupport"
    private const val TAR_BLOCK_SIZE = 512

    fun extractLargestElfFromTarGz(
        archiveFile: File,
        destFile: File,
        minElfBytes: Long,
    ) {
        var bestSize = 0L
        val header = ByteArray(TAR_BLOCK_SIZE)
        val buffer = ByteArray(64 * 1024)
        GZIPInputStream(BufferedInputStream(FileInputStream(archiveFile), 64 * 1024), 64 * 1024).use { gis ->
            while (readExact(gis, header, TAR_BLOCK_SIZE)) {
                if (header.all { it == 0.toByte() }) break
                val typeFlag = header[156].toInt().toChar()
                val size = parseTarSize(header, 124, 12)
                val pad = (TAR_BLOCK_SIZE.toLong() - (size % TAR_BLOCK_SIZE.toLong())) % TAR_BLOCK_SIZE.toLong()
                val isRegular = typeFlag == '0' || typeFlag == '\u0000'

                if (isRegular && size >= 4L && size > bestSize) {
                    val magic = ByteArray(4)
                    if (!readExact(gis, magic, 4)) error("Truncated archive entry")
                    val isElf = magic[0] == 0x7F.toByte() &&
                        magic[1] == 'E'.code.toByte() &&
                        magic[2] == 'L'.code.toByte() &&
                        magic[3] == 'F'.code.toByte()
                    if (isElf) {
                        FileOutputStream(destFile).use { out ->
                            out.write(magic)
                            var remaining = size - 4L
                            while (remaining > 0L) {
                                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                                val n = gis.read(buffer, 0, toRead)
                                if (n <= 0) error("Truncated ELF payload")
                                out.write(buffer, 0, n)
                                remaining -= n
                            }
                        }
                        bestSize = size
                    } else {
                        skipExact(gis, size - 4L)
                    }
                    if (pad > 0L) skipExact(gis, pad)
                } else {
                    if (size > 0L) skipExact(gis, size)
                    if (pad > 0L) skipExact(gis, pad)
                }
            }
        }
        if (bestSize < minElfBytes || !destFile.isFile) {
            error("No valid ARM64 ELF binary found in archive")
        }
    }

    fun parseTarSize(header: ByteArray, offset: Int, length: Int): Long {
        val first = header[offset].toInt() and 0xFF
        if ((first and 0x80) != 0) {
            var value = 0L
            for (i in 1 until length) {
                value = (value shl 8) or (header[offset + i].toLong() and 0xFFL)
            }
            return value
        }
        val sb = StringBuilder()
        for (i in 0 until length) {
            val b = header[offset + i].toInt() and 0xFF
            if (b == 0 || b == ' '.code) {
                if (sb.isNotEmpty()) break
                continue
            }
            sb.append(b.toChar())
        }
        return sb.toString().toLongOrNull(8) ?: 0L
    }

    fun buildSystemCaBundlePem(): String {
        val sb = StringBuilder()
        runCatchingCancellable {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(null as KeyStore?)
            val certs = factory.trustManagers
                .filterIsInstance<X509TrustManager>()
                .flatMap { it.acceptedIssuers.toList() }
                .distinctBy { it.encoded.contentHashCode() }
            certs.forEach { cert ->
                val b64 = Base64.encodeToString(cert.encoded, Base64.DEFAULT).trim()
                sb.append("-----BEGIN CERTIFICATE-----\n")
                sb.append(b64)
                sb.append("\n-----END CERTIFICATE-----\n")
            }
        }.onFailure { error ->
            Logger.w(LOG_TAG, "failed to export system TrustManager certs: ${error.message}")
        }
        return sb.toString()
    }

    fun buildAgentsGuideText(
        context: Context,
        customPrompt: String,
        memories: List<String>,
        enabledSkills: List<RuntimeSkillMetadata>,
        exposedToolNames: List<String>,
    ): String = buildString {
        appendLine("# Zafiro Android Runtime")
        appendLine()
        appendLine("You are running inside Zafiro on an Android ARM64 device via Antigravity ACP.")
        appendLine("Scratch workspace directory (freely writable): ${AcpKernelManager.workspaceDir(context).absolutePath}")
        appendLine("The workspace directory is a scratch folder on an Android phone; do NOT scan workspace files to discover capabilities.")
        appendLine()
        appendLine("## Zafiro MCP Tools (Primary Android Interface)")
        appendLine("Use the `zafiro` MCP server tools for all Android device operations instead of desktop shell commands:")
        if (exposedToolNames.isNotEmpty()) {
            appendLine("- Exposed tools: ${exposedToolNames.sorted().joinToString(", ")}")
        }
        appendLine("- For ANY screen, UI, or app automation task, MUST call `load_skill` with `id: \"phone-use\"` first and follow it strictly.")
        appendLine("- Prefer virtual display (`screens` -> `open` `virtual_display`) so tasks run in the background without interrupting the foreground.")
        appendLine("- Pass a concise `ui_intent` (2-6 words in the user's language) when invoking Zafiro tools that accept it.")
        appendLine("- Never confirm payments, transfers, sensitive permission grants, or destructive actions without asking the user first.")
        if (enabledSkills.isNotEmpty()) {
            appendLine()
            appendLine("## Available Zafiro Skills")
            appendLine("Load relevant skills via `load_skill` before executing specialized workflows:")
            enabledSkills.sortedBy { it.id }.forEach { skill ->
                val desc = skill.description.trim()
                if (desc.isNotBlank()) {
                    appendLine("- `${skill.id}` (${skill.name}): $desc")
                } else {
                    appendLine("- `${skill.id}` (${skill.name})")
                }
            }
        }
        val trimmedPrompt = customPrompt.trim()
        if (trimmedPrompt.isNotBlank()) {
            appendLine()
            appendLine("## User Instructions")
            appendLine(trimmedPrompt)
        }
        val cleanMemories = memories.map(String::trim).filter(String::isNotBlank)
        if (cleanMemories.isNotEmpty()) {
            appendLine()
            appendLine("## User Memory")
            cleanMemories.forEach { entry ->
                appendLine("- $entry")
            }
        }
    }

    private fun readExact(input: InputStream, buffer: ByteArray, count: Int): Boolean {
        var offset = 0
        while (offset < count) {
            val n = input.read(buffer, offset, count - offset)
            if (n < 0) return false
            offset += n
        }
        return true
    }

    private fun skipExact(input: InputStream, count: Long) {
        var remaining = count
        val scratch = ByteArray(16 * 1024)
        while (remaining > 0L) {
            val toRead = minOf(scratch.size.toLong(), remaining).toInt()
            val n = input.read(scratch, 0, toRead)
            if (n < 0) break
            remaining -= n
        }
    }
}
