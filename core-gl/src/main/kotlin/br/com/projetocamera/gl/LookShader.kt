package br.com.projetocamera.gl

/**
 * GLSL ES 3.0 for the look pipeline. Mirrors core-color exactly:
 * source code -> (input curve) scene linear BT.2020 × exposure -> Samsung Log code ->
 * tetrahedral 3D LUT (look) mixed with the Base 0 LUT by intensity -> display code.
 * Monitoring (false color, zebra, peaking) is computed from the SOURCE signal, i.e. the curve
 * that is actually recorded, never from the look.
 */
object LookShader {

    enum class Source { OES, OES_Y2Y, TEXTURE_2D }

    const val VERTEX = """#version 300 es
in vec4 aPos;
in vec2 aTex;
uniform mat4 uTexMatrix;
uniform mat4 uMvp;
out vec2 vTex;
void main() {
    gl_Position = uMvp * aPos;
    vTex = (uTexMatrix * vec4(aTex, 0.0, 1.0)).xy;
}
"""

    fun fragment(source: Source): String {
        val header = when (source) {
            Source.OES -> "#extension GL_OES_EGL_image_external_essl3 : require\n"
            Source.OES_Y2Y -> "#extension GL_OES_EGL_image_external_essl3 : require\n#extension GL_EXT_YUV_target : require\n"
            Source.TEXTURE_2D -> ""
        }
        val sampler = when (source) {
            Source.OES -> "uniform samplerExternalOES uTex;"
            Source.OES_Y2Y -> "uniform __samplerExternal2DY2YEXT uTex;"
            Source.TEXTURE_2D -> "uniform highp sampler2D uTex;"
        }
        val fetch = if (source == Source.OES_Y2Y) {
            """vec3 srcAt(vec2 uv) {
    vec3 yuv = texture(uTex, uv).xyz * uYuvScale;
    return uYuv2Rgb * (yuv - uYuvOffset);
}"""
        } else {
            "vec3 srcAt(vec2 uv) { return texture(uTex, uv).rgb; }"
        }
        return "#version 300 es\n" + header + BODY_HEAD + sampler + "\n" + fetch + "\n" + BODY
    }

    private const val BODY_HEAD = """precision highp float;
precision highp int;
precision highp sampler3D;
in vec2 vTex;
out vec4 fragColor;
uniform mat3 uYuv2Rgb;
uniform vec3 uYuvOffset;
uniform float uYuvScale;
"""

    private const val BODY = """
uniform sampler3D uLut;
uniform sampler3D uBase;
uniform int uLutSize;
uniform float uIntensity;
uniform int uInput;        // InputCurve.id
uniform float uExposure;   // linear gain (2^EV) applied in scene light
uniform float uHlgRef;     // HLG scene light of diffuse white (BT.2408)
uniform int uView;         // 0 look, 1 source (clean/flat), 2 base 0, 3 analysis
uniform int uFalseColor;
uniform int uZebra;
uniform float uZebraLevel; // threshold in SOURCE code (0..1)
uniform float uStripe;     // animated stripe phase (pixels)
uniform int uPeaking;
uniform float uPeakThreshold;
uniform vec2 uTexel;
uniform float uSplit;      // >0: left of this screen fraction shows the source (before/after)
uniform float uViewW;      // viewport width in pixels

const float LOG10E = 0.4342944819032518;
const mat3 M709_TO_2020 = mat3(
    0.6274039, 0.0690973, 0.0163914,
    0.3292830, 0.9195404, 0.0880133,
    0.0433131, 0.0113623, 0.8955953);
const vec3 LUMA2020 = vec3(0.2627002, 0.6779981, 0.0593017);

float slogDecode(float y) {
    if (y >= 0.206561909) return pow(10.0, (y - 0.720504856) / 0.258984868) - 0.0003645;
    if (y >= 0.0) return 0.016904 - pow(10.0, (y + 0.24597) / -0.20942);
    return -0.05;
}
float slogEncode(float x) {
    if (x >= 0.01) return 0.258984868 * log(max(x + 0.0003645, 1e-12)) * LOG10E + 0.720504856;
    if (x >= -0.05) return -0.20942 * log(max(0.016904 - x, 1e-12)) * LOG10E - 0.24597;
    return 0.0;
}
float hlgInv(float v) {
    float x = clamp(v, 0.0, 1.0);
    float e = x <= 0.5 ? x * x / 3.0 : (exp((x - 0.55991073) / 0.17883277) + 0.28466892) / 12.0;
    return e / uHlgRef;
}
float appleLogDecode(float p) {
    if (p < 0.0) return -0.05641088;
    if (p < 0.20855531595) return sqrt(max(p, 0.0) / 47.28711236) - 0.05641088;
    return exp2((p - 0.69336945) / 0.08550479) - 0.00964052;
}
float curveToLinear(float v) {
    if (uInput == 0) return slogDecode(v);
    if (uInput == 1) return hlgInv(v);
    if (uInput == 2) return appleLogDecode(v);
    if (uInput == 3) return pow(clamp(v, 0.0, 1.0), 2.4);
    if (uInput == 6) {
        // SMPTE ST 2084 -> cd/m², anchored so the BT.2408 grey (26 nits) is 0.18 (ColorMath.pqEotf)
        float p = pow(clamp(v, 0.0, 1.0), 1.0 / 78.84375);
        float n = 10000.0 * pow(max(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p), 1.0 / 0.1593017578125);
        return n * (0.18 / 26.0);
    }
    return v;
}
vec3 sceneLinear2020(vec3 src) {
    vec3 lin = vec3(curveToLinear(src.r), curveToLinear(src.g), curveToLinear(src.b));
    if (uInput == 3 || uInput == 5) lin = M709_TO_2020 * lin;
    return lin * uExposure;
}

vec3 F(sampler3D s, ivec3 p) { return texelFetch(s, p, 0).rgb; }

// Tetrahedral interpolation = core-color Lut3D.apply = colorlib.apply_lut3d
vec3 tetra(sampler3D s, vec3 c) {
    float n1 = float(uLutSize - 1);
    vec3 x = clamp(c, 0.0, 1.0) * n1;
    ivec3 i = min(ivec3(floor(x)), ivec3(uLutSize - 2));
    vec3 f = x - vec3(i);
    float r = f.r; float g = f.g; float b = f.b;
    vec3 c000 = F(s, i);
    vec3 c111 = F(s, i + ivec3(1));
    if (r > g && g > b)   return (1.0 - r) * c000 + (r - g) * F(s, i + ivec3(1,0,0)) + (g - b) * F(s, i + ivec3(1,1,0)) + b * c111;
    if (r > b && b >= g)  return (1.0 - r) * c000 + (r - b) * F(s, i + ivec3(1,0,0)) + (b - g) * F(s, i + ivec3(1,0,1)) + g * c111;
    if (b >= r && r > g)  return (1.0 - b) * c000 + (b - r) * F(s, i + ivec3(0,0,1)) + (r - g) * F(s, i + ivec3(1,0,1)) + g * c111;
    if (g >= r && r > b)  return (1.0 - g) * c000 + (g - r) * F(s, i + ivec3(0,1,0)) + (r - b) * F(s, i + ivec3(1,1,0)) + b * c111;
    if (g > b && b >= r)  return (1.0 - g) * c000 + (g - b) * F(s, i + ivec3(0,1,0)) + (b - r) * F(s, i + ivec3(0,1,1)) + r * c111;
    if (b >= g && g >= r) return (1.0 - b) * c000 + (b - g) * F(s, i + ivec3(0,0,1)) + (g - r) * F(s, i + ivec3(0,1,1)) + r * c111;
    return (1.0 - r) * c000 + (r - g) * F(s, i + ivec3(1,0,0)) + (g - b) * F(s, i + ivec3(1,1,0)) + b * c111;
}

// False color on scene stops relative to 18% grey (Samsung convention: purple under, green grey, red over)
vec3 falseColor(float stops, vec3 shown) {
    float y = dot(shown, vec3(0.2126, 0.7152, 0.0722));
    if (stops < -5.5) return vec3(0.45, 0.0, 0.6);     // preto esmagado
    if (stops < -3.5) return vec3(0.1, 0.25, 0.9);     // sombra profunda
    if (stops > 5.4)  return vec3(1.0, 0.0, 0.0);      // clip (zebra 95% SLog)
    if (stops > 4.4)  return vec3(1.0, 0.9, 0.0);      // quase clip
    if (stops > -0.5 && stops < 0.5) return vec3(0.45, 0.95, 0.45); // cinza 18%
    if (stops > 0.4 && stops < 1.1) return vec3(1.0, 0.55, 0.75);   // pele (+0.5..+1 stop)
    return vec3(y);
}

float srcLuma(vec2 uv) { return dot(srcAt(uv), vec3(0.2627, 0.678, 0.0593)); }

void main() {
    vec3 src = srcAt(vTex);
    vec3 lin = sceneLinear2020(src);
    vec3 slog = (uInput == 0 && uExposure == 1.0) ? src
              : vec3(slogEncode(lin.r), slogEncode(lin.g), slogEncode(lin.b));
    float stops = log2(max(dot(lin, LUMA2020), 1e-6) / 0.18);
    vec3 outc;
    int view = uView;
    bool splitSide = uSplit > 0.0 && view == 0 && gl_FragCoord.x < uSplit * uViewW;
    if (splitSide) view = 1;
    if (view == 1) outc = clamp(src, 0.0, 1.0);
    else if (view == 2) outc = tetra(uBase, slog);
    else {
        vec3 look = tetra(uLut, slog);
        outc = uIntensity == 1.0 ? look : mix(tetra(uBase, slog), look, uIntensity);
    }
    if (uView == 3) {
        // analysis target: R = scene stops (-8..+8), G = output luma, B = max source code
        fragColor = vec4(clamp((stops + 8.0) / 16.0, 0.0, 1.0), dot(outc, vec3(0.2126, 0.7152, 0.0722)),
                         max(src.r, max(src.g, src.b)), 1.0);
        return;
    }
    if (uFalseColor == 1) outc = falseColor(stops, outc);
    if (uZebra == 1 && max(src.r, max(src.g, src.b)) >= uZebraLevel) {
        float k = mod(gl_FragCoord.x + gl_FragCoord.y + uStripe, 12.0);
        if (k < 3.0) outc = vec3(0.0); else if (k < 6.0) outc = vec3(1.0);
    }
    if (uPeaking == 1) {
        float gx = srcLuma(vTex + vec2(uTexel.x, 0.0)) - srcLuma(vTex - vec2(uTexel.x, 0.0));
        float gy = srcLuma(vTex + vec2(0.0, uTexel.y)) - srcLuma(vTex - vec2(0.0, uTexel.y));
        if (sqrt(gx * gx + gy * gy) > uPeakThreshold) outc = vec3(1.0, 0.1, 0.1);
    }
    if (uSplit > 0.0 && uView == 0 && abs(gl_FragCoord.x - uSplit * uViewW) < 1.5) outc = vec3(1.0);
    fragColor = vec4(outc, 1.0);
}
"""
}
