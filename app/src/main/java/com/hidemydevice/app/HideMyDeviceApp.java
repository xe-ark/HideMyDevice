package com.hidemydevice.app;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * Application entry point that binds to the libxposed service and relays bind/death events to UI
 * listeners on the main thread.
 */
public class HideMyDeviceApp extends Application {
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Consumer<XposedService>> LISTENERS =
            new CopyOnWriteArrayList<>();

    private static volatile XposedService xposedService;

    @Override
    public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(@NonNull XposedService service) {
                xposedService = service;
                notifyListeners(service);
            }

            @Override
            public void onServiceDied(@NonNull XposedService service) {
                if (xposedService == service) {
                    xposedService = null;
                }
                notifyListeners(null);
            }
        });
    }

    @Nullable
    static XposedService getXposedService() {
        return xposedService;
    }

    static void addServiceListener(@NonNull Consumer<XposedService> listener) {
        LISTENERS.addIfAbsent(listener);
    }

    static void removeServiceListener(@NonNull Consumer<XposedService> listener) {
        LISTENERS.remove(listener);
    }

    private static void notifyListeners(@Nullable XposedService service) {
        MAIN_HANDLER.post(() -> {
            for (Consumer<XposedService> listener : LISTENERS) {
                listener.accept(service);
            }
        });
    }
}
