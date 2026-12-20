package br.com.projetocamera.color

/** Small immutable row-major 3x3 matrix (double). */
class Mat3(
    val a00: Double, val a01: Double, val a02: Double,
    val a10: Double, val a11: Double, val a12: Double,
    val a20: Double, val a21: Double, val a22: Double,
) {
    fun r0(v: DoubleArray) = a00 * v[0] + a01 * v[1] + a02 * v[2]
    fun r1(v: DoubleArray) = a10 * v[0] + a11 * v[1] + a12 * v[2]
    fun r2(v: DoubleArray) = a20 * v[0] + a21 * v[1] + a22 * v[2]

    fun times(v: DoubleArray): DoubleArray = doubleArrayOf(r0(v), r1(v), r2(v))

    /** out = M·v, safe when out === v. */
    fun applyInPlace(v: DoubleArray) {
        val x = r0(v); val y = r1(v); val z = r2(v)
        v[0] = x; v[1] = y; v[2] = z
    }

    operator fun times(b: Mat3) = Mat3(
        a00 * b.a00 + a01 * b.a10 + a02 * b.a20, a00 * b.a01 + a01 * b.a11 + a02 * b.a21, a00 * b.a02 + a01 * b.a12 + a02 * b.a22,
        a10 * b.a00 + a11 * b.a10 + a12 * b.a20, a10 * b.a01 + a11 * b.a11 + a12 * b.a21, a10 * b.a02 + a11 * b.a12 + a12 * b.a22,
        a20 * b.a00 + a21 * b.a10 + a22 * b.a20, a20 * b.a01 + a21 * b.a11 + a22 * b.a21, a20 * b.a02 + a21 * b.a12 + a22 * b.a22,
    )

    fun scale(k: Double) = Mat3(a00 * k, a01 * k, a02 * k, a10 * k, a11 * k, a12 * k, a20 * k, a21 * k, a22 * k)

    /** Multiplies column j by s[j] (numpy `P * S`). */
    fun scaleColumns(s: DoubleArray) = Mat3(
        a00 * s[0], a01 * s[1], a02 * s[2],
        a10 * s[0], a11 * s[1], a12 * s[2],
        a20 * s[0], a21 * s[1], a22 * s[2],
    )

    fun row(i: Int): DoubleArray = when (i) {
        0 -> doubleArrayOf(a00, a01, a02)
        1 -> doubleArrayOf(a10, a11, a12)
        else -> doubleArrayOf(a20, a21, a22)
    }

    fun det() = a00 * (a11 * a22 - a12 * a21) - a01 * (a10 * a22 - a12 * a20) + a02 * (a10 * a21 - a11 * a20)

    fun inverse(): Mat3 {
        val d = det()
        require(d != 0.0) { "singular matrix" }
        val i = 1.0 / d
        return Mat3(
            (a11 * a22 - a12 * a21) * i, (a02 * a21 - a01 * a22) * i, (a01 * a12 - a02 * a11) * i,
            (a12 * a20 - a10 * a22) * i, (a00 * a22 - a02 * a20) * i, (a02 * a10 - a00 * a12) * i,
            (a10 * a21 - a11 * a20) * i, (a01 * a20 - a00 * a21) * i, (a00 * a11 - a01 * a10) * i,
        )
    }

    /** Column-major float array for glUniformMatrix3fv(transpose = false). */
    fun toGlColumnMajor(): FloatArray = floatArrayOf(
        a00.toFloat(), a10.toFloat(), a20.toFloat(),
        a01.toFloat(), a11.toFloat(), a21.toFloat(),
        a02.toFloat(), a12.toFloat(), a22.toFloat(),
    )

    fun toList(): List<List<Double>> = listOf(listOf(a00, a01, a02), listOf(a10, a11, a12), listOf(a20, a21, a22))

    companion object {
        val IDENTITY = Mat3(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        fun diag(x: Double, y: Double, z: Double) = Mat3(x, 0.0, 0.0, 0.0, y, 0.0, 0.0, 0.0, z)
        fun fromColumns(c0: DoubleArray, c1: DoubleArray, c2: DoubleArray) =
            Mat3(c0[0], c1[0], c2[0], c0[1], c1[1], c2[1], c0[2], c1[2], c2[2])
        fun fromRows(r: List<List<Double>>) =
            Mat3(r[0][0], r[0][1], r[0][2], r[1][0], r[1][1], r[1][2], r[2][0], r[2][1], r[2][2])
    }
}
