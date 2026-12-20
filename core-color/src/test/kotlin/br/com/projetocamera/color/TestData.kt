package br.com.projetocamera.color

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.sqrt

object TestData {
    val golden: JsonObject by lazy {
        val s = TestData::class.java.getResourceAsStream("/golden/golden.json.gz")!!
        Json.parseToJsonElement(GZIPInputStream(s).bufferedReader().readText()).jsonObject
    }

    fun rows(e: JsonElement): List<DoubleArray> = e.jsonArray.map { r -> r.jsonArray.map { it.jsonPrimitive.double }.toDoubleArray() }
    fun vec(e: JsonElement): DoubleArray = e.jsonArray.map { it.jsonPrimitive.double }.toDoubleArray()
    fun arr(e: JsonElement?): JsonArray = e!!.jsonArray

    fun cube(name: String): Lut3D {
        val s = TestData::class.java.getResourceAsStream("/cubes/$name.gz") ?: error("missing $name")
        return Lut3D.readCube(GZIPInputStream(s).bufferedReader())
    }

    /** ΔE Oklab×100 between two display codes (validar.okde), decoding with [gamma]. */
    fun deltaE(a: DoubleArray, b: DoubleArray, gamma: Double = 2.4): Double {
        val la = ColorMath.lin709ToOklab(DoubleArray(3) { ColorMath.bt1886(a[it], gamma) })
        val lb = ColorMath.lin709ToOklab(DoubleArray(3) { ColorMath.bt1886(b[it], gamma) })
        val d0 = la[0] - lb[0]; val d1 = la[1] - lb[1]; val d2 = la[2] - lb[2]
        return sqrt(d0 * d0 + d1 * d1 + d2 * d2) * 100
    }

    fun percentile(v: List<Double>, p: Double): Double {
        val s = v.sorted()
        val pos = (s.size - 1) * p / 100.0
        val lo = pos.toInt(); val hi = minOf(lo + 1, s.size - 1)
        return s[lo] + (s[hi] - s[lo]) * (pos - lo)
    }

    /** Appends a line to build/parity-report.md (read by CI and copied into docs). */
    fun report(line: String) {
        val f = File(System.getProperty("parity.report") ?: "build/parity-report.md")
        f.parentFile?.mkdirs()
        f.appendText(line + "\n")
    }
}
