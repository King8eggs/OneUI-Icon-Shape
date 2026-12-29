package io.github.king8eggs.oneuiiconshape;

import android.app.Application;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * Registers the LSPosed service listener as early as possible.
 * The framework delivers its binder through XposedProvider when the
 * module app process starts; registering in Activity.onCreate can
 * miss that delivery, so it happens here in Application.onCreate.
 */
public final class App extends Application
        implements XposedServiceHelper.OnServiceListener {

    static volatile XposedService service;
    private static volatile XposedServiceHelper.OnServiceListener uiListener;

    static void setUiListener(XposedServiceHelper.OnServiceListener listener) {
        uiListener = listener;
        XposedService current = service;
        if (current != null && listener != null) {
            listener.onServiceBind(current);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(this);
    }

    @Override
    public void onServiceBind(XposedService boundService) {
        service = boundService;
        XposedServiceHelper.OnServiceListener listener = uiListener;
        if (listener != null) {
            listener.onServiceBind(boundService);
        }
    }

    @Override
    public void onServiceDied(XposedService deadService) {
        if (service == deadService) {
            service = null;
        }
        XposedServiceHelper.OnServiceListener listener = uiListener;
        if (listener != null) {
            listener.onServiceDied(deadService);
        }
    }
}
