package app.voicespace.ui.visual

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * AGSL shaders for the styles that benefit most from per-pixel work (Android 13+).
 * Shared uniforms: res, t (seconds), level/low/mid/high (0..1), bgTop, bgBottom, c1, c2, c3.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object Shaders {
    private const val HEADER = """
        uniform float2 res;
        uniform float t;
        uniform float level;
        uniform float low;
        uniform float mid;
        uniform float high;
        layout(color) uniform half4 bgTop;
        layout(color) uniform half4 bgBottom;
        layout(color) uniform half4 c1;
        layout(color) uniform half4 c2;
        layout(color) uniform half4 c3;
    """

    private const val AURORA = HEADER + """
        float band(float2 uv, float fi) {
            float y = 0.32 + 0.16 * fi
                + (0.05 + 0.12 * mid) * sin(uv.x * (3.0 + fi) + t * (0.35 + 0.2 * fi) + fi * 2.1)
                + 0.035 * sin(uv.x * 9.0 - t * 1.2 + fi * 4.0);
            float d = uv.y - y;
            return exp(-d * d / (0.003 + 0.02 * level + 0.01 * low));
        }
        half4 main(float2 p) {
            float2 uv = p / res;
            half4 col = mix(bgTop, bgBottom, half(uv.y));
            float k = 0.35 + 0.65 * level;
            col += c1 * half(band(uv, 0.0) * k);
            col += c2 * half(band(uv, 1.0) * k * 0.9);
            col += c3 * half(band(uv, 2.0) * k * 0.7);
            return half4(col.rgb, 1.0);
        }
    """

    private const val ORB = HEADER + """
        half4 main(float2 p) {
            float2 uv = (p - 0.5 * res) / min(res.x, res.y);
            float r = length(uv);
            float a = atan(uv.y, uv.x);
            float wob = 0.03 * sin(a * 5.0 + t * 1.7) * (0.3 + mid) + 0.02 * sin(a * 8.0 - t * 2.3) * (0.3 + high);
            float radius = 0.17 + 0.12 * low + 0.07 * level + wob;
            float core = smoothstep(radius, radius - 0.015, r);
            float glow = exp(-max(r - radius, 0.0) * (10.0 - 5.0 * level));
            half4 col = mix(bgTop, bgBottom, half(p.y / res.y));
            half4 inner = mix(c2, c1, half(clamp(r / max(radius, 0.01), 0.0, 1.0)));
            col = mix(col, inner, half(core));
            col += c3 * half(glow * (0.25 + 0.5 * level) * (1.0 - core));
            return half4(col.rgb, 1.0);
        }
    """

    private const val NEON = HEADER + """
        half4 main(float2 p) {
            float2 uv = p / res;
            half4 col = mix(bgTop, bgBottom, half(uv.y));
            float amp = 0.04 + 0.28 * level;
            float shape = 0.55 + 0.45 * sin(uv.x * 3.14159);
            float y1 = 0.5 + amp * shape * sin(uv.x * 6.2831 * (1.4 + high) + t * 2.0) + 0.04 * mid * sin(uv.x * 25.0 - t * 4.0);
            float d1 = abs(uv.y - y1) * res.y;
            col += c1 * half(exp(-d1 / (10.0 + 30.0 * level)) * 0.9);
            col += c3 * half(smoothstep(3.0, 0.0, d1));
            float y2 = 0.5 - amp * 0.6 * shape * sin(uv.x * 6.2831 * (1.0 + mid) - t * 1.5);
            float d2 = abs(uv.y - y2) * res.y;
            col += c2 * half(exp(-d2 / (8.0 + 20.0 * level)) * 0.55);
            return half4(col.rgb, 1.0);
        }
    """

    fun forStyle(style: VisualStyle): RuntimeShader? = when (style) {
        VisualStyle.AURORA -> RuntimeShader(AURORA)
        VisualStyle.ORB -> RuntimeShader(ORB)
        VisualStyle.NEON_WAVE -> RuntimeShader(NEON)
        else -> null
    }
}
