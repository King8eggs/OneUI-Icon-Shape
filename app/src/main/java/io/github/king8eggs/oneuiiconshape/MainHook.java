package io.github.king8eggs.oneuiiconshape;

import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * Forces One UI Home icons into the shape defined by
 * android:string/config_icon_mask (e.g. a fabricated diagonal-cut overlay).
 *
 * v1.0 only wrapped non-adaptive drawables and had no visible effect, which
 * suggests Samsung's icon tray returns either a custom AdaptiveIconDrawable
 * subclass with its own mask, or a pre-baked BitmapDrawable. v1.1 therefore:
 *  - logs the first calls per hook (class, adaptive?, layers, action), and
 *  - for AdaptiveIconDrawable: rewraps background/foreground/monochrome in a
 *    plain framework AdaptiveIconDrawable, dropping any Samsung subclass mask;
 *  - for anything else: renders to a bitmap and clips it with the actual
 *    config_icon_mask path via Canvas.clipPath.
 *
 * Targets verified against One UI Home 18.0.07.53.
 */
public final class MainHook extends XposedModule {

    private static final String TAG = "OneUIIconShape";
    private static final String TARGET_PKG = "com.sec.android.app.launcher";
    private static final float LEGACY_INSET = 0.10f;

    /** Right-top / left-bottom diagonal-cut mask, 100x100 coordinate space. */
    private static final String CUSTOM_MASK_PATH =
            "M10,0 L74,0 C78,0 81,1.5 83.5,4 L96,16.5 C98.5,19 100,22 100,26 "
            + "L100,90 C100,95.5 95.5,100 90,100 L26,100 C22,100 19,98.5 16.5,96 "
            + "L4,83.5 C1.5,81 0,78 0,74 L0,10 C0,4.5 4.5,0 10,0 Z";
    private static final int LOG_LIMIT = 40;

    private static volatile Path maskPathCache;
    private static volatile String maskShapeCache;
    private static volatile String maskStringCache;

    private volatile SharedPreferences prefs;
    private final ThreadLocal<String> currentPackage = new ThreadLocal<>();

    private boolean prefBoolean(String key, boolean fallback) {
        if (Settings.KEY_ENABLED.equals(key)
                && new java.io.File("/data/local/tmp/oneui_icon_shape_disabled").exists()) {
            return false;
        }
        SharedPreferences p = prefs;
        return p != null ? p.getBoolean(key, fallback) : fallback;
    }

    private String prefShape() {
        try {
            java.io.File f = new java.io.File("/data/local/tmp/oneui_icon_shape_shape");
            if (f.exists()) {
                byte[] buf = new byte[32];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                int n = in.read(buf);
                in.close();
                if (n > 0) {
                    return new String(buf, 0, n, "UTF-8").trim();
                }
            }
        } catch (Throwable ignored) {
        }
        SharedPreferences p = prefs;
        return p != null
                ? p.getString(Settings.KEY_SHAPE, Settings.SHAPE_DIAGONAL)
                : Settings.SHAPE_DIAGONAL;
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        boolean isLauncher = TARGET_PKG.equals(param.getPackageName());
        boolean isSettings = "com.android.settings".equals(param.getPackageName())
                || "com.android.systemui".equals(param.getPackageName())
                || "com.android.intentresolver".equals(param.getPackageName())
                || "com.samsung.android.biometrics.app.setting"
                        .equals(param.getPackageName());
        if ((!isLauncher && !isSettings) || !param.isFirstPackage()) {
            return;
        }
        ClassLoader cl = param.getClassLoader();
        try {
            prefs = getRemotePreferences(Settings.GROUP);
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "getRemotePreferences failed, using defaults", t);
        }
        dlog(Log.INFO, TAG, "settings enabled=" + prefBoolean(Settings.KEY_ENABLED, true)
                + " autofit=" + prefBoolean(Settings.KEY_AUTOFIT, true)
                + " verbose=" + prefBoolean(Settings.KEY_VERBOSE, false)
                + " bgfill=" + prefBoolean(Settings.KEY_BGFILL, false)
                + " shape=" + prefShape());
        dlog(Log.INFO, TAG, "config_icon_mask = " + readMaskString());

        if (isSettings) {
            // App info / settings lists load icons via PackageManager.
            try {
                Class<?> apm = cl.loadClass("android.app.ApplicationPackageManager");
                Method m1 = apm.getDeclaredMethod("getApplicationIcon",
                        android.content.pm.ApplicationInfo.class);
                hookTransform(m1, "HookSettings");
                Method m2 = apm.getDeclaredMethod("getApplicationIcon", String.class);
                hookTransform(m2, "HookSettings2");
                try {
                    Method m3 = android.content.pm.ApplicationInfo.class
                            .getMethod("loadIcon",
                                    android.content.pm.PackageManager.class);
                    hookTransform(m3, "HookLoadIcon");
                } catch (Throwable t) {
                    dlog(Log.ERROR, TAG, "loadIcon hook failed", t);
                }
                try {
                    Method m4 = apm.getDeclaredMethod(
                            "semGetApplicationIconForIconTray",
                            android.content.pm.ApplicationInfo.class, int.class);
                    hookTransform(m4, "HookSemTray");
                } catch (Throwable t) {
                    dlog(Log.ERROR, TAG, "sem tray hook failed", t);
                }
                // Hook every other APM method returning Drawable with
                // "icon" in its name (settings list may use a variant).
                for (Method mm : apm.getDeclaredMethods()) {
                    String n = mm.getName().toLowerCase();
                    if (n.contains("icon")
                            && Drawable.class.isAssignableFrom(mm.getReturnType())
                            && !n.equals("getapplicationicon")
                            && !n.equals("semgetapplicationiconforicontray")) {
                        try {
                            hookTransform(mm, "HookIcon-" + mm.getName());
                            dlog(Log.INFO, TAG, "extra icon hook: " + mm);
                        } catch (Throwable t) {
                            dlog(Log.ERROR, TAG, "extra icon hook failed " + mm, t);
                        }
                    }
                }
                // Share sheet (IntentResolver) may load icons via
                // ResolveInfo / LauncherApps instead of PackageManager.
                try {
                    Method m5 = android.content.pm.ResolveInfo.class
                            .getMethod("loadIcon",
                                    android.content.pm.PackageManager.class);
                    hookTransform(m5, "HookResolveIcon");
                } catch (Throwable t) {
                    dlog(Log.ERROR, TAG, "ResolveInfo.loadIcon hook failed", t);
                }
                try {
                    Class<?> lai = cl.loadClass(
                            "android.content.pm.LauncherApps$LauncherActivityInfo");
                    hookTransform(lai.getMethod("getIcon", int.class),
                            "HookLauncherActivityIcon");
                    hookTransform(lai.getMethod("getBadgedIcon", int.class),
                            "HookLauncherActivityBadgedIcon");
                } catch (Throwable t) {
                    dlog(Log.ERROR, TAG, "LauncherActivityInfo icon hook failed", t);
                }
                try {
                    Class<?> launcherApps = cl.loadClass(
                            "android.content.pm.LauncherApps");
                    hookTransform(launcherApps.getMethod(
                            "getShortcutIconDrawable",
                            android.content.pm.ShortcutInfo.class, int.class),
                            "HookShortcutIcon");
                } catch (Throwable t) {
                    dlog(Log.ERROR, TAG, "getShortcutIconDrawable hook failed", t);
                }
                try {
                    Method m9 = android.graphics.drawable.Icon.class
                            .getMethod("loadDrawable",
                                    android.content.Context.class);
                    hookBiometricIcon(m9);
                } catch (Throwable t) {
                    dlog(Log.ERROR, TAG, "Icon.loadDrawable hook failed", t);
                }
                try {
                    Method m8 = android.widget.ImageView.class
                            .getMethod("setImageDrawable", Drawable.class);
                    hookImageView(m8);
                } catch (Throwable t) {
                    dlog(Log.ERROR, TAG, "ImageView hook failed", t);
                }
                dlog(Log.INFO, TAG, "Settings/SystemUI hooks installed in "
                        + param.getPackageName());
            } catch (Throwable t) {
                dlog(Log.ERROR, TAG, "Settings hooks failed", t);
            }
            return;
        }

        try {
            Class<?> wrapper = cl.loadClass(
                    "com.honeyspace.common.wrapper.LauncherActivityInfoWrapper");
            Method m = wrapper.getDeclaredMethod(
                    "semGetBadgedIconForIconTray", LauncherActivityInfo.class, int.class);
            hookTransform(m, "Hook1");
            dlog(Log.INFO, TAG, "Hook 1 installed: " + m);
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 1 failed", t);
        }

        try {
            Class<?> semWrapper = cl.loadClass("com.honeyspace.sdk.SemWrapperKt");
            Method m = semWrapper.getDeclaredMethod(
                    "semGetApplicationIconForIconTray",
                    PackageManager.class, ApplicationInfo.class, int.class);
            hookTransform(m, "Hook2");
            dlog(Log.INFO, TAG, "Hook 2 installed: " + m);
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 2 failed", t);
        }

        // Hook 4: most icons are loaded from Icon.db and never pass through
        // the generation hooks above, so clip every delivered icon bitmap.
        try {
            Class<?> iconAndLabel = cl.loadClass(
                    "com.honeyspace.sdk.source.entity.IconAndLabel");
            Method m = iconAndLabel.getDeclaredMethod("getIcon");
            hookIconBitmap(m);
            dlog(Log.INFO, TAG, "Hook 4 installed: " + m);
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 4 failed", t);
        }

        // Hook 5: folder background drawable (Google/Microsoft/Samsung folders).
        try {
            Class<?> folder = cl.loadClass(
                    "com.honeyspace.ui.common.iconview.renderer.RenderInfo$Folder");
            Method m = folder.getDeclaredMethod("getBackground");
            hookFolderBackground(m);
            dlog(Log.INFO, TAG, "Hook 5 installed: " + m);
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 5 failed", t);
        }

        // Hook 6: IconData constructor - transform icon before DB write,
        // so regenerated icons are stored already clipped/composed.
        try {
            Class<?> iconData = cl.loadClass(
                    "com.honeyspace.sdk.database.entity.IconData");
            java.lang.reflect.Constructor<?> ctor = iconData.getDeclaredConstructor(
                    String.class, int.class, long.class, long.class, Bitmap.class,
                    int.class, String.class, String.class, String.class,
                    boolean.class, boolean.class);
            hookIconDataConstructor(ctor);
            dlog(Log.INFO, TAG, "Hook 6 installed: IconData constructor");
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 6 failed", t);
        }

        // Hook 7: deep shortcut popup icons.
        try {
            Class<?> supplier = cl.loadClass(
                    "com.honeyspace.ui.common.iconview.DeepShortcutIconSupplier");
            Method m = supplier.getDeclaredMethod("createIcon", boolean.class,
                    android.content.pm.ShortcutInfo.class, Drawable.class, boolean.class);
            hookTransform(m, "Hook7");
            dlog(Log.INFO, TAG, "Hook 7 installed: " + m);
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 7 failed", t);
        }

        // Hook 8: final display point. Some delivered bitmaps (e.g. folder
        // contents) bypass Hook4 and still carry a Samsung frame baked in
        // around a custom icon; replace them at setIcon time.
        try {
            Class<?> iconViewImpl = cl.loadClass(
                    "com.honeyspace.ui.common.iconview.IconViewImpl");
            hookSetIcon(iconViewImpl.getDeclaredMethod("setIcon", Drawable.class),
                    "Hook8-setIcon");
            hookSetIcon(iconViewImpl.getDeclaredMethod("setIconIntoPosition",
                    Drawable.class, boolean.class, boolean.class),
                    "Hook8-setIconIntoPosition");
            dlog(Log.INFO, TAG, "Hook 8 installed: IconViewImpl.setIcon");
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 8 failed", t);
        }

        // Hook 9: record exact package for each IconAndLabel from its
        // ComponentKey (non-suspended returns; DB path is covered by
        // Hook6 bitmap recording).
        try {
            Class<?> impl = cl.loadClass("com.honeyspace.core.repository.l1");
            Class<?> componentKey = cl.loadClass(
                    "com.honeyspace.sdk.source.entity.ComponentKey");
            Class<?> continuation = cl.loadClass("kotlin.coroutines.Continuation");
            Method m = impl.getDeclaredMethod("getAppIconAndLabel",
                    componentKey, boolean.class, boolean.class, boolean.class,
                    boolean.class, continuation);
            hookIconSource(m);
            dlog(Log.INFO, TAG, "Hook 9 installed: " + m);
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 9 failed", t);
        }

        try {
            Method m = LauncherActivityInfo.class.getDeclaredMethod("getBadgedIcon", int.class);
            hookTransform(m, "Hook3");
            dlog(Log.INFO, TAG, "Hook 3 installed: " + m);
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "Hook 3 failed", t);
        }
    }


    /** Log to both Android logcat and the libxposed framework log. */
    private void dlog(int priority, String tag, String message) {
        Log.println(priority, tag, message);
        log(priority, tag, message);
    }

    private void dlog(int priority, String tag, String message, Throwable t) {
        Log.println(priority, tag, message + "\n" + Log.getStackTraceString(t));
        log(priority, tag, message, t);
    }

    // Exact package identity for delivered icons, recorded where the
    // package is known (IconData component string, ComponentKey), so
    // same-label apps are never confused by label matching.
    private final java.util.Map<Bitmap, String> bitmapPackage =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final java.util.Map<Object, String> iconAndLabelPackage =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final java.util.Map<Object, String> iconAndLabelComponent =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private static String packageFromComponent(String component) {
        if (component == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("([a-zA-Z][\\w]*(?:\\.[\\w]+)+)/").matcher(component);
        return matcher.find() ? matcher.group(1) : null;
    }

    private final java.util.Map<Bitmap, Bitmap> clippedCache =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private volatile String clippedCacheSignature = "";

    private void hookIconSource(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object[] args = chain.getArgs().toArray();
            String pkg = null;
            String component = null;
            try {
                Object key = args[0];
                Object value = key.getClass().getMethod("getPackageName")
                        .invoke(key);
                if (value != null) pkg = value.toString();
                Object cn = key.getClass().getMethod("getComponentName")
                        .invoke(key);
                if (cn instanceof android.content.ComponentName) {
                    component = ((android.content.ComponentName) cn)
                            .flattenToString();
                }
            } catch (Throwable ignored) {
            }
            final String exactComponent = component;
            // Cache misses suspend via withContext and deliver the
            // IconAndLabel through the Continuation, so wrap it to
            // record the exact package for that instance too.
            if (pkg != null && args.length > 5 && args[5] != null) {
                final String exactPkg = pkg;
                final Object originalContinuation = args[5];
                try {
                    Class<?> continuationClass = originalContinuation
                            .getClass().getInterfaces().length > 0
                            ? findContinuationInterface(originalContinuation
                                    .getClass())
                            : null;
                    if (continuationClass != null) {
                        args[5] = java.lang.reflect.Proxy.newProxyInstance(
                                continuationClass.getClassLoader(),
                                new Class<?>[]{continuationClass},
                                (proxy, invoked, invokedArgs) -> {
                                    if ("resumeWith".equals(invoked.getName())
                                            && invokedArgs != null
                                            && invokedArgs.length == 1) {
                                        Object delivered = invokedArgs[0];
                                        if (delivered != null
                                                && delivered.getClass()
                                                        .getName()
                                                        .endsWith("IconAndLabel")) {
                                            synchronized (iconAndLabelPackage) {
                                                iconAndLabelPackage.put(
                                                        delivered, exactPkg);
                                            }
                                            if (exactComponent != null) {
                                                synchronized (iconAndLabelComponent) {
                                                    iconAndLabelComponent.put(
                                                            delivered,
                                                            exactComponent);
                                                }
                                            }
                                        }
                                    }
                                    try {
                                        return invoked.invoke(
                                                originalContinuation,
                                                invokedArgs);
                                    } catch (java.lang.reflect.InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });
                    }
                } catch (Throwable ignored) {
                    args[5] = originalContinuation;
                }
            }
            Object result = chain.proceed(args);
            if (pkg != null && result != null
                    && result.getClass().getName().endsWith("IconAndLabel")) {
                synchronized (iconAndLabelPackage) {
                    iconAndLabelPackage.put(result, pkg);
                }
                if (exactComponent != null) {
                    synchronized (iconAndLabelComponent) {
                        iconAndLabelComponent.put(result, exactComponent);
                    }
                }
            }
            return result;
        });
    }

    private static Class<?> findContinuationInterface(Class<?> clazz) {
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            for (Class<?> iface : c.getInterfaces()) {
                if ("kotlin.coroutines.Continuation".equals(iface.getName())) {
                    return iface;
                }
                Class<?> found = findContinuationInterface(iface);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void hookIconBitmap(Method method) {
        method.setAccessible(true);
        AtomicInteger counter = new AtomicInteger();
        hook(method).intercept(chain -> {
            Object result = chain.proceed();
            if (!(result instanceof Bitmap)
                    || !prefBoolean(Settings.KEY_ENABLED, true)) {
                return result;
            }
            Bitmap original = (Bitmap) result;
            if (original.getWidth() < 48 || original.getHeight() < 48) {
                return original;
            }
            String signature = prefShape()
                    + "|" + prefBoolean(Settings.KEY_AUTOFIT, true)
                    + "|" + prefBoolean(Settings.KEY_BGFILL, false);
            synchronized (clippedCache) {
                if (!signature.equals(clippedCacheSignature)) {
                    clippedCache.clear();
                    clippedCacheSignature = signature;
                }
                Bitmap cached = clippedCache.get(original);
                if (cached != null) {
                    return cached;
                }
            }
            try {
                String exactPkg;
                synchronized (bitmapPackage) {
                    exactPkg = bitmapPackage.get(original);
                }
                if (exactPkg == null) {
                    synchronized (iconAndLabelPackage) {
                        exactPkg = iconAndLabelPackage.get(chain.getThisObject());
                    }
                }
                if (exactPkg != null && !new java.io.File(
                        "/data/local/tmp/oneui_icon_shape_custom_shape")
                        .exists()) {
                    Bitmap direct = customIconBitmap(exactPkg,
                            Math.max(original.getWidth(),
                                    original.getHeight()));
                    if (direct != null) {
                        synchronized (bitmapPackage) {
                            bitmapPackage.put(direct, exactPkg);
                        }
                        return direct;
                    }
                }
                if (exactPkg == null && !new java.io.File(
                        "/data/local/tmp/oneui_icon_shape_custom_shape")
                        .exists()) {
                    String customPkg = storedCustomPackage(original);
                    if (customPkg != null) {
                        Bitmap direct = customIconBitmap(customPkg,
                                Math.max(original.getWidth(),
                                        original.getHeight()));
                        if (direct != null) return direct;
                    }
                }
                // Prefer the app's original adaptive icon layers (true square
                // source, no Samsung squircle plate border baked in).
                Bitmap composed = composeFromOriginalIcon(chain.getThisObject(),
                        exactPkg, original,
                        Math.max(original.getWidth(), original.getHeight()));
                if (composed != null) {
                    synchronized (clippedCache) {
                        clippedCache.put(original, composed);
                    }
                    if (exactPkg != null) {
                        synchronized (bitmapPackage) {
                            bitmapPackage.put(composed, exactPkg);
                        }
                    }
                    int n = counter.incrementAndGet();
                    if (prefBoolean(Settings.KEY_VERBOSE, false) && n <= LOG_LIMIT) {
                        dlog(Log.INFO, TAG, "Hook4 #" + n
                                + " composed from original icon");
                    }
                    return composed;
                }
                Bitmap copy = original.copy(Bitmap.Config.ARGB_8888, false);
                if (copy == null) {
                    return original;
                }
                int size = Math.max(copy.getWidth(), copy.getHeight());
                BitmapDrawable clipped = (BitmapDrawable) clipBitmap(copy, size);
                Bitmap clippedBitmap = clipped.getBitmap();
                synchronized (clippedCache) {
                    clippedCache.put(original, clippedBitmap);
                }
                if (exactPkg != null) {
                    synchronized (bitmapPackage) {
                        bitmapPackage.put(clippedBitmap, exactPkg);
                    }
                }
                int n = counter.incrementAndGet();
                if (prefBoolean(Settings.KEY_VERBOSE, false) && n <= LOG_LIMIT) {
                    dlog(Log.INFO, TAG, "Hook4 #" + n + " clipped DB icon "
                            + original.getWidth() + "x" + original.getHeight());
                }
                return clippedBitmap;
            } catch (Throwable t) {
                dlog(Log.ERROR, TAG, "Hook4 clip failed, returning original", t);
                return original;
            }
        });
    }

    private volatile java.util.Map<String, String> labelToPackage;
    private final java.util.Map<String, Bitmap> composedCache =
            java.util.Collections.synchronizedMap(new java.util.HashMap<>());

    private Bitmap composeFromOriginalIcon(Object iconAndLabel, String exactPkg,
            Bitmap dbIcon, int size) {
        try {
            android.content.Context context = currentContext();
            if (context == null) return null;
            android.content.pm.PackageManager pm = context.getPackageManager();
            if (exactPkg != null) {
                String cacheKey = exactPkg + "|" + prefShape();
                synchronized (composedCache) {
                    Bitmap cached = composedCache.get(cacheKey);
                    if (cached != null) return cached;
                }
                Bitmap customResult = customIconBitmap(exactPkg, size);
                if (customResult != null) {
                    synchronized (composedCache) {
                        composedCache.put(cacheKey, customResult);
                    }
                    return customResult;
                }
                Drawable icon = null;
                String component;
                synchronized (iconAndLabelComponent) {
                    component = iconAndLabelComponent.get(iconAndLabel);
                }
                if (component != null) {
                    try {
                        android.content.ComponentName cn =
                                android.content.ComponentName
                                        .unflattenFromString(component);
                        if (cn != null) icon = pm.getActivityIcon(cn);
                    } catch (Throwable ignored) {
                    }
                }
                if (icon != null && isCustomIcon(dbIcon, icon)) {
                    dlog(Log.INFO, TAG, "activity icon differs pkg="
                            + exactPkg + " type="
                            + icon.getClass().getName());
                    icon = null;
                }
                if (icon == null) icon = pm.getApplicationIcon(exactPkg);
                if (icon == null || isCustomIcon(dbIcon, icon)) return null;
                Drawable transformed = transform(icon, "Hook4-original", 0, false);
                if (!(transformed instanceof BitmapDrawable)) return null;
                Bitmap bitmap = ((BitmapDrawable) transformed).getBitmap();
                if (bitmap.getWidth() != size) {
                    bitmap = Bitmap.createScaledBitmap(bitmap, size, size, true);
                }
                synchronized (composedCache) {
                    composedCache.put(cacheKey, bitmap);
                }
                synchronized (bitmapPackage) {
                    bitmapPackage.put(bitmap, exactPkg);
                }
                return bitmap;
            }
            Object labelObj = iconAndLabel.getClass()
                    .getMethod("getLabel").invoke(iconAndLabel);
            if (labelObj == null) return null;
            String label = labelObj.toString();
            if (labelToPackage == null) {
                java.util.Map<String, String> map = new java.util.HashMap<>();
                for (android.content.pm.ApplicationInfo info
                        : pm.getInstalledApplications(0)) {
                    CharSequence appLabel = pm.getApplicationLabel(info);
                    if (appLabel == null) continue;
                    String key = appLabel.toString();
                    String existing = map.get(key);
                    if (existing == null) {
                        map.put(key, info.packageName);
                    } else if (!existing.equals(info.packageName)) {
                        // Same label, different apps (e.g. two Weather or
                        // two Calculator apps): label cannot tell them
                        // apart, mark ambiguous so neither gets the
                        // other's icon/custom icon via this path.
                        map.put(key, "");
                    }
                }
                labelToPackage = map;
            }
            String pkg = labelToPackage.get(label);
            if (pkg == null || pkg.isEmpty()) return null;
            String cacheKey = label + "|" + prefShape();
            synchronized (composedCache) {
                Bitmap cached = composedCache.get(cacheKey);
                if (cached != null) return cached;
            }
            Bitmap customResult = customIconBitmap(pkg, size);
            if (customResult != null) {
                synchronized (composedCache) {
                    composedCache.put(cacheKey, customResult);
                }
                return customResult;
            }
            Drawable icon = pm.getApplicationIcon(pkg);
            if (icon == null) return null;
            // Custom/themed icon detection: if the DB bitmap (what Samsung
            // would show, including user-set icons) differs strongly from
            // the original icon, keep the DB path to preserve the custom icon.
            if (isCustomIcon(dbIcon, icon)) {
                return null;
            }
            Drawable transformed = transform(icon, "Hook4-original", 0, false);
            if (!(transformed instanceof BitmapDrawable)) return null;
            Bitmap bitmap = ((BitmapDrawable) transformed).getBitmap();
            if (bitmap.getWidth() != size) {
                bitmap = Bitmap.createScaledBitmap(bitmap, size, size, true);
            }
            synchronized (composedCache) {
                composedCache.put(cacheKey, bitmap);
            }
            return bitmap;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isCustomIcon(Bitmap dbIcon, Drawable originalIcon) {
        try {
            int n = 32;
            Bitmap dbSmall = Bitmap.createScaledBitmap(dbIcon, n, n, true);
            Bitmap origBitmap = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(origBitmap);
            Drawable copy = originalIcon.mutate();
            if (copy instanceof AdaptiveIconDrawable) {
                AdaptiveIconDrawable aid = (AdaptiveIconDrawable) copy;
                float inset = -n * aid.getExtraInsetFraction();
                Rect bounds = new Rect((int) inset, (int) inset,
                        (int) (n - inset), (int) (n - inset));
                if (aid.getBackground() != null) {
                    aid.getBackground().setBounds(bounds);
                    aid.getBackground().draw(canvas);
                }
                if (aid.getForeground() != null) {
                    aid.getForeground().setBounds(bounds);
                    aid.getForeground().draw(canvas);
                }
            } else {
                copy.setBounds(0, 0, n, n);
                copy.draw(canvas);
            }
            long diff = 0;
            int count = 0;
            for (int y = n / 4; y < 3 * n / 4; y++) {
                for (int x = n / 4; x < 3 * n / 4; x++) {
                    int a = dbSmall.getPixel(x, y);
                    int b = origBitmap.getPixel(x, y);
                    if ((a >>> 24) < 200 || (b >>> 24) < 200) continue;
                    diff += Math.abs(Color.red(a) - Color.red(b))
                            + Math.abs(Color.green(a) - Color.green(b))
                            + Math.abs(Color.blue(a) - Color.blue(b));
                    count++;
                }
            }
            if (count == 0) return false;
            return diff / count > 90;
        } catch (Throwable t) {
            return false;
        }
    }

    private static android.content.Context currentContext() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object app = activityThread.getMethod("currentApplication").invoke(null);
            return (android.content.Context) app;
        } catch (Throwable t) {
            return null;
        }
    }

    private void hookIconDataConstructor(java.lang.reflect.Constructor<?> ctor) {
        ctor.setAccessible(true);
        hook(ctor).intercept(chain -> {
            Object[] args = chain.getArgs().toArray();
            try {
                if (prefBoolean(Settings.KEY_ENABLED, true)
                        && args[4] instanceof Bitmap) {
                    Bitmap dbIcon = (Bitmap) args[4];
                    String component = String.valueOf(args[0]);
                    String label = String.valueOf(args[6]);
                    String pkg = packageFromComponent(component);
                    if (pkg != null) {
                        synchronized (bitmapPackage) {
                            bitmapPackage.put(dbIcon, pkg);
                        }
                    }
                    Bitmap transformed = transformForStorage(component, label, dbIcon);
                    if (transformed != null) {
                        args[4] = transformed;
                        if (pkg != null) {
                            synchronized (bitmapPackage) {
                                bitmapPackage.put(transformed, pkg);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                dlog(Log.ERROR, TAG, "Hook6 transform failed", t);
            }
            return chain.proceed(args);
        });
    }

    /** Custom icon: direct overlay, no modification, unless the user
     * pressed Save on the home screen (flag file), then apply shape. */
    private String storedCustomPackage(Bitmap dbIcon) {
        try {
            java.io.File dir = new java.io.File("/data/local/tmp/oneui_icons");
            java.io.File[] files = dir.listFiles();
            if (files == null) return null;
            Bitmap dbSmall = Bitmap.createScaledBitmap(dbIcon, 32, 32, true);
            for (java.io.File f : files) {
                Bitmap custom = android.graphics.BitmapFactory.decodeFile(
                        f.getAbsolutePath());
                if (custom == null) continue;
                Bitmap customSmall = Bitmap.createScaledBitmap(
                        custom, 32, 32, true);
                // Full-frame RGBA compare, strict threshold: similar
                // icons of same-label apps (two Weather/Calculator)
                // must not match another app's custom icon. A DB icon
                // that really is the stored custom icon compares ~0.
                long diff = 0;
                for (int y = 0; y < 32; y++) {
                    for (int x = 0; x < 32; x++) {
                        int a = dbSmall.getPixel(x, y);
                        int b = customSmall.getPixel(x, y);
                        diff += Math.abs(Color.alpha(a) - Color.alpha(b))
                                + Math.abs(Color.red(a) - Color.red(b))
                                + Math.abs(Color.green(a) - Color.green(b))
                                + Math.abs(Color.blue(a) - Color.blue(b));
                    }
                }
                if (diff / (32 * 32 * 4) < 12) {
                    String name = f.getName();
                    return name.endsWith(".png")
                            ? name.substring(0, name.length() - 4) : null;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private Bitmap customIconBitmap(String pkg, int size) {
        if (pkg == null) return null;
        java.io.File customFile = new java.io.File(
                "/data/local/tmp/oneui_icons/" + pkg + ".png");
        if (!customFile.exists()) return null;
        Bitmap custom = android.graphics.BitmapFactory.decodeFile(
                customFile.getAbsolutePath());
        if (custom == null) return null;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        float scale = Math.min((float) size / custom.getWidth(),
                (float) size / custom.getHeight());
        int w = Math.round(custom.getWidth() * scale);
        int h = Math.round(custom.getHeight() * scale);
        canvas.drawBitmap(custom, null,
                new Rect((size - w) / 2, (size - h) / 2,
                        (size + w) / 2, (size + h) / 2),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        // Direct overlay: transparent pixels stay transparent.
        boolean applyShape = new java.io.File(
                "/data/local/tmp/oneui_icon_shape_custom_shape").exists();
        if (applyShape) {
            Drawable clipped = clipBitmap(out, size, false);
            if (clipped instanceof BitmapDrawable) {
                return ((BitmapDrawable) clipped).getBitmap();
            }
        }
        return out;
    }

    private Bitmap transformForStorage(String component, String label, Bitmap dbIcon) {
        int size = Math.max(dbIcon.getWidth(), dbIcon.getHeight());
        if (size < 48) return null;
        // Parse package from component string.
        String pkg = null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("([a-zA-Z][\\w]*(?:\\.[\\w]+)+)/").matcher(component);
        if (matcher.find()) pkg = matcher.group(1);
        Bitmap customResult = customIconBitmap(pkg, size);
        if (customResult != null) return customResult;
        android.content.Context context = currentContext();
        if (pkg != null && context != null) {
            try {
                Drawable icon = context.getPackageManager().getApplicationIcon(pkg);
                if (icon != null && !isCustomIcon(dbIcon, icon)) {
                    Drawable transformed = transform(icon, "Hook6", 0, false);
                    if (transformed instanceof BitmapDrawable) {
                        Bitmap bitmap = ((BitmapDrawable) transformed).getBitmap();
                        return bitmap.getWidth() == size ? bitmap
                                : Bitmap.createScaledBitmap(bitmap, size, size, true);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        Bitmap copy = dbIcon.copy(Bitmap.Config.ARGB_8888, false);
        if (copy == null) return null;
        return ((BitmapDrawable) clipBitmap(copy, size)).getBitmap();
    }

    private final java.util.Map<Drawable, Drawable> folderCache =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private void hookFolderBackground(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object result = chain.proceed();
            if (!(result instanceof Drawable)
                    || !prefBoolean(Settings.KEY_ENABLED, true)) {
                return result;
            }
            Drawable original = (Drawable) result;
            synchronized (folderCache) {
                Drawable cached = folderCache.get(original);
                if (cached != null) {
                    return cached;
                }
            }
            try {
                int size = 288;
                Bitmap src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(src);
                Drawable copy = original.mutate();
                Rect old = copy.copyBounds();
                copy.setBounds(0, 0, size, size);
                copy.draw(canvas);
                copy.setBounds(old);
                Drawable clipped = clipBitmap(src, size, false);
                synchronized (folderCache) {
                    folderCache.put(original, clipped);
                }
                return clipped;
            } catch (Throwable t) {
                dlog(Log.ERROR, TAG, "Hook5 folder clip failed", t);
                return original;
            }
        });
    }

    private final java.util.Map<Bitmap, String> setIconMatchCache =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private void hookSetIcon(Method method, String name) {
        method.setAccessible(true);
        AtomicInteger counter = new AtomicInteger();
        hook(method).intercept(chain -> {
            Object[] args = chain.getArgs().toArray();
            try {
                if (args.length > 0 && args[0] instanceof BitmapDrawable
                        && prefBoolean(Settings.KEY_ENABLED, true)
                        && !new java.io.File(
                                "/data/local/tmp/oneui_icon_shape_custom_shape")
                                .exists()) {
                    Bitmap bitmap = ((BitmapDrawable) args[0]).getBitmap();
                    if (bitmap != null && bitmap.getWidth() >= 48) {
                        String pkg;
                        synchronized (bitmapPackage) {
                            pkg = bitmapPackage.get(bitmap);
                        }
                        if (pkg != null
                                && !new java.io.File("/data/local/tmp/oneui_icons/"
                                        + pkg + ".png").exists()) {
                            // Exact package known and it has no custom
                            // icon: never replace it with another app's.
                            pkg = "";
                        }
                        if (pkg == null) {
                            synchronized (setIconMatchCache) {
                                pkg = setIconMatchCache.get(bitmap);
                            }
                        }
                        if (pkg == null) {
                            pkg = storedCustomPackage(bitmap);
                            synchronized (setIconMatchCache) {
                                setIconMatchCache.put(bitmap,
                                        pkg != null ? pkg : "");
                            }
                        }
                        if (pkg != null && !pkg.isEmpty()) {
                            Bitmap direct = customIconBitmap(pkg, Math.max(
                                    bitmap.getWidth(), bitmap.getHeight()));
                            if (direct != null) {
                                BitmapDrawable replacement = new BitmapDrawable(
                                        Resources.getSystem(), direct);
                                Rect bounds = ((Drawable) args[0]).copyBounds();
                                if (!bounds.isEmpty()) {
                                    replacement.setBounds(bounds);
                                }
                                args[0] = replacement;
                                int n = counter.incrementAndGet();
                                if (n <= LOG_LIMIT) {
                                    dlog(Log.INFO, TAG, name + " direct pkg=" + pkg
                                            + " cornerAlpha="
                                            + Color.alpha(direct.getPixel(0,
                                                    direct.getHeight() - 1)));
                                }
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                dlog(Log.ERROR, TAG, name + " failed, keeping original", t);
            }
            return chain.proceed(args);
        });
    }

    private final java.util.Set<Bitmap> transformedBitmaps =
            java.util.Collections.synchronizedSet(
                    java.util.Collections.newSetFromMap(
                            new java.util.WeakHashMap<>()));

    /** Notification header may add a squircle plate behind our shaped
     *  icon; clear view background/clip for transformed bitmaps. */
    private void hookImageView(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object result = chain.proceed();
            try {
                Object arg = chain.getArgs().isEmpty()
                        ? null : chain.getArgs().get(0);
                if (arg instanceof BitmapDrawable
                        && transformedBitmaps.contains(
                                ((BitmapDrawable) arg).getBitmap())
                        && chain.getThisObject()
                                instanceof android.widget.ImageView) {
                    android.widget.ImageView view =
                            (android.widget.ImageView) chain.getThisObject();
                    view.setBackground(null);
                    view.setClipToOutline(false);
                    view.setOutlineProvider(null);
                }
            } catch (Throwable ignored) {
            }
            return result;
        });
    }

    private void hookBiometricIcon(Method method) {
        method.setAccessible(true);
        hook(method).intercept(chain -> {
            Object result = chain.proceed();
            try {
                if (!(result instanceof Drawable)
                        || !prefBoolean(Settings.KEY_ENABLED, true)) {
                    return result;
                }
                boolean biometric = false;
                for (StackTraceElement e
                        : Thread.currentThread().getStackTrace()) {
                    if (e.getClassName().toLowerCase()
                            .contains("biometric")) {
                        biometric = true;
                        break;
                    }
                }
                if (!biometric) return result;
                Drawable in = (Drawable) result;
                dlog(Log.INFO, TAG, "biometric icon in="
                        + in.getClass().getName() + " intrinsic="
                        + in.getIntrinsicWidth() + "x"
                        + in.getIntrinsicHeight());
                if (Math.max(in.getIntrinsicWidth(),
                        in.getIntrinsicHeight()) < 48) {
                    return result;
                }
                Drawable source = in;
                try {
                    String pkg = ((android.graphics.drawable.Icon)
                            chain.getThisObject()).getResPackage();
                    android.content.Context ctx = currentContext();
                    if (pkg != null && ctx != null) {
                        Drawable raw = ctx.getPackageManager()
                                .getApplicationIcon(pkg);
                        if (raw != null) source = raw;
                    }
                } catch (Throwable ignored) {
                }
                Drawable out = transform(source, "HookBiometric", 0, false);
                if (out instanceof BitmapDrawable) {
                    Bitmap bmp = ((BitmapDrawable) out).getBitmap();
                    int size = bmp.getWidth();
                    Canvas c = new Canvas(bmp);
                    Path outside = new Path();
                    outside.setFillType(Path.FillType.EVEN_ODD);
                    outside.addRect(0, 0, size, size, Path.Direction.CW);
                    outside.addPath(scaledSquircle(size, 0.80f));
                    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    paint.setColor(sampleEdgeColor(bmp));
                    Bitmap maskBmp = Bitmap.createBitmap(size, size,
                            Bitmap.Config.ARGB_8888);
                    Canvas maskCanvas = new Canvas(maskBmp);
                    Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    maskPaint.setColor(Color.BLACK);
                    Path mask = scaledMaskPath(size);
                    if (mask != null) maskCanvas.drawPath(mask, maskPaint);
                    c.drawPath(outside, paint);
                    Paint xfer = new Paint(Paint.ANTI_ALIAS_FLAG);
                    xfer.setXfermode(new PorterDuffXfermode(
                            PorterDuff.Mode.DST_IN));
                    c.drawBitmap(maskBmp, 0, 0, xfer);
                    maskBmp.recycle();
                }
                return out;
            } catch (Throwable t) {
                return result;
            }
        });
    }

    private void hookTransform(Method method, String name) {
        method.setAccessible(true);
        AtomicInteger counter = new AtomicInteger();
        hook(method).intercept(chain -> {
            Object result = chain.proceed();
            if (!(result instanceof Drawable)) {
                return result;
            }
            Drawable in = (Drawable) result;
            String pkgFromArgs = packageNameFromArgs(chain.getArgs());
            if (pkgFromArgs == null
                    && chain.getThisObject() instanceof android.graphics.drawable.Icon) {
                try {
                    pkgFromArgs = ((android.graphics.drawable.Icon)
                            chain.getThisObject()).getResPackage();
                } catch (Throwable ignored) {
                }
            }
            currentPackage.set(pkgFromArgs);
            if (!prefBoolean(Settings.KEY_ENABLED, true)) {
                return in;
            }
            int n = counter.incrementAndGet();
            boolean verbose = prefBoolean(Settings.KEY_VERBOSE, false) && n <= LOG_LIMIT;
            try {
                Bitmap customResult = customIconBitmap(
                        currentPackage.get(), outputSize(in));
                if (customResult != null) {
                    return new BitmapDrawable(
                            android.content.res.Resources.getSystem(),
                            customResult);
                }
                Drawable source = in;
                // Samsung Embo icons have the squircle frame baked in;
                // compose from the raw app icon instead when known.
                if (currentPackage.get() != null
                        && in.getClass().getName().contains("Embo")) {
                    try {
                        android.content.Context ctx = currentContext();
                        if (ctx != null) {
                            Drawable raw = ctx.getPackageManager()
                                    .getApplicationIcon(currentPackage.get());
                            // Preserve in-app alternate icons: only use
                            // raw when it matches what Samsung shows.
                            if (raw != null) {
                                Bitmap shown = Bitmap.createBitmap(
                                        144, 144, Bitmap.Config.ARGB_8888);
                                Drawable shownCopy = in.mutate();
                                shownCopy.setBounds(0, 0, 144, 144);
                                shownCopy.draw(new Canvas(shown));
                                if (!isCustomIcon(shown, raw)) {
                                    source = raw;
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
                Drawable out = transform(source, name, n, verbose);
                if (verbose) {
                    dlog(Log.INFO, TAG, name + " #" + n
                            + " pkg=" + currentPackage.get()
                            + " in=" + in.getClass().getName()
                            + " adaptive=" + (in instanceof AdaptiveIconDrawable)
                            + " intrinsic=" + in.getIntrinsicWidth() + "x" + in.getIntrinsicHeight()
                            + " bounds=" + in.getBounds()
                            + " -> out=" + out.getClass().getName());
                }
                if (out instanceof BitmapDrawable) {
                    transformedBitmaps.add(
                            ((BitmapDrawable) out).getBitmap());
                }
                return out;
            } catch (Throwable t) {
                dlog(Log.ERROR, TAG, name + " #" + n + " transform failed, returning original", t);
                return in;
            }
        });
    }

    private Drawable transform(Drawable in, String name, int n, boolean verbose) {
        if (in instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable aid = (AdaptiveIconDrawable) in;
            Drawable bg = aid.getBackground();
            Drawable fg = aid.getForeground();
            Drawable mono = null;
            try {
                mono = aid.getMonochrome();
            } catch (Throwable ignored) {
            }
            if (verbose) {
                dlog(Log.INFO, TAG, name + " #" + n + " adaptive layers bg="
                        + className(bg) + " fg=" + className(fg) + " mono=" + className(mono)
                        + " maskBounds=" + maskBounds(aid));
            }
            return renderAdaptiveClipped(bg, fg, in);
        }
        return renderClipped(in, in);
    }

    /**
     * Draw adaptive layers at their expanded bounds (108dp layers over a
     * 72dp viewport) without any icon mask, then clip with CUSTOM_MASK_PATH.
     */
    private Drawable renderAdaptiveClipped(Drawable bg, Drawable fg, Drawable originalForSize) {
        int size = outputSize(originalForSize);
        Bitmap src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(src);
        float extra = AdaptiveIconDrawable.getExtraInsetFraction();
        int inset = Math.round(size * extra);
        Rect layerBounds = new Rect(-inset, -inset, size + inset, size + inset);
        if (bg != null) {
            Drawable layer = bg.mutate();
            Rect old = layer.copyBounds();
            layer.setBounds(layerBounds);
            layer.draw(canvas);
            layer.setBounds(old);
        }
        if (fg != null) {
            Drawable layer = fg.mutate();
            Rect old = layer.copyBounds();
            layer.setBounds(layerBounds);
            layer.draw(canvas);
            layer.setBounds(old);
        }
        return clipBitmap(src, size);
    }

    private int outputSize(Drawable d) {
        int size = Math.max(d.getIntrinsicWidth(), d.getIntrinsicHeight());
        if (size <= 0) {
            size = 288;
        }
        return Math.max(192, Math.min(size, 512));
    }

    private static final AtomicInteger clipLogCounter = new AtomicInteger();

    /**
     * Fit the icon's actual alpha content to the full frame (Samsung tray
     * drawables pad the visible icon inside their bounds, so a mask at the
     * canvas edge would only cut transparent padding), then apply the
     * diagonal mask with DST_IN compositing.
     */
    private Drawable clipBitmap(Bitmap src, int size) {
        return clipBitmap(src, size, true);
    }

    private Drawable clipBitmap(Bitmap src, int size, boolean allowFill) {
        Rect content = alphaBounds(src);
        Bitmap fitted = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas fitCanvas = new Canvas(fitted);
        Paint filter = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float scale = 1f;
        if (prefBoolean(Settings.KEY_AUTOFIT, true)
                && content != null && content.width() > size / 2 && content.height() > size / 2) {
            scale = Math.min((float) size / content.width(),
                    (float) size / content.height());
            scale = Math.max(1f, Math.min(scale, 1.40f));
        }
        if (scale > 1.01f) {
            int drawSize = Math.round(size * scale);
            int offset = (size - drawSize) / 2;
            // Shift so the content center stays at the frame center.
            int contentCenterX = (content.left + content.right) / 2;
            int contentCenterY = (content.top + content.bottom) / 2;
            int dx = size / 2 - Math.round(contentCenterX * scale);
            int dy = size / 2 - Math.round(contentCenterY * scale);
            fitCanvas.drawBitmap(src, null,
                    new Rect(dx, dy, dx + drawSize, dy + drawSize), filter);
        } else {
            fitCanvas.drawBitmap(src, 0, 0, filter);
        }
        src.recycle();

        Path mask = scaledMaskPath(size);
        Bitmap maskBmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        if (mask != null) {
            Canvas maskCanvas = new Canvas(maskBmp);
            Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            maskPaint.setColor(Color.BLACK);
            float smoothing = ShapePaths.readAdjustParams()[2];
            if (smoothing > 0) {
                maskPaint.setPathEffect(new android.graphics.CornerPathEffect(
                        smoothing * size / 100f));
            }
            maskCanvas.drawPath(mask, maskPaint);
        }

        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas outCanvas = new Canvas(out);
        boolean bgFilled = false;
        // Inset/circular icons need edge extension or the mask never
        // touches them; full-frame squircle icons must not be filled
        // (fill creates a visible inner ring there).
        boolean insetIcon = cornersTransparent(fitted)
                && (fitted.getPixel((int) (size * 0.85f),
                        (int) (size * 0.05f)) >>> 24) < 128
                && (fitted.getPixel((int) (size * 0.05f),
                        (int) (size * 0.85f)) >>> 24) < 128;
        if (allowFill && cornersTransparent(fitted)
                && (prefBoolean(Settings.KEY_BGFILL, false) || insetIcon)) {
            // Samsung draws a squircle plate behind the icon at display
            // time; without a fill it shows through the clipped corners
            // and restores the squircle. Fill with the icon's own edge
            // color so our diagonal plate covers theirs seamlessly.
            // Reconstruct a full square first: extend edge pixels into
            // the transparent corners, then clip the selected shape.
            extendEdges(fitted);
            bgFilled = true;
        }
        outCanvas.drawBitmap(fitted, 0, 0, null);
        if (bgFilled) {
            if (prefBoolean(Settings.KEY_BGFILL, false)) {
                recolorSquircleBand(out, sampleEdgeColor(fitted));
                removeSquircleOutline(out);
            } else {
                Canvas c = new Canvas(out);
                Path outside = new Path();
                outside.setFillType(Path.FillType.EVEN_ODD);
                outside.addRect(0, 0, size, size, Path.Direction.CW);
                outside.addPath(scaledSquircle(size, 0.88f));
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(sampleEdgeColor(fitted));
                c.drawPath(outside, paint);
            }
        }
        Paint xfer = new Paint(Paint.ANTI_ALIAS_FLAG);
        xfer.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        outCanvas.drawBitmap(maskBmp, 0, 0, xfer);
        fitted.recycle();
        maskBmp.recycle();

        if (prefBoolean(Settings.KEY_VERBOSE, false)
                && clipLogCounter.incrementAndGet() <= LOG_LIMIT) {
            dlog(Log.INFO, TAG, "clip pkg=" + currentPackage.get() + " size=" + size
                    + " alphaBounds=" + content
                    + " fitScale=" + scale
                    + " maskEmpty=" + (mask == null || mask.isEmpty())
                    + " bgFilled=" + bgFilled
                    + " cornerAlphaAfter=" + (out.getPixel(2, 2) >>> 24)
                    + "," + (out.getPixel(size - 3, 2) >>> 24));
        }
        BitmapDrawable result = new BitmapDrawable(Resources.getSystem(), out);
        result.setBounds(0, 0, size, size);
        return result;
    }

    /** Average opaque color sampled along the bitmap edges. */
    private static int sampleEdgeColor(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int inset = Math.max(4, w / 12);
        int[][] points = {
                {w / 2, inset}, {w / 4, inset}, {3 * w / 4, inset},
                {w / 2, h - 1 - inset}, {w / 4, h - 1 - inset}, {3 * w / 4, h - 1 - inset},
                {inset, h / 2}, {inset, h / 4}, {inset, 3 * h / 4},
                {w - 1 - inset, h / 2}, {w - 1 - inset, h / 4}, {w - 1 - inset, 3 * h / 4},
        };
        java.util.List<Integer> reds = new java.util.ArrayList<>();
        java.util.List<Integer> greens = new java.util.ArrayList<>();
        java.util.List<Integer> blues = new java.util.ArrayList<>();
        for (int[] point : points) {
            int pixel = bmp.getPixel(point[0], point[1]);
            if ((pixel >>> 24) > 128) {
                reds.add(Color.red(pixel));
                greens.add(Color.green(pixel));
                blues.add(Color.blue(pixel));
            }
        }
        if (reds.isEmpty()) {
            return Color.WHITE;
        }
        return Color.rgb(median(reds), median(greens), median(blues));
    }

    private static int median(java.util.List<Integer> values) {
        java.util.Collections.sort(values);
        return values.get(values.size() / 2);
    }

    /** Samsung squircle mask path (config_icon_mask) scaled to size. */
    private static Path squirclePath(int size) {
        Path path = null;
        try {
            Class<?> parser = Class.forName("android.util.PathParser");
            Method create = parser.getMethod("createPathFromPathData", String.class);
            path = (Path) create.invoke(null,
                    "M99,50C99,6.935,77.063,1,50,1C22.935,1,1,6.935,1,50"
                    + "c0,43.063,21.935,49,49,49C77.063,99,99,93.063,99,50z");
        } catch (Throwable ignored) {
        }
        if (path == null) {
            path = new Path();
            path.addRoundRect(new RectF(0, 0, 100, 100), 28, 28, Path.Direction.CW);
        }
        RectF bounds = new RectF();
        path.computeBounds(bounds, true);
        Matrix matrix = new Matrix();
        matrix.setScale(size / bounds.width(), size / bounds.height());
        matrix.postTranslate(-bounds.left * size / bounds.width(),
                -bounds.top * size / bounds.height());
        Path scaled = new Path();
        path.transform(matrix, scaled);
        return scaled;
    }

    /**
     * Replace the squircle border band baked into the artwork with pixels
     * sampled inward along the radius, so gradient/pattern continues
     * outward and the inner squircle outline disappears.
     */
    private static void removeSquircleOutline(Bitmap bmp) {
        int size = bmp.getWidth();
        android.graphics.Region outer = new android.graphics.Region();
        outer.setPath(scaledSquircle(size, 1.05f),
                new android.graphics.Region(0, 0, size, size));
        android.graphics.Region inner = new android.graphics.Region();
        inner.setPath(scaledSquircle(size, 0.90f),
                new android.graphics.Region(0, 0, size, size));
        int[] pixels = new int[size * size];
        bmp.getPixels(pixels, 0, size, 0, 0, size, size);
        // Blurred copy as fill source: gradient continues without
        // duplicating sharp artwork details into the border band.
        Bitmap small = Bitmap.createScaledBitmap(bmp,
                Math.max(8, size / 12), Math.max(8, size / 12), true);
        Bitmap blurred = Bitmap.createScaledBitmap(small, size, size, true);
        small.recycle();
        int[] src = new int[size * size];
        blurred.getPixels(src, 0, size, 0, 0, size, size);
        blurred.recycle();
        float center = size / 2f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!outer.contains(x, y) || inner.contains(x, y)) {
                    continue;
                }
                int sx = Math.round(center + (x - center) * 0.88f);
                int sy = Math.round(center + (y - center) * 0.88f);
                sx = Math.max(0, Math.min(size - 1, sx));
                sy = Math.max(0, Math.min(size - 1, sy));
                pixels[y * size + x] = src[sy * size + sx];
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size);
    }

    private static void recolorSquircleBand(Bitmap bmp, int plateColor) {
        int size = bmp.getWidth();
        android.graphics.Region outer = new android.graphics.Region();
        outer.setPath(scaledSquircle(size, 1.03f),
                new android.graphics.Region(0, 0, size, size));
        android.graphics.Region inner = new android.graphics.Region();
        inner.setPath(scaledSquircle(size, 0.955f),
                new android.graphics.Region(0, 0, size, size));
        int[] pixels = new int[size * size];
        bmp.getPixels(pixels, 0, size, 0, 0, size, size);
        int pr = Color.red(plateColor);
        int pg = Color.green(plateColor);
        int pb = Color.blue(plateColor);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (!outer.contains(x, y) || inner.contains(x, y)) {
                    continue;
                }
                int pixel = pixels[y * size + x];
                if ((pixel >>> 24) == 0) {
                    continue;
                }
                int dr = Color.red(pixel) - pr;
                int dg = Color.green(pixel) - pg;
                int db = Color.blue(pixel) - pb;
                if (dr * dr + dg * dg + db * db < 120 * 120) {
                    pixels[y * size + x] = plateColor;
                }
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size);
    }

    private static Path scaledSquircle(int size, float factor) {
        Path base = squirclePath(size);
        Matrix matrix = new Matrix();
        matrix.setScale(factor, factor, size / 2f, size / 2f);
        Path scaled = new Path();
        base.transform(matrix, scaled);
        return scaled;
    }

    /** Fill low-alpha pixels with the nearest opaque pixel in the same row. */
    private static void extendEdges(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] pixels = new int[w * h];
        bmp.getPixels(pixels, 0, w, 0, 0, w, h);
        for (int y = 0; y < h; y++) {
            int first = -1;
            int last = -1;
            for (int x = 0; x < w; x++) {
                if ((pixels[y * w + x] >>> 24) >= 200) {
                    if (first < 0) first = x;
                    last = x;
                }
            }
            if (first < 0) continue;
            for (int x = 0; x < first; x++) {
                pixels[y * w + x] = pixels[y * w + first];
            }
            for (int x = last + 1; x < w; x++) {
                pixels[y * w + x] = pixels[y * w + last];
            }
        }
        for (int x = 0; x < w; x++) {
            int first = -1;
            int last = -1;
            for (int y = 0; y < h; y++) {
                if ((pixels[y * w + x] >>> 24) >= 200) {
                    if (first < 0) first = y;
                    last = y;
                }
            }
            if (first < 0) continue;
            for (int y = 0; y < first; y++) {
                pixels[y * w + x] = pixels[first * w + x];
            }
            for (int y = last + 1; y < h; y++) {
                pixels[y * w + x] = pixels[last * w + x];
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h);
    }

    private static boolean isGradientEdge(Bitmap bmp) {
        int w = bmp.getWidth();
        int inset = Math.max(4, w / 12);
        int[] samples = {
            bmp.getPixel(w / 4, inset), bmp.getPixel(w / 2, inset),
            bmp.getPixel(3 * w / 4, inset), bmp.getPixel(w / 4, w - inset),
            bmp.getPixel(w / 2, w - inset), bmp.getPixel(3 * w / 4, w - inset),
            bmp.getPixel(inset, w / 2), bmp.getPixel(w - inset, w / 2)
        };
        int minR = 255, maxR = 0, minG = 255, maxG = 0, minB = 255, maxB = 0;
        for (int pixel : samples) {
            if ((pixel >>> 24) <= 128) continue;
            minR = Math.min(minR, Color.red(pixel));
            maxR = Math.max(maxR, Color.red(pixel));
            minG = Math.min(minG, Color.green(pixel));
            maxG = Math.max(maxG, Color.green(pixel));
            minB = Math.min(minB, Color.blue(pixel));
            maxB = Math.max(maxB, Color.blue(pixel));
        }
        return (maxR - minR) + (maxG - minG) + (maxB - minB) > 120;
    }

    private static void reconstructSquare(Bitmap bmp) {
        int size = bmp.getWidth();
        android.graphics.Region inside = new android.graphics.Region();
        inside.setPath(scaledSquircle(size, 0.99f),
                new android.graphics.Region(0, 0, size, size));
        int[] pixels = new int[size * size];
        bmp.getPixels(pixels, 0, size, 0, 0, size, size);
        int[] source = pixels.clone();
        float center = size / 2f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (inside.contains(x, y)
                        && (source[y * size + x] >>> 24) >= 200) {
                    continue;
                }
                // Walk toward the center until inside the plate.
                for (float t = 0.99f; t >= 0.60f; t -= 0.01f) {
                    int sx = Math.round(center + (x - center) * t);
                    int sy = Math.round(center + (y - center) * t);
                    sx = Math.max(0, Math.min(size - 1, sx));
                    sy = Math.max(0, Math.min(size - 1, sy));
                    if (inside.contains(sx, sy)
                            && (source[sy * size + sx] >>> 24) >= 200) {
                        pixels[y * size + x] = source[sy * size + sx];
                        break;
                    }
                }
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size);
    }

    private static boolean cornersTransparent(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int inset = Math.max(2, w / 32);
        int[] points = {
                bmp.getPixel(inset, inset),
                bmp.getPixel(w - 1 - inset, inset),
                bmp.getPixel(inset, h - 1 - inset),
                bmp.getPixel(w - 1 - inset, h - 1 - inset),
        };
        for (int pixel : points) {
            if ((pixel >>> 24) < 128) {
                return true;
            }
        }
        return false;
    }

    /** Bounding box of pixels with alpha > 128 (ignores soft shadows). */
    private static Rect alphaBounds(Bitmap bmp) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] pixels = new int[w * h];
        bmp.getPixels(pixels, 0, w, 0, 0, w, h);
        int left = w, top = h, right = -1, bottom = -1;
        for (int y = 0; y < h; y += 2) {
            int row = y * w;
            for (int x = 0; x < w; x += 2) {
                if ((pixels[row + x] >>> 24) > 128) {
                    if (x < left) left = x;
                    if (x > right) right = x;
                    if (y < top) top = y;
                    if (y > bottom) bottom = y;
                }
            }
        }
        if (right < 0) {
            return null;
        }
        return new Rect(left, top, right + 1, bottom + 1);
    }

    private Drawable renderClipped(Drawable drawable, Drawable originalForSize) {
        int size = outputSize(originalForSize);
        Bitmap src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas srcCanvas = new Canvas(src);
        Rect oldBounds = drawable.copyBounds();
        drawable.setBounds(0, 0, size, size);
        drawable.draw(srcCanvas);
        drawable.setBounds(oldBounds);
        return clipBitmap(src, size);
    }

    /** config_icon_mask path scaled (by its own bounds) to size x size. */
    private Path scaledMaskPath(int size) {
        Path base = maskPath();
        if (base == null) {
            return null;
        }
        RectF bounds = new RectF();
        base.computeBounds(bounds, true);
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return null;
        }
        Matrix matrix = new Matrix();
        matrix.setScale(size / bounds.width(), size / bounds.height());
        matrix.postTranslate(-bounds.left * size / bounds.width(),
                -bounds.top * size / bounds.height());
        Path scaled = new Path();
        base.transform(matrix, scaled);
        return scaled;
    }

    private Path maskPath() {
        float[] adj = ShapePaths.readAdjustParams();
        String shape = prefShape() + "|" + adj[0] + "," + adj[1] + ","
                + adj[2] + "," + adj[3];
        Path cached = maskPathCache;
        if (cached != null && shape.equals(maskShapeCache)) {
            return cached;
        }
        Path path = ShapePaths.forShape(prefShape());
        if (path == null) {
            try {
                Class<?> parser = Class.forName("android.util.PathParser");
                Method create = parser.getMethod("createPathFromPathData", String.class);
                path = (Path) create.invoke(null, CUSTOM_MASK_PATH);
            } catch (Throwable t) {
                dlog(Log.ERROR, TAG, "PathParser failed, using manual path", t);
            }
            if (path == null) {
                path = manualCustomMaskPath();
            }
        }
        path = ShapePaths.adjust(path, adj);
        maskPathCache = path;
        maskShapeCache = shape;
        return path;
    }

    /** CUSTOM_MASK_PATH built with Path primitives (PathParser fallback). */
    private static Path manualCustomMaskPath() {
        Path p = new Path();
        p.moveTo(10, 0);
        p.lineTo(74, 0);
        p.cubicTo(78, 0, 81, 1.5f, 83.5f, 4);
        p.lineTo(96, 16.5f);
        p.cubicTo(98.5f, 19, 100, 22, 100, 26);
        p.lineTo(100, 90);
        p.cubicTo(100, 95.5f, 95.5f, 100, 90, 100);
        p.lineTo(26, 100);
        p.cubicTo(22, 100, 19, 98.5f, 16.5f, 96);
        p.lineTo(4, 83.5f);
        p.cubicTo(1.5f, 81, 0, 78, 0, 74);
        p.lineTo(0, 10);
        p.cubicTo(0, 4.5f, 4.5f, 0, 10, 0);
        p.close();
        return p;
    }

    private String readMaskString() {
        String cached = maskStringCache;
        if (cached != null) {
            return cached;
        }
        String value = null;
        try {
            Resources system = Resources.getSystem();
            int id = system.getIdentifier("config_icon_mask", "string", "android");
            if (id != 0) {
                value = system.getString(id);
            }
        } catch (Throwable t) {
            dlog(Log.ERROR, TAG, "read config_icon_mask failed", t);
        }
        maskStringCache = value != null ? value : "";
        return maskStringCache;
    }

    private static String packageNameFromArgs(java.util.List<Object> args) {
        for (Object arg : args) {
            if (arg instanceof LauncherActivityInfo) {
                try {
                    return ((LauncherActivityInfo) arg).getComponentName().getPackageName();
                } catch (Throwable ignored) {
                }
            } else if (arg instanceof ApplicationInfo) {
                return ((ApplicationInfo) arg).packageName;
            } else if (arg instanceof android.content.pm.ShortcutInfo) {
                return ((android.content.pm.ShortcutInfo) arg).getPackage();
            } else if (arg instanceof String
                    && ((String) arg).matches("[a-zA-Z][\\w]*(\\.[\\w]+)+")) {
                return (String) arg;
            }
        }
        return "?";
    }

    private static String className(Drawable d) {
        return d != null ? d.getClass().getName() : "null";
    }

    private static String maskBounds(AdaptiveIconDrawable aid) {
        try {
            RectF bounds = new RectF();
            aid.getIconMask().computeBounds(bounds, true);
            return bounds.toString();
        } catch (Throwable t) {
            return "error:" + t.getMessage();
        }
    }
}
