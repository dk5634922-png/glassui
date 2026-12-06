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
 * v0.1: a liquid-glass lens that follows the finger on the shade window
 * (notification shade, QS, lock screen). Only active while touching.
 * Two-finger tap = dump the view tree to the Vector module log (for finding hook targets).
 */
final class Lens {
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

    private static RuntimeShader shader;
    private static ValueAnimator anim;
    private static float cx, cy, strength;
    private static boolean broken;

    static void onTouch(View v, MotionEvent e) {
        if (broken) return;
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
    private static void dump(View root) {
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
