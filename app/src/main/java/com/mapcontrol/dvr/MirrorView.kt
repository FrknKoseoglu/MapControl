package com.mapcontrol.dvr

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Sinyal kamerası "Ayna görünümü": yan kameranın balık gözü karesinden, dış dikiz aynasının gördüğü açıyı düz (iğne
 * deliği) bir görüntü olarak çıkarır. 360 kuş bakışındaki hilenin aynısı: ekrandaki her piksel için sanal bir düz
 * kameradan ışın çıkar, [yawDeg] kadar araç arkasına, [pitchDeg] kadar yukarı (ufka) döndürülür, balık gözü modeliyle
 * ham kareye geri yansıtılır ve gerçek ayna gibi sağ-sol çevrilir. Çizim [CameraGlEngine] shader'ında (uMirror).
 *
 * Her tarafın kendi ayarı var ([defaultFor]); sol kamerada arka görüntünün solunda, sağ kamerada sağında kaldığı
 * için yaw yönü tarafa göre çevrilir ([pack]).
 *
 *  - [yawDeg]: arkaya dönüş (derece). 0 = kamera ekseni (dışarı-aşağı), büyüdükçe araç arkasına bakar.
 *  - [pitchDeg]: yukarı bakış (derece). Kameralar 360 için yere eğik; büyüdükçe ufka kalkar.
 *  - [rollDeg]: yatay düzeltme (derece), ufuk çizgisi eğikse.
 *  - [fovDeg]: yatay görüş açısı (derece). Küçüldükçe yakınlaşır (görüntü yumuşar).
 */
data class MirrorView(
    val yawDeg: Int = YAW_DEFAULT,
    val pitchDeg: Int = PITCH_DEFAULT,
    val rollDeg: Int = ROLL_DEFAULT,
    val fovDeg: Int = FOV_DEFAULT,
) {

    /**
     * Shader'a giden değerler ([PACK_SIZE]): 0..8 döndürme matrisi (sütun sıralı, glUniformMatrix3fv), 9 tan(yarım
     * yatay açı), 10..11 balık gözü merkezi (uv), 12..13 balık gözü yarıçapı (uv, x ve y), 14 lens yarı açısı (rad),
     * 15 sağ-sol çevirme (1 açık). [side] sol ise yaw ters çevrilir (arka görüntünün solunda).
     */
    fun pack(side: TurnSide): FloatArray {
        val yaw = yawDeg.coerceIn(YAW_MIN, YAW_MAX).let { if (side == TurnSide.LEFT) -it else it }
        return packFor(yaw.toDouble(), pitchDeg.coerceIn(PITCH_MIN, PITCH_MAX).toDouble(),
            rollDeg.coerceIn(ROLL_MIN, ROLL_MAX).toDouble(), fovDeg.coerceIn(FOV_MIN, FOV_MAX))
    }

    companion object {
        const val PACK_SIZE = 16

        // Lens (1280x800 kare): araçta kayıtlı 4'lü videodan ölçüldü (2026-12-15). Görüntü dairesi kare yüksekliğinden
        // büyük (üst-alt kırpık); merkez hafif yukarıda. Üretici kalibrasyonu Android tarafında yok (QNX'te).
        const val FRAME_W = 1280f
        const val FRAME_H = 800f
        const val CENTER_X = 645f
        const val CENTER_Y = 390f
        const val RADIUS = 620f
        /** Daire kenarındaki ışın açısı (rad), eşit uzaklık (equidistant) modeli; ~190° lens. */
        const val THETA_MAX = 1.66f

        /**
         * Taraf başına varsayılan: araçtaki kayıt videosunda ayar sayfasıyla elle ayarlandı (2026-12-15). Sol ve sağ
         * kamera simetrik takılı değil, bu yüzden değerler farklı.
         */
        val LEFT_DEFAULT = MirrorView(yawDeg = 32, pitchDeg = 30, rollDeg = -9, fovDeg = 98)
        val RIGHT_DEFAULT = MirrorView(yawDeg = 48, pitchDeg = 37, rollDeg = 18, fovDeg = 65)

        fun defaultFor(side: TurnSide): MirrorView = if (side == TurnSide.LEFT) LEFT_DEFAULT else RIGHT_DEFAULT

        const val YAW_DEFAULT = 55
        const val YAW_MIN = 0
        const val YAW_MAX = 90
        const val PITCH_DEFAULT = 30
        const val PITCH_MIN = 0
        const val PITCH_MAX = 60
        const val ROLL_DEFAULT = -8
        const val ROLL_MIN = -20
        const val ROLL_MAX = 20
        const val FOV_DEFAULT = 70
        const val FOV_MIN = 40
        const val FOV_MAX = 110

        /**
         * Sanal kameradan balık gözü kamerasına döndürme (kamera ekseni: x sağ, y aşağı, z ileri). Önce yaw (y ekseni),
         * sonra pitch (x ekseni; + yukarı), en son roll (z ekseni). Satır sıralı 3x3.
         */
        fun rotation(yawDeg: Double, pitchDeg: Double, rollDeg: Double): Array<DoubleArray> {
            val y = yawDeg * PI / 180
            val p = pitchDeg * PI / 180
            val r = rollDeg * PI / 180
            val ry = arrayOf(doubleArrayOf(cos(y), 0.0, sin(y)), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(-sin(y), 0.0, cos(y)))
            val rx = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, cos(p), -sin(p)), doubleArrayOf(0.0, sin(p), cos(p)))
            val rz = arrayOf(doubleArrayOf(cos(r), -sin(r), 0.0), doubleArrayOf(sin(r), cos(r), 0.0), doubleArrayOf(0.0, 0.0, 1.0))
            return mul(rz, mul(rx, ry))
        }

        /** Verilen açılarla shader değer paketi (sağ-sol çevirme açık); bkz. [pack]. */
        fun packFor(yawDeg: Double, pitchDeg: Double, rollDeg: Double, fovDeg: Int): FloatArray {
            val m = rotation(yawDeg, pitchDeg, rollDeg)
            val out = FloatArray(PACK_SIZE)
            // Sütun sıralı: out[c*3 + r] = m[r][c]
            for (c in 0 until 3) for (r in 0 until 3) out[c * 3 + r] = m[r][c].toFloat()
            out[9] = tan(Math.toRadians(fovDeg / 2.0)).toFloat()
            out[10] = CENTER_X / FRAME_W
            out[11] = CENTER_Y / FRAME_H
            out[12] = RADIUS / FRAME_W
            out[13] = RADIUS / FRAME_H
            out[14] = THETA_MAX
            out[15] = 1f
            return out
        }

        private fun mul(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> =
            Array(3) { i -> DoubleArray(3) { j -> (0 until 3).sumOf { k -> a[i][k] * b[k][j] } } }

        /**
         * Shader'daki eşlemenin JVM kopyası (test için): çıkış uv'si ([u], [v] 0..1, sol üst orijin, [aspect] = en/boy)
         * için ham karedeki uv; lens dışına düşerse null.
         */
        fun sourceUv(pack: FloatArray, u: Float, v: Float, aspect: Float): Pair<Float, Float>? {
            var px = u * 2f - 1f
            val py = v * 2f - 1f
            if (pack[15] > 0.5f) px = -px
            val tx = pack[9]
            val ty = tx / aspect
            val vx = px * tx; val vy = py * ty; val vz = 1f
            // sütun sıralı matris * vektör
            var dx = pack[0] * vx + pack[3] * vy + pack[6] * vz
            var dy = pack[1] * vx + pack[4] * vy + pack[7] * vz
            var dz = pack[2] * vx + pack[5] * vy + pack[8] * vz
            val n = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
            dx /= n; dy /= n; dz /= n
            val th = kotlin.math.acos(dz.coerceIn(-1f, 1f))
            if (th > pack[14]) return null
            val rr = th / pack[14]
            val l = kotlin.math.sqrt(dx * dx + dy * dy)
            val cx = if (l > 1e-5f) dx / l else 0f
            val cy = if (l > 1e-5f) dy / l else 0f
            return Pair(pack[10] + cx * rr * pack[12], pack[11] + cy * rr * pack[13])
        }
    }
}

/**
 * Sinyalde göstergenin altında açılan arka kamera penceresi: arka balık gözünden düz, aynalanmış (iç dikiz aynası
 * gibi) geniş bir şerit. Kamera yere eğik olduğu için [pitchDeg] kadar ufka kaldırılır; geniş en/boy ([ASPECT]) ve
 * yukarı bakış plakanın göründüğü alt kenarı kadrajın dışında bırakır.
 *  - [pitchDeg]: yukarı bakış (derece).
 *  - [fovDeg]: yatay görüş açısı (derece).
 *  - [sizePct]: pencere genişliği, gösterge genişliğinin yüzdesi.
 *  - [bottomPct]: alt kenardan uzaklık, gösterge yüksekliğinin yüzdesi.
 */
data class RearView(
    val pitchDeg: Int = PITCH_DEFAULT,
    val fovDeg: Int = FOV_DEFAULT,
    val sizePct: Int = SIZE_DEFAULT,
    val bottomPct: Int = BOTTOM_DEFAULT,
) {
    /** Shader değerleri ([MirrorView.pack] ile aynı düzen). */
    fun pack(): FloatArray = MirrorView.packFor(
        0.0, pitchDeg.coerceIn(PITCH_MIN, PITCH_MAX).toDouble(), 0.0, fovDeg.coerceIn(FOV_MIN, FOV_MAX),
    )

    /** [screenW]x[screenH] göstergede pencerenin yeri: altta ortada. */
    fun rect(screenW: Int, screenH: Int): TurnCamLayout.Rect {
        val w = (screenW * sizePct.coerceIn(SIZE_MIN, SIZE_MAX) / 100f).toInt().coerceAtLeast(1)
        val h = (w / ASPECT).toInt().coerceAtLeast(1).coerceAtMost(screenH)
        val x = (screenW - w) / 2
        val y = (screenH - h - screenH * bottomPct.coerceIn(0, BOTTOM_MAX) / 100f).toInt().coerceAtLeast(0)
        return TurnCamLayout.Rect(x, y, w, h)
    }

    companion object {
        /** Pencere en/boy oranı (geniş şerit: plaka ve tampon kadraja girmez). */
        const val ASPECT = 2.4f
        const val PITCH_DEFAULT = 25
        const val PITCH_MIN = 0
        const val PITCH_MAX = 60
        const val FOV_DEFAULT = 117
        const val FOV_MIN = 60
        const val FOV_MAX = 130
        const val SIZE_DEFAULT = 27
        const val SIZE_MIN = 18
        const val SIZE_MAX = 50
        const val BOTTOM_DEFAULT = 2
        const val BOTTOM_MAX = 30
    }
}
