package com.handroid.app

import java.io.File
import java.io.InputStream
import java.io.OutputStream

// Bazı telefonların H.265 kodlayıcısı, ara tam kareleri (I) sıradan kare olarak işaretler.
// Oynatıcı ileri sarınca başlayacak kare bulamaz ve görüntü takılır.
// Burada o kareler CRA (rastgele erişim noktası) olarak yeniden yazılır.
object HevcFix {

    // Ham H.265 (Annex B) dosyasını düzeltir. Düzeltilen kare sayısını,
    // akış desteklenmeyen bir yapıdaysa -1 döndürür.
    fun patch(input: File, output: File): Int {
        var sps: Sps? = null
        var pps: Pps? = null
        var count = 0
        var unsupported = false
        input.inputStream().buffered(1 shl 16).use { source ->
            output.outputStream().buffered(1 shl 16).use { sink ->
                readNals(source) { nal ->
                    var out = nal
                    if (nal.size > 2) {
                        val type = (nal[0].toInt() shr 1) and 0x3F
                        when {
                            type == 33 -> sps = parseSps(Bits(unescape(nal)))
                            type == 34 -> pps = parsePps(Bits(unescape(nal)))
                            type <= 1 -> {
                                // Bir karede birden çok dilim varsa dokunma
                                if (nal[2].toInt() and 0x80 == 0) unsupported = true
                                else rewrite(unescape(nal), sps, pps)?.let { out = escape(it); count++ }
                            }
                        }
                    }
                    write(sink, out)
                }
            }
        }
        return if (unsupported) -1 else count
    }

    private class Sps(
        val chroma: Int, val pocBits: Int, val rpsCount: Int,
        val longTerm: Boolean, val temporalMvp: Boolean, val sao: Boolean
    )

    private class Pps(
        val outputFlag: Boolean, val extraBits: Int, val chromaOffsets: Boolean,
        val tilesOrSync: Boolean, val loopAcross: Boolean, val deblockOverride: Boolean,
        val deblockDisabled: Boolean, val headerExtension: Boolean
    )

    // I dilimli sıradan kareyi CRA yapar; uygun değilse null
    private fun rewrite(data: ByteArray, sps: Sps?, pps: Pps?): ByteArray? {
        if (sps == null || pps == null) return null
        val r = Bits(data)
        r.skip(16)
        r.skip(1) // first_slice_segment_in_pic_flag
        val afterFirst = r.pos
        r.ue() // pps id
        r.skip(pps.extraBits)
        if (r.ue() != 2) return null // yalnızca I dilimi
        if (pps.outputFlag) r.skip(1)
        r.skip(sps.pocBits)
        val rpsStart = r.pos
        if (r.flag()) {
            var bits = 0
            while ((1 shl bits) < sps.rpsCount) bits++
            r.skip(bits)
        } else {
            if (sps.rpsCount > 0 && r.flag()) return null
            val negative = r.ue()
            val positive = r.ue()
            repeat(negative + positive) { r.ue(); r.skip(1) }
        }
        val rpsEnd = r.pos
        if (sps.longTerm) return null
        if (sps.temporalMvp) r.skip(1)
        var luma = false
        var colour = false
        if (sps.sao) {
            luma = r.flag()
            if (sps.chroma != 0) colour = r.flag()
        }
        r.ue() // slice_qp_delta
        if (pps.chromaOffsets) { r.ue(); r.ue() }
        var disabled = pps.deblockDisabled
        if (pps.deblockOverride && r.flag()) {
            disabled = r.flag()
            if (!disabled) { r.ue(); r.ue() }
        }
        if (pps.loopAcross && (luma || colour || !disabled)) r.skip(1)
        if (pps.tilesOrSync) {
            val entries = r.ue()
            if (entries > 0) {
                val length = r.ue() + 1
                repeat(entries) { r.skip(length) }
            }
        }
        if (pps.headerExtension) repeat(r.ue()) { r.skip(8) }
        val headerEnd = r.pos
        val dataStart = (headerEnd / 8 + 1) * 8 // byte_alignment()

        val w = BitWriter()
        // NAL başlığı: tür 21 = CRA
        w.put(0)
        for (i in 5 downTo 0) w.put((21 shr i) and 1)
        for (i in 7 until 16) w.put(r.bit(i))
        for (i in 16 until afterFirst) w.put(r.bit(i))
        w.put(0) // no_output_of_prior_pics_flag
        for (i in afterFirst until rpsStart) w.put(r.bit(i))
        // Boş referans listesi: sps_flag=0, [inter=0], negatif=0, pozitif=0
        w.put(0)
        if (sps.rpsCount > 0) w.put(0)
        w.put(1)
        w.put(1)
        for (i in rpsEnd until headerEnd) w.put(r.bit(i))
        w.put(1)
        while (w.length % 8 != 0) w.put(0)
        return w.bytes() + data.copyOfRange(dataStart / 8, data.size)
    }

    private fun parseSps(r: Bits): Sps? {
        r.skip(16)
        r.skip(4)
        val layers = r.read(3)
        r.skip(1)
        r.skip(96) // profile_tier_level genel bölümü
        val profile = BooleanArray(layers)
        val level = BooleanArray(layers)
        for (i in 0 until layers) { profile[i] = r.flag(); level[i] = r.flag() }
        if (layers > 0) r.skip((8 - layers) * 2)
        for (i in 0 until layers) {
            if (profile[i]) r.skip(88)
            if (level[i]) r.skip(8)
        }
        r.ue()
        val chroma = r.ue()
        if (chroma == 3 && r.flag()) return null
        r.ue(); r.ue()
        if (r.flag()) repeat(4) { r.ue() }
        r.ue(); r.ue()
        val pocBits = r.ue() + 4
        val ordering = r.flag()
        for (i in (if (ordering) 0 else layers)..layers) { r.ue(); r.ue(); r.ue() }
        repeat(6) { r.ue() }
        if (r.flag() && r.flag()) skipScalingLists(r)
        r.skip(1) // amp
        val sao = r.flag()
        if (r.flag()) { r.skip(8); r.ue(); r.ue(); r.skip(1) }
        val rpsCount = r.ue()
        var previous = 0
        for (index in 0 until rpsCount) {
            if (index > 0 && r.flag()) {
                r.skip(1)
                r.ue()
                var kept = 0
                for (j in 0..previous) {
                    var use = r.flag()
                    if (!use) use = r.flag()
                    if (use) kept++
                }
                previous = kept
            } else {
                val negative = r.ue()
                val positive = r.ue()
                repeat(negative + positive) { r.ue(); r.skip(1) }
                previous = negative + positive
            }
        }
        val longTerm = r.flag()
        if (longTerm) repeat(r.ue()) { r.skip(pocBits + 1) }
        val temporalMvp = r.flag()
        return Sps(chroma, pocBits, rpsCount, longTerm, temporalMvp, sao)
    }

    private fun skipScalingLists(r: Bits) {
        for (size in 0 until 4) {
            var matrix = 0
            while (matrix < 6) {
                if (!r.flag()) r.ue()
                else {
                    if (size > 1) r.ue()
                    repeat(minOf(64, 1 shl (4 + (size shl 1)))) { r.ue() }
                }
                matrix += if (size == 3) 3 else 1
            }
        }
    }

    private fun parsePps(r: Bits): Pps {
        r.skip(16)
        r.ue(); r.ue()
        r.skip(1) // dependent_slice_segments
        val outputFlag = r.flag()
        val extraBits = r.read(3)
        r.skip(2)
        r.ue(); r.ue(); r.ue()
        r.skip(2)
        if (r.flag()) r.ue()
        r.ue(); r.ue()
        val chromaOffsets = r.flag()
        r.skip(3)
        val tiles = r.flag()
        val sync = r.flag()
        if (tiles) {
            val columns = r.ue()
            val rows = r.ue()
            if (!r.flag()) repeat(columns + rows) { r.ue() }
            r.skip(1)
        }
        val loopAcross = r.flag()
        var override = false
        var disabled = false
        if (r.flag()) {
            override = r.flag()
            disabled = r.flag()
            if (!disabled) { r.ue(); r.ue() }
        }
        if (r.flag()) skipScalingLists(r)
        r.skip(1)
        r.ue()
        val extension = r.flag()
        return Pps(outputFlag, extraBits, chromaOffsets, tiles || sync, loopAcross, override, disabled, extension)
    }

    private class Bits(private val data: ByteArray) {
        var pos = 0
        fun bit(i: Int) = (data[i / 8].toInt() shr (7 - i % 8)) and 1
        fun read(n: Int): Int {
            var v = 0
            repeat(n) { v = (v shl 1) or bit(pos++) }
            return v
        }
        fun flag() = read(1) == 1
        fun skip(n: Int) { pos += n }
        // Exp-Golomb; işaretli değerlerde de aynı sayıda bit okunur
        fun ue(): Int {
            var zeros = 0
            while (bit(pos++) == 0) zeros++
            return (1 shl zeros) - 1 + read(zeros)
        }
    }

    private class BitWriter {
        private val out = java.io.ByteArrayOutputStream()
        private var current = 0
        var length = 0
            private set
        fun put(bit: Int) {
            current = (current shl 1) or bit
            if (++length % 8 == 0) { out.write(current); current = 0 }
        }
        fun bytes(): ByteArray = out.toByteArray()
    }

    private fun unescape(nal: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(nal.size)
        var zeros = 0
        for (b in nal) {
            if (zeros >= 2 && b.toInt() == 3) { zeros = 0; continue }
            zeros = if (b.toInt() == 0) zeros + 1 else 0
            out.write(b.toInt())
        }
        return out.toByteArray()
    }

    private fun escape(data: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(data.size + 16)
        var zeros = 0
        for (b in data) {
            val v = b.toInt() and 0xFF
            if (zeros >= 2 && v <= 3) { out.write(3); zeros = 0 }
            zeros = if (v == 0) zeros + 1 else 0
            out.write(v)
        }
        return out.toByteArray()
    }

    private fun write(sink: OutputStream, nal: ByteArray) {
        sink.write(byteArrayOf(0, 0, 0, 1))
        sink.write(nal)
    }

    // 00 00 01 başlangıç kodlarına göre NAL birimlerini tek tek verir
    private fun readNals(source: InputStream, onNal: (ByteArray) -> Unit) {
        val current = java.io.ByteArrayOutputStream(1 shl 16)
        var zeros = 0
        var started = false
        fun flush() {
            if (started && current.size() > 0) onNal(current.toByteArray())
            current.reset()
        }
        while (true) {
            val v = source.read()
            if (v < 0) break
            if (v == 0) {
                zeros++
            } else if (v == 1 && zeros >= 2) {
                flush()
                started = true
                zeros = 0
            } else {
                repeat(zeros) { current.write(0) }
                zeros = 0
                current.write(v)
            }
        }
        flush()
    }
}
