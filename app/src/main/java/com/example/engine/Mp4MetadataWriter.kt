package com.example.engine

import com.example.model.VideoMetadataEdit
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * Spec-compliant ISO BMFF / MP4 metadata writer that embeds standard iTunes/QuickTime
 * metadata atoms (moov -> udta -> meta -> ilst: ©nam, ©ART, ©alb, ©day, ©cmt, ©too)
 * into Media3-muxed MP4 files without shifting mdat chunk offsets.
 */
object Mp4MetadataWriter {

    private val ATOM_TITLE = byteArrayOf(0xA9.toByte(), 'n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte())
    private val ATOM_ARTIST = byteArrayOf(0xA9.toByte(), 'A'.code.toByte(), 'R'.code.toByte(), 'T'.code.toByte())
    private val ATOM_ALBUM = byteArrayOf(0xA9.toByte(), 'a'.code.toByte(), 'l'.code.toByte(), 'b'.code.toByte())
    private val ATOM_YEAR = byteArrayOf(0xA9.toByte(), 'd'.code.toByte(), 'a'.code.toByte(), 'y'.code.toByte())
    private val ATOM_COMMENT = byteArrayOf(0xA9.toByte(), 'c'.code.toByte(), 'm'.code.toByte(), 't'.code.toByte())
    private val ATOM_TOOL = byteArrayOf(0xA9.toByte(), 't'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte())

    /**
     * Safely embeds user-edited metadata into [mp4File] if [metadata] contains any non-blank fields.
     * Only appends inside `moov` when `moov` is the trailing top-level box (standard for MediaMuxer/Media3),
     * guaranteeing zero chunk-offset corruption.
     */
    fun writeMetadata(mp4File: File, metadata: VideoMetadataEdit): Boolean {
        if (!metadata.hasAnyMetadata || !mp4File.exists() || mp4File.length() < 16L) {
            return false
        }

        val udtaAtom = buildUdtaAtom(metadata) ?: return false

        return runCatching {
            RandomAccessFile(mp4File, "rw").use { raf ->
                val fileLen = raf.length()
                var offset = 0L
                var moovOffset = -1L
                var moovSize = -1L

                val header = ByteArray(8)
                while (offset + 8L <= fileLen) {
                    raf.seek(offset)
                    val read = raf.read(header)
                    if (read < 8) break

                    val size32 = ByteBuffer.wrap(header, 0, 4).int.toLong() and 0xFFFFFFFFL
                    val type = String(header, 4, 4, StandardCharsets.US_ASCII)
                    val boxSize = when {
                        size32 == 0L -> fileLen - offset
                        size32 == 1L -> {
                            if (offset + 16L > fileLen) break
                            val ext = ByteArray(8)
                            raf.readFully(ext)
                            ByteBuffer.wrap(ext).long
                        }
                        size32 < 8L -> break
                        else -> size32
                    }
                    if (boxSize <= 0L || offset + boxSize > fileLen) break

                    if (type == "moov" && size32 >= 8L && size32 != 1L) {
                        moovOffset = offset
                        moovSize = boxSize
                    }
                    offset += boxSize
                }

                // Only append when moov is the final top-level atom so mdat offsets stay 100% valid
                if (moovOffset < 0L || moovOffset + moovSize != fileLen) {
                    return@use false
                }

                val newMoovSize = moovSize + udtaAtom.size.toLong()
                if (newMoovSize > Int.MAX_VALUE.toLong()) {
                    return@use false
                }

                // Append udta atom at end of moov and update moov's 4-byte size header
                raf.seek(fileLen)
                raf.write(udtaAtom)
                raf.seek(moovOffset)
                raf.write(intToBytes(newMoovSize.toInt()))
                true
            }
        }.getOrDefault(false)
    }

    internal fun buildUdtaAtom(metadata: VideoMetadataEdit): ByteArray? {
        val itemsStream = ByteArrayOutputStream()

        fun addTag(atomType: ByteArray, value: String) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) return
            val utf8 = trimmed.toByteArray(StandardCharsets.UTF_8)
            // data atom: size(4) + 'data'(4) + typeIndicator(4 = 1 UTF-8) + locale(4 = 0) + payload
            val dataSize = 16 + utf8.size
            val itemSize = 8 + dataSize

            itemsStream.write(intToBytes(itemSize))
            itemsStream.write(atomType)
            itemsStream.write(intToBytes(dataSize))
            itemsStream.write("data".toByteArray(StandardCharsets.US_ASCII))
            itemsStream.write(intToBytes(1)) // UTF-8 string type
            itemsStream.write(intToBytes(0)) // Default locale
            itemsStream.write(utf8)
        }

        addTag(ATOM_TITLE, metadata.title)
        addTag(ATOM_ARTIST, metadata.artist)
        addTag(ATOM_ALBUM, metadata.album)
        addTag(ATOM_YEAR, metadata.year)
        addTag(ATOM_COMMENT, metadata.comment)
        addTag(ATOM_TOOL, "4K Ultra Enhance")

        val ilstBody = itemsStream.toByteArray()
        if (ilstBody.isEmpty()) return null

        val ilstAtom = wrapBox("ilst", ilstBody)
        val hdlrAtom = buildMdirHandlerAtom()

        // FullBox meta: size(4) + 'meta'(4) + version/flags(4 = 0) + hdlr + ilst
        val metaBody = ByteArrayOutputStream().apply {
            write(intToBytes(0)) // version 0, flags 0
            write(hdlrAtom)
            write(ilstAtom)
        }.toByteArray()
        val metaAtom = wrapBox("meta", metaBody)
        return wrapBox("udta", metaAtom)
    }

    private fun buildMdirHandlerAtom(): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write(intToBytes(0)) // version + flags
            write(intToBytes(0)) // pre_defined
            write("mdir".toByteArray(StandardCharsets.US_ASCII))
            write("appl".toByteArray(StandardCharsets.US_ASCII))
            write(intToBytes(0)) // reserved
            write(intToBytes(0)) // reserved
            write(0) // empty name null terminator
        }.toByteArray()
        return wrapBox("hdlr", body)
    }

    private fun wrapBox(type: String, payload: ByteArray): ByteArray {
        val totalSize = 8 + payload.size
        return ByteArrayOutputStream(totalSize).apply {
            write(intToBytes(totalSize))
            write(type.toByteArray(StandardCharsets.US_ASCII))
            write(payload)
        }.toByteArray()
    }

    private fun intToBytes(value: Int): ByteArray = ByteBuffer.allocate(4).putInt(value).array()
}
