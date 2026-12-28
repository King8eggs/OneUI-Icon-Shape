package io.github.king8eggs.oneuiiconshape;

import android.graphics.Path;
import android.graphics.RectF;

/** Icon mask paths in a 100x100 coordinate space. Null = diagonal. */
final class ShapePaths {
    private ShapePaths() {
    }

    static Path forShape(String shape) {
        Path p = new Path();
        switch (shape) {
            case Settings.SHAPE_CIRCLE:
                p.addCircle(50, 50, 50, Path.Direction.CW);
                return p;
            case Settings.SHAPE_ROUNDED:
                p.addRoundRect(new RectF(0, 0, 100, 100), 22, 22, Path.Direction.CW);
                return p;
            case Settings.SHAPE_SQUARE:
                p.addRect(new RectF(0, 0, 100, 100), Path.Direction.CW);
                return p;
            case Settings.SHAPE_SQUIRCLE:
                p.addRoundRect(new RectF(0, 0, 100, 100), 38, 38, Path.Direction.CW);
                return p;
            case Settings.SHAPE_HEXAGON:
                return polygon(6, -90);
            case Settings.SHAPE_OCTAGON:
                return polygon(8, -90 + 22.5);
            case Settings.SHAPE_PENTAGON:
                return polygon(5, -90);
            case Settings.SHAPE_DIAMOND:
                return points(new float[]{50, 0, 100, 50, 50, 100, 0, 50});
            case Settings.SHAPE_TEARDROP:
                p.moveTo(50, 0);
                p.cubicTo(50, 0, 100, 55, 100, 72);
                p.cubicTo(100, 90, 78, 100, 50, 100);
                p.cubicTo(22, 100, 0, 90, 0, 72);
                p.cubicTo(0, 55, 50, 0, 50, 0);
                p.close();
                return p;
            case Settings.SHAPE_LEAF:
                p.moveTo(0, 100);
                p.cubicTo(0, 40, 40, 0, 100, 0);
                p.cubicTo(100, 60, 60, 100, 0, 100);
                p.close();
                return p;
            case Settings.SHAPE_ARCH:
                p.moveTo(0, 100);
                p.lineTo(0, 50);
                p.arcTo(new RectF(0, 0, 100, 100), 180, 180);
                p.lineTo(100, 100);
                p.close();
                return p;
            case Settings.SHAPE_SHIELD:
                p.moveTo(50, 0);
                p.lineTo(100, 12);
                p.lineTo(100, 55);
                p.cubicTo(100, 82, 78, 95, 50, 100);
                p.cubicTo(22, 95, 0, 82, 0, 55);
                p.lineTo(0, 12);
                p.close();
                return p;
            case Settings.SHAPE_HEART:
                p.moveTo(50, 100);
                p.cubicTo(10, 68, 0, 48, 0, 30);
                p.cubicTo(0, 12, 14, 0, 30, 0);
                p.cubicTo(42, 0, 50, 8, 50, 16);
                p.cubicTo(50, 8, 58, 0, 70, 0);
                p.cubicTo(86, 0, 100, 12, 100, 30);
                p.cubicTo(100, 48, 90, 68, 50, 100);
                p.close();
                return p;
            case Settings.SHAPE_STAR:
                for (int i = 0; i < 10; i++) {
                    double r = (i % 2 == 0) ? 50 : 21;
                    double a = Math.toRadians(-90 + i * 36);
                    float x = (float) (50 + r * Math.cos(a));
                    float y = (float) (50 + r * Math.sin(a));
                    if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                p.close();
                return p;
            case Settings.SHAPE_CUSTOM:
                return custom(readCustomParams());
            default:
                return null;
        }
    }

    static float[] readCustomParams() {
        float[] v = {10, 10, 10, 10, 25};
        try {
            java.io.File f = new java.io.File(
                    "/data/local/tmp/oneui_icon_shape_custom");
            if (f.exists()) {
                byte[] buf = new byte[128];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                int n = in.read(buf);
                in.close();
                String[] parts = new String(buf, 0, Math.max(n, 0), "UTF-8")
                        .trim().split(",");
                for (int i = 0; i < Math.min(parts.length, 5); i++) {
                    v[i] = Float.parseFloat(parts[i].trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return v;
    }

    static Path custom(float[] v) {
        float tl = clamp(v[0]), tr = clamp(v[1]), br = clamp(v[2]),
                bl = clamp(v[3]), cut = clamp(v[4]);
        Path p = new Path();
        float[] radii = {tl, tl, tr, tr, br, br, bl, bl};
        p.addRoundRect(new RectF(0, 0, 100, 100), radii, Path.Direction.CW);
        if (cut > 0) {
            Path diag = new Path();
            diag.moveTo(0, 0);
            diag.lineTo(100 - cut, 0);
            diag.lineTo(100, cut);
            diag.lineTo(100, 100);
            diag.lineTo(cut, 100);
            diag.lineTo(0, 100 - cut);
            diag.close();
            p.op(diag, Path.Op.INTERSECT);
        }
        return p;
    }

    private static float clamp(float v) {
        return Math.max(0, Math.min(50, v));
    }

    /** Adjust params: scale%, rotation deg, smoothing, diagonal cut. */
    static float[] readAdjustParams() {
        float[] v = {100, 0, 0, 0};
        try {
            java.io.File f = new java.io.File(
                    "/data/local/tmp/oneui_icon_shape_adjust");
            if (f.exists()) {
                byte[] buf = new byte[128];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                int n = in.read(buf);
                in.close();
                String[] parts = new String(buf, 0, Math.max(n, 0), "UTF-8")
                        .trim().split(",");
                for (int i = 0; i < Math.min(parts.length, 4); i++) {
                    v[i] = Float.parseFloat(parts[i].trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return v;
    }

    static Path adjust(Path base, float[] v) {
        Path p = new Path(base);
        android.graphics.Matrix m = new android.graphics.Matrix();
        float scale = Math.max(50, Math.min(120, v[0])) / 100f;
        m.postScale(scale, scale, 50, 50);
        m.postRotate(v[1], 50, 50);
        p.transform(m);
        float cut = clamp(v[3]);
        if (cut > 0) {
            Path diag = new Path();
            diag.moveTo(0, 0);
            diag.lineTo(100 - cut, 0);
            diag.lineTo(100, cut);
            diag.lineTo(100, 100);
            diag.lineTo(cut, 100);
            diag.lineTo(0, 100 - cut);
            diag.close();
            p.op(diag, Path.Op.INTERSECT);
        }
        return p;
    }

    private static Path polygon(int sides, double startDeg) {
        Path p = new Path();
        for (int i = 0; i < sides; i++) {
            double a = Math.toRadians(startDeg + i * 360.0 / sides);
            float x = (float) (50 + 50 * Math.cos(a));
            float y = (float) (50 + 50 * Math.sin(a));
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.close();
        return p;
    }

    private static Path points(float[] xy) {
        Path p = new Path();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) {
            p.lineTo(xy[i], xy[i + 1]);
        }
        p.close();
        return p;
    }
}
