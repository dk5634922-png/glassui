package com.glassui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import de.robv.android.xposed.XposedBridge;

/**
 * v0.2: QS glass edge (always on) + optional touch lens (off). v0.1: a liquid-glass lens that follows the finger on the shade window
 * (notification shade, QS, lock screen). Only active while touching.
 * Two-finger tap = dump the view tree to the Vector module log (for finding hook targets).
 */
final class Lens {
    // v0.2: touch lens is OFF by default; the permanent QS glass edge is ON.
    private static final boolean LENS_ON = false;
    private static final boolean QS_GLASS_ON = true;
    private static final float EDGE_DP = 9f;

    private static final float RADIUS_DP = 64f;
    private static final float OFFSET_UP_DP = 44f;

    private static final String AGSL =
        "uniform shader content;\n" +
        "uniform float2 uCenter;\n" +
        "uniform float uRadius;\n" +
        "uniform float uStrength;\n" +
        "half4 main(float2 xy) {\n" +
        "    float2 d = xy - uCenter;\n" +
        "    float r = length(d);\n" +
        "    if (uStrength <= 0.001 || r >= uRadius) {\n" +
        "        return content.eval(xy);\n" +
        "    }\n" +
        "    float t = r / uRadius;\n" +
        "    float2 dir = d / max(r, 0.001);\n" +
        "    float rimBand = smoothstep(0.62, 1.0, t);\n" +
        "    float bump = sin(3.14159265 * rimBand);\n" +
        "    float k = mix(0.72, 1.0, smoothstep(0.0, 0.85, t)) + 0.40 * bump;\n" +
        "    k = mix(1.0, k, uStrength);\n" +
        "    float disp = 0.02 * bump * uStrength;\n" +
        "    half4 cg = content.eval(uCenter + d * k);\n" +
        "    half cr = content.eval(uCenter + d * (k - disp)).r;\n" +
        "    half cb = content.eval(uCenter + d * (k + disp)).b;\n" +
        "    half4 c = half4(cr, cg.g, cb, cg.a);\n" +
        "    float rim = smoothstep(0.90, 0.985, t) * (1.0 - smoothstep(0.985, 1.0, t));\n" +
        "    float2 ld = normalize(float2(-0.6, -0.8));\n" +
        "    float spec = pow(max(dot(dir, ld), 0.0), 2.0) + 0.35 * pow(max(dot(dir, -ld), 0.0), 2.0);\n" +
        "    half h = half(rim * spec * 0.55 * uStrength);\n" +
        "    c.rgb = min(c.rgb + half3(h) * c.a, half3(c.a));\n" +
        "    return c;\n" +
        "}\n";


    // Glass edge: estimates the tile/panel edge from the layer's own alpha and bends + highlights it.
    private static final String QS_AGSL =
        "uniform shader content;\n" +
        "uniform float uR;\n" +
        "float cov(float2 p) {\n" +
        "    return smoothstep(0.03, 0.12, content.eval(p).a);\n" +
        "}\n" +
        "half4 main(float2 xy) {\n" +
        "    half4 c = content.eval(xy);\n" +
        "    if (c.a < 0.03) return c;\n" +
        "    float q = cov(xy + float2(uR, 0.0)) + cov(xy - float2(uR, 0.0))\n" +
        "            + cov(xy + float2(0.0, uR)) + cov(xy - float2(0.0, uR));\n" +
        "    if (q > 3.9) return c;\n" +
        "    float2 g = float2(0.0);\n" +
        "    float cover = 0.0;\n" +
        "    for (int i = 0; i < 8; i++) {\n" +
        "        float ang = 0.7853982 * float(i);\n" +
        "        float2 dir = float2(cos(ang), sin(ang));\n" +
        "        float s = cov(xy + dir * uR);\n" +
        "        g += dir * (1.0 - s);\n" +
        "        cover += s;\n" +
        "    }\n" +
        "    float edge = smoothstep(0.0, 0.5, 1.0 - cover / 8.0);\n" +
        "    if (edge < 0.01) return c;\n" +
        "    float2 n = normalize(g + float2(0.0001, 0.0001));\n" +
        "    float2 off = n * edge * uR * 0.6;\n" +
        "    half4 cg = content.eval(xy - off);\n" +
        "    half cr = content.eval(xy - off * 1.06).r;\n" +
        "    half cb = content.eval(xy - off * 0.94).b;\n" +
        "    half4 o = half4(cr, cg.g, cb, max(c.a, cg.a));\n" +
        "    float2 ld = normalize(float2(-0.6, -0.8));\n" +
        "    float spec = pow(max(dot(n, ld), 0.0), 2.0) + 0.3 * pow(max(dot(n, -ld), 0.0), 2.0);\n" +
        "    half h = half(edge * spec * 0.35);\n" +
        "    o.rgb = min(o.rgb + half3(h) * o.a, half3(o.a));\n" +
        "    return o;\n" +
        "}\n";

    static void applyGlassEdge(View q) {
        float d = q.getResources().getDisplayMetrics().density;
        RuntimeShader sh = new RuntimeShader(QS_AGSL);
        sh.setFloatUniform("uR", EDGE_DP * d);
        q.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"));
    }

    private static RuntimeShader qsShader;
    private static View qsView;

    private static void installQs(View root) {
        if (!QS_GLASS_ON || qsView != null) return;
        try {
            int id = root.getResources().getIdentifier("quick_settings_container", "id", "com.android.systemui");
            if (id == 0) { XposedBridge.log("GlassUI: quick_settings_container id not found"); return; }
            View q = root.findViewById(id);
            if (q == null) { XposedBridge.log("GlassUI: quick_settings_container view not found"); return; }
            float d = q.getResources().getDisplayMetrics().density;
            qsShader = new RuntimeShader(QS_AGSL);
            qsShader.setFloatUniform("uR", EDGE_DP * d);
            q.setRenderEffect(RenderEffect.createRuntimeShaderEffect(qsShader, "content"));
            qsView = q;
            XposedBridge.log("GlassUI: QS glass edge applied to " + q.getClass().getName());
        } catch (Throwable t) {
            qsView = root; // do not retry
            XposedBridge.log("GlassUI: QS glass failed: " + t);
        }
    }

    private static RuntimeShader shader;
    private static ValueAnimator anim;
    private static float cx, cy, strength;
    private static boolean broken;

    static void onTouch(View v, MotionEvent e) {
        installQs(v);
        if (!LENS_ON || broken) {
            if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) dump(v);
            return;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                setCenter(v, e);
                animate(v, 1f);
                break;
            case MotionEvent.ACTION_MOVE:
                setCenter(v, e);
                if (strength > 0f) apply(v);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                animate(v, 0f);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                dump(v);
                break;
            default:
                break;
        }
    }

    private static void setCenter(View v, MotionEvent e) {
        float d = v.getResources().getDisplayMetrics().density;
        cx = e.getX();
        cy = e.getY() - OFFSET_UP_DP * d;
    }

    private static void animate(final View v, float to) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(strength, to);
        anim.setDuration(to > 0f ? 140 : 220);
        anim.addUpdateListener(a -> {
            strength = (float) a.getAnimatedValue();
            apply(v);
        });
        if (to == 0f) {
            anim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (strength <= 0.001f) v.setRenderEffect(null);
                }
            });
        }
        anim.start();
    }

    private static void apply(View v) {
        try {
            if (shader == null) shader = new RuntimeShader(AGSL);
            float d = v.getResources().getDisplayMetrics().density;
            shader.setFloatUniform("uCenter", cx, cy);
            shader.setFloatUniform("uRadius", RADIUS_DP * d);
            shader.setFloatUniform("uStrength", strength);
            v.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"));
        } catch (Throwable t) {
            broken = true;
            XposedBridge.log("GlassUI: shader failed, disabled: " + t);
            try { v.setRenderEffect(null); } catch (Throwable ignored) { }
        }
    }

    // ---- view tree dump (two-finger tap) ----
    static void dump(View root) {
        StringBuilder sb = new StringBuilder("GlassUI view tree:\n");
        walk(root, 0, sb);
        String s = sb.toString();
        for (int i = 0; i < s.length(); i += 3000) {
            XposedBridge.log(s.substring(i, Math.min(s.length(), i + 3000)));
        }
    }

    private static void walk(View v, int depth, StringBuilder sb) {
        if (depth > 16 || sb.length() > 80000) return;
        String id = "";
        if (v.getId() != View.NO_ID) {
            try { id = v.getResources().getResourceEntryName(v.getId()); } catch (Throwable ignored) { }
        }
        for (int i = 0; i < depth; i++) sb.append(' ');
        sb.append(v.getClass().getName()).append(" #").append(id)
          .append(' ').append(v.getWidth()).append('x').append(v.getHeight())
          .append(" vis=").append(v.getVisibility()).append('\n');
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), depth + 1, sb);
        }
    }
}
