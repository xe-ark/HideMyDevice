package com.hidemydevice.app;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.bluetooth.BluetoothAdapter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.location.Location;
import android.location.LocationManager;
import android.media.MediaDrm;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Xposed entry point (see META-INF/xposed/java_init.list). Runs inside every app selected in the
 * module scope.
 */
public class Hook extends XposedModule {
    private static final String TAG = "HideMyDevice";
    private static final String ADVERTISING_INFO_CLASS =
            "com.google.android.gms.ads.identifier.AdvertisingIdClient$Info";
    private static final String PACKAGE_MANAGER_CLASS = "android.app.ApplicationPackageManager";
    private static final String PLAY_STORE = "com.android.vending";

    private static final AtomicBoolean installed = new AtomicBoolean();
    private static final Random SENSOR_RANDOM = new Random();

    public Hook() {
    }

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        String packageName = param.getPackageName();
        if (Prefs.PACKAGE.equals(packageName) || "android".equals(packageName)) {
            return;
        }
        if (!installed.compareAndSet(false, true)) {
            return;
        }

        SharedPreferences prefs;
        try {
            prefs = getRemotePreferences(Prefs.NAME);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "cannot get remote preferences in " + packageName, t);
            return;
        }
        if (!prefs.getBoolean(Prefs.ENABLED, true)) {
            return;
        }

        Map<Field, String> values = load(prefs);

        // Every hook installer below swallows its own failures: one unsupported API on one Android
        // version must not stop the rest of the module from being applied.
        hookTelephony(values);
        hookBuild(values);
        hookNetwork(values);
        hookSettings(values);
        hookMediaDrm(values);
        hookAdvertisingId(values, param.getClassLoader());

        hookVpnHiding(prefs);
        hookDeveloperMode(prefs);
        hookPlayStoreInstaller(prefs);
        hookKeyboards(values);
        hookLanScan(prefs);
        hookWifiScans(prefs);
        hookGeoLocationTimezone(values);
        hookAccounts(values);
        hookHiddenApps(values);
        hookSensors(prefs);
        hookProxy(prefs, values);
    }

    private static Map<Field, String> load(SharedPreferences prefs) {
        Map<Field, String> fresh =
                prefs.getBoolean(Prefs.RANDOM_EACH_LAUNCH, false) ? Randomizer.all() : null;
        Map<Field, String> values = new EnumMap<>(Field.class);
        for (Field field : Field.values()) {
            String value = Prefs.string(prefs, field.key);
            if (value.isEmpty()) {
                continue;
            }
            // Randomising per launch only applies to identifiers. A re-rolled proxy address or
            // hide list would just break the feature the user configured.
            String replacement = fresh != null && field.randomizable ? fresh.get(field) : null;
            values.put(field, replacement != null ? replacement : value);
        }
        return values;
    }

    private void hookTelephony(Map<Field, String> v) {
        Class<?> tm = TelephonyManager.class;
        constant(tm, "getDeviceId", v.get(Field.IMEI));
        constant(tm, "getImei", v.get(Field.IMEI));

        constant(tm, "getSimSerialNumber", v.get(Field.SIM_SERIAL));
        constant(SubscriptionInfo.class, "getIccId", v.get(Field.SIM_SERIAL));

        constant(tm, "getSubscriberId", v.get(Field.SUB_ID));

        constant(tm, "getLine1Number", v.get(Field.MOBILE_NO));
        constant(SubscriptionInfo.class, "getNumber", v.get(Field.MOBILE_NO));
        constant(SubscriptionManager.class, "getPhoneNumber", v.get(Field.MOBILE_NO));

        constant(tm, "getSimOperator", v.get(Field.SIM_OPERATOR));
        constant(tm, "getSimOperatorNumeric", v.get(Field.SIM_OPERATOR));
        constant(tm, "getNetworkOperator", v.get(Field.SIM_OPERATOR));
        constant(tm, "getNetworkOperatorForPhone", v.get(Field.SIM_OPERATOR));

        constant(tm, "getSimOperatorName", v.get(Field.SIM_OPERATOR_NAME));
        constant(tm, "getNetworkOperatorName", v.get(Field.SIM_OPERATOR_NAME));
        constant(tm, "getSimCarrierIdName", v.get(Field.SIM_OPERATOR_NAME));
        constant(tm, "getSimSpecificCarrierIdName", v.get(Field.SIM_OPERATOR_NAME));
        constant(SubscriptionInfo.class, "getCarrierName", v.get(Field.SIM_OPERATOR_NAME));
        constant(SubscriptionInfo.class, "getDisplayName", v.get(Field.SIM_OPERATOR_NAME));

        constant(SubscriptionInfo.class, "getCountryIso", v.get(Field.SIM_COUNTRY));
        constant(tm, "getSimCountryIso", v.get(Field.SIM_COUNTRY));
        constant(tm, "getSimCountryIsoForPhone", v.get(Field.SIM_COUNTRY));
        constant(tm, "getNetworkCountryIso", v.get(Field.SIM_COUNTRY));
        constant(tm, "getNetworkCountryIsoForPhone", v.get(Field.SIM_COUNTRY));
    }

    private void hookBuild(Map<Field, String> v) {
        setBuildField("BRAND", v.get(Field.BRAND));
        setBuildField("MANUFACTURER", v.get(Field.MANUFACTURER));
        setBuildField("MODEL", v.get(Field.MODEL));
        setBuildField("DEVICE", v.get(Field.DEVICE));
        setBuildField("PRODUCT", v.get(Field.PRODUCT));
        setBuildField("BOARD", v.get(Field.BOARD));
        setBuildField("HARDWARE", v.get(Field.HARDWARE));
        setBuildField("BOOTLOADER", v.get(Field.BOOTLOADER));
        setBuildField("ID", v.get(Field.BUILD_ID));
        setBuildField("FINGERPRINT", v.get(Field.FINGERPRINT));
        setVersionField("INCREMENTAL", v.get(Field.BUILD_INCREMENTAL));
        setVersionField("SECURITY_PATCH", v.get(Field.SECURITY_PATCH));

        String serial = v.get(Field.HARDWARE_ID);
        if (serial != null) {
            setBuildField("SERIAL", serial);
            constant(Build.class, "getSerial", serial);
        }
        hookSystemProperties(v, serial);
    }

    /**
     * The {@code ro.*} properties behind the {@link Build} fields. Setting the Java constants alone
     * is not enough: plenty of detection reads the properties directly, and an app that finds
     * {@code ro.product.model} disagreeing with {@code Build.MODEL} has learnt more than if neither
     * had been touched.
     *
     * <p>Partition-qualified aliases ({@code ro.product.vendor.model}, {@code .system.},
     * {@code .odm.}, {@code .vendor_dlkm.} and friends) are matched by suffix so a new partition
     * prefix on a future release does not quietly leak the real value.
     */
    private void hookSystemProperties(Map<Field, String> v, String serial) {
        Map<String, String> exact = new HashMap<>();
        Map<String, String> productSuffix = new HashMap<>();

        put(productSuffix, "brand", v.get(Field.BRAND));
        put(productSuffix, "manufacturer", v.get(Field.MANUFACTURER));
        put(productSuffix, "model", v.get(Field.MODEL));
        put(productSuffix, "device", v.get(Field.DEVICE));
        put(productSuffix, "name", v.get(Field.PRODUCT));
        put(productSuffix, "board", v.get(Field.BOARD));

        put(exact, "ro.product.board", v.get(Field.BOARD));
        put(exact, "ro.board.platform", v.get(Field.BOARD));
        put(exact, "ro.hardware", v.get(Field.HARDWARE));
        put(exact, "ro.boot.hardware", v.get(Field.HARDWARE));
        put(exact, "ro.bootloader", v.get(Field.BOOTLOADER));
        put(exact, "ro.boot.bootloader", v.get(Field.BOOTLOADER));
        put(exact, "ro.build.id", v.get(Field.BUILD_ID));
        put(exact, "ro.build.display.id", v.get(Field.BUILD_ID));
        put(exact, "ro.build.version.incremental", v.get(Field.BUILD_INCREMENTAL));
        put(exact, "ro.build.version.security_patch", v.get(Field.SECURITY_PATCH));
        put(exact, "ro.vendor.build.security_patch", v.get(Field.SECURITY_PATCH));
        put(exact, "ro.serialno", serial);
        put(exact, "ro.boot.serialno", serial);

        String fingerprint = v.get(Field.FINGERPRINT);
        if (fingerprint != null) {
            for (String key : new String[]{"ro.build.fingerprint", "ro.vendor.build.fingerprint",
                    "ro.system.build.fingerprint", "ro.odm.build.fingerprint",
                    "ro.product.build.fingerprint", "ro.bootimage.build.fingerprint"}) {
                exact.put(key, fingerprint);
            }
        }
        if (exact.isEmpty() && productSuffix.isEmpty()) {
            return;
        }

        Class<?> systemProperties = findClassIfExists("android.os.SystemProperties", null);
        if (systemProperties == null) {
            log(Log.WARN, TAG, "no android.os.SystemProperties");
            return;
        }
        hookAll(systemProperties, "get", chain -> {
            List<Object> args = chain.getArgs();
            if (!args.isEmpty() && args.get(0) instanceof String) {
                String key = (String) args.get(0);
                String value = exact.get(key);
                if (value == null && key.startsWith("ro.product.")) {
                    value = productSuffix.get(key.substring(key.lastIndexOf('.') + 1));
                }
                if (value != null) {
                    return value;
                }
            }
            return chain.proceed();
        });
    }

    private static void put(Map<String, String> target, String key, String value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private void setVersionField(String name, String value) {
        if (value == null) {
            return;
        }
        try {
            setStaticObjectField(Build.VERSION.class, name, value);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Build.VERSION." + name, t);
        }
    }

    private void setBuildField(String name, String value) {
        if (value == null) {
            return;
        }
        try {
            setStaticObjectField(Build.class, name, value);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Build." + name, t);
        }
    }

    private void hookNetwork(Map<Field, String> v) {
        constant(WifiInfo.class, "getMacAddress", v.get(Field.WIFI_MAC));
        constant(WifiInfo.class, "getBSSID", v.get(Field.BSSID));
        String ssid = v.get(Field.SSID);
        constant(WifiInfo.class, "getSSID", ssid == null ? null : "\"" + ssid + "\"");
        constant(BluetoothAdapter.class, "getAddress", v.get(Field.BT_MAC));

        byte[] wifiMac = macBytes(v.get(Field.WIFI_MAC));
        if (wifiMac != null) {
            hookAll(NetworkInterface.class, "getHardwareAddress", chain -> {
                NetworkInterface ni = (NetworkInterface) chain.getThisObject();
                if (ni != null && "wlan0".equals(ni.getName())) {
                    return wifiMac.clone();
                }
                return chain.proceed();
            });
        }
    }

    private void hookSettings(Map<Field, String> v) {
        String androidId = v.get(Field.ANDROID_ID);
        String btMac = v.get(Field.BT_MAC);
        String defaultIme = v.get(Field.DEFAULT_KEYBOARD_ID);

        XposedInterface.Hooker hooker = chain -> {
            List<Object> args = chain.getArgs();
            if (args.size() >= 2) {
                Object name = args.get(1);
                if (androidId != null && Settings.Secure.ANDROID_ID.equals(name)) {
                    return androidId;
                } else if (btMac != null && "bluetooth_address".equals(name)) {
                    return btMac;
                } else if (defaultIme != null && Settings.Secure.DEFAULT_INPUT_METHOD.equals(name)) {
                    return defaultIme;
                }
            }
            return chain.proceed();
        };

        if (hookAll(Settings.Secure.class, "getStringForUser", hooker) == 0) {
            hookAll(Settings.Secure.class, "getString", hooker);
        }
    }

    private void hookMediaDrm(Map<Field, String> v) {
        byte[] id = hexBytes(v.get(Field.MEDIA_DRM));
        if (id == null) {
            return;
        }
        hookAll(MediaDrm.class, "getPropertyByteArray", chain -> {
            List<Object> args = chain.getArgs();
            if (!args.isEmpty() && MediaDrm.PROPERTY_DEVICE_UNIQUE_ID.equals(args.get(0))) {
                return id.clone();
            }
            return chain.proceed();
        });
    }

    private void hookAdvertisingId(Map<Field, String> v, ClassLoader appClassLoader) {
        String id = v.get(Field.ADVERTISING_ID);
        if (id == null) {
            return;
        }
        Class<?> info = findClassIfExists(ADVERTISING_INFO_CLASS, appClassLoader);
        if (info != null) {
            constant(info, "getId", id);
        }
    }

    private void hookVpnHiding(SharedPreferences prefs) {
        if (!prefs.getBoolean(Prefs.HIDE_VPN, false)) {
            return;
        }
        hookAll(ConnectivityManager.class, "getNetworkCapabilities", chain -> {
            NetworkCapabilities nc = (NetworkCapabilities) chain.proceed();
            if (nc == null) {
                return null;
            }
            try {
                invokeMethod(nc, "removeTransportType",
                        new Class<?>[]{int.class}, NetworkCapabilities.TRANSPORT_VPN);
                invokeMethod(nc, "addCapability",
                        new Class<?>[]{int.class}, NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
            } catch (Throwable ignored) {
            }
            return nc;
        });

        hookAll(NetworkInterface.class, "getNetworkInterfaces", chain -> {
            Object result = chain.proceed();
            if (result == null) {
                return null;
            }
            @SuppressWarnings("unchecked")
            Enumeration<NetworkInterface> enumeration = (Enumeration<NetworkInterface>) result;
            List<NetworkInterface> kept = new ArrayList<>();
            for (NetworkInterface ni : Collections.list(enumeration)) {
                if (!isTunnel(ni.getName())) {
                    kept.add(ni);
                }
            }
            return Collections.enumeration(kept);
        });
    }

    private static boolean isTunnel(String interfaceName) {
        String name = interfaceName.toLowerCase(Locale.ROOT);
        return name.startsWith("tun") || name.startsWith("ppp")
                || name.startsWith("wg") || name.startsWith("tap");
    }

    private void hookDeveloperMode(SharedPreferences prefs) {
        if (!prefs.getBoolean(Prefs.HIDE_DEV_MODE, false)) {
            return;
        }
        XposedInterface.Hooker hooker = chain -> {
            List<Object> args = chain.getArgs();
            if (args.size() >= 2) {
                String name = String.valueOf(args.get(1));
                if (Settings.Global.DEVELOPMENT_SETTINGS_ENABLED.equals(name)
                        || Settings.Global.ADB_ENABLED.equals(name)
                        || "adb_wifi_enabled".equals(name)) {
                    return chain.getExecutable().getName().startsWith("getInt") ? (Object) 0 : "0";
                }
            }
            return chain.proceed();
        };
        // The *ForUser variants are what the framework actually routes to on recent releases; the
        // plain ones remain for older ones and for apps that reflect into them directly.
        hookAll(Settings.Global.class, "getInt", hooker);
        hookAll(Settings.Global.class, "getIntForUser", hooker);
        hookAll(Settings.Global.class, "getString", hooker);
        hookAll(Settings.Global.class, "getStringForUser", hooker);
    }

    private void hookPlayStoreInstaller(SharedPreferences prefs) {
        if (!prefs.getBoolean(Prefs.SPOOF_PLAY_STORE, false)) {
            return;
        }
        Class<?> pm = findClassIfExists(PACKAGE_MANAGER_CLASS, null);
        if (pm == null) {
            log(Log.WARN, TAG, "no " + PACKAGE_MANAGER_CLASS);
            return;
        }
        hookAll(pm, "getInstallerPackageName", chain -> PLAY_STORE);

        // Deprecated since API 30. An app that asks getInstallSourceInfo() instead still sees the
        // real installer unless its fields are rewritten too, which makes the spoof trivial to spot.
        hookAll(pm, "getInstallSourceInfo", chain -> {
            Object info = chain.proceed();
            if (info == null) {
                return null;
            }
            for (String field : new String[]{
                    "mInitiatingPackageName", "mInstallingPackageName", "mOriginatingPackageName",
                    "mUpdateOwnerPackageName"}) {
                try {
                    setObjectField(info, field, PLAY_STORE);
                } catch (Throwable ignored) {
                    // Field names differ between releases; set the ones that exist.
                }
            }
            return info;
        });
    }

    private void hookKeyboards(Map<Field, String> v) {
        Set<String> hidden = csv(v.get(Field.HIDDEN_KEYBOARDS));
        if (hidden.isEmpty()) {
            return;
        }
        XposedInterface.Hooker hooker = chain -> {
            @SuppressWarnings("unchecked")
            List<InputMethodInfo> list = (List<InputMethodInfo>) chain.proceed();
            if (list == null) {
                return null;
            }
            List<InputMethodInfo> kept = new ArrayList<>();
            for (InputMethodInfo info : list) {
                if (!hidden.contains(info.getPackageName())) {
                    kept.add(info);
                }
            }
            return kept;
        };
        hookAll(InputMethodManager.class, "getInputMethodList", hooker);
        hookAll(InputMethodManager.class, "getEnabledInputMethodList", hooker);
    }

    private void hookLanScan(SharedPreferences prefs) {
        if (!prefs.getBoolean(Prefs.SPOOF_LAN_SCAN, false)) {
            return;
        }
        // Loopback is deliberately left alone: apps run their own local servers on it (WebView
        // proxies, media servers), and blocking those breaks the app rather than hiding anything.
        hookAll(InetAddress.class, "isReachable", chain -> {
            InetAddress address = (InetAddress) chain.getThisObject();
            if (address != null && address.isSiteLocalAddress()) {
                return false;
            }
            return chain.proceed();
        });

        hookAll(Socket.class, "connect", chain -> {
            List<Object> args = chain.getArgs();
            if (!args.isEmpty() && args.get(0) instanceof InetSocketAddress) {
                InetAddress address = ((InetSocketAddress) args.get(0)).getAddress();
                if (address != null && address.isSiteLocalAddress()) {
                    throw new SocketTimeoutException("Connection timed out");
                }
            }
            return chain.proceed();
        });
    }

    private void hookWifiScans(SharedPreferences prefs) {
        if (!prefs.getBoolean(Prefs.SPOOF_WIFI_SCANS, false)) {
            return;
        }
        // An empty list is what the platform itself returns without location permission, so it is
        // the one plausible answer available; fabricating ScanResults would not survive inspection.
        hookAll(WifiManager.class, "getScanResults", chain -> new ArrayList<ScanResult>());
    }

    private void hookGeoLocationTimezone(Map<Field, String> v) {
        String zoneId = v.get(Field.TIMEZONE);
        if (zoneId != null) {
            TimeZone zone = TimeZone.getTimeZone(zoneId);
            if (!zone.getID().equalsIgnoreCase(zoneId)) {
                // getTimeZone falls back to GMT for an unknown id rather than failing, which would
                // silently put the app in UTC.
                log(Log.WARN, TAG, "unknown timezone " + zoneId);
            } else {
                try {
                    TimeZone.setDefault(zone);
                    // getDefault() is specified to hand back a copy; sharing one instance lets an
                    // app that calls setRawOffset on it corrupt every other caller's zone.
                    hookAll(TimeZone.class, "getDefault", chain -> zone.clone());
                } catch (Throwable t) {
                    log(Log.WARN, TAG, "hookTimezone", t);
                }
            }
        }

        hookRegion(v.get(Field.REGION));

        hookLocation(v.get(Field.LATITUDE), v.get(Field.LONGITUDE));
    }

    /**
     * Reports {@code region} as the country of {@link Locale#getDefault()}, keeping whatever
     * language the device is really set to: forcing the language as well would change the whole app
     * UI, which is both visible to the user and a louder signal than the country it hides.
     *
     * <p>This has to be a hook rather than a {@link Locale#setDefault} call. The framework applies
     * the app's own configuration in {@code ActivityThread.handleBindApplication}, which runs after
     * this one and resets the default, so a value set here would simply be overwritten.
     */
    private void hookRegion(String region) {
        if (region == null) {
            return;
        }
        String country = region.toUpperCase(Locale.ROOT);
        // getDefault() is called from String.format, toLowerCase and most of the formatting
        // classes, so the callback has to stay cheap. It normally hands back the same instance
        // every time, so remembering the last one seen avoids rebuilding the spoofed locale.
        AtomicReference<Locale[]> memo = new AtomicReference<>();
        hookAll(Locale.class, "getDefault", chain -> {
            Locale real = (Locale) chain.proceed();
            if (real == null || country.equals(real.getCountry())) {
                return real;
            }
            // The {real, spoofed} pair is published as one array so a caller on another
            // thread can never read one half against the other's language.
            Locale[] cached = memo.get();
            if (cached == null || cached[0] != real) {
                cached = new Locale[]{
                        real, new Locale(real.getLanguage(), country, real.getVariant())};
                memo.set(cached);
            }
            return cached[1];
        });
    }

    private void hookLocation(String latitude, String longitude) {
        if (latitude == null || longitude == null) {
            if (latitude != null || longitude != null) {
                log(Log.WARN, TAG, "latitude and longitude must both be set to spoof a position");
            }
            return;
        }
        final double lat;
        final double lng;
        try {
            lat = Double.parseDouble(latitude);
            lng = Double.parseDouble(longitude);
        } catch (NumberFormatException e) {
            log(Log.WARN, TAG, "bad coordinates " + latitude + "," + longitude);
            return;
        }

        hookAll(Location.class, "getLatitude", chain -> lat);
        hookAll(Location.class, "getLongitude", chain -> lng);

        hookAll(LocationManager.class, "getLastKnownLocation", chain -> {
            Location location = (Location) chain.proceed();
            if (location == null) {
                // A fix with no timestamp or accuracy is rejected as stale by most callers, so
                // the fabricated one has to look like it was taken just now.
                location = new Location(LocationManager.GPS_PROVIDER);
                location.setAccuracy(10f);
                location.setTime(System.currentTimeMillis());
                location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            }
            location.setLatitude(lat);
            location.setLongitude(lng);
            return location;
        });
    }

    private void hookAccounts(Map<Field, String> v) {
        Set<String> emails = csv(v.get(Field.VIRTUAL_GMAIL));
        if (emails.isEmpty()) {
            return;
        }
        final Account[] accounts;
        try {
            // new Account("", type) throws, so a stray comma in the list would otherwise take down
            // the hooked app rather than this hook.
            List<Account> list = new ArrayList<>();
            for (String email : emails) {
                list.add(new Account(email, "com.google"));
            }
            accounts = list.toArray(new Account[0]);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "hookAccounts", t);
            return;
        }

        hookAll(AccountManager.class, "getAccounts", chain -> accounts.clone());

        hookAll(AccountManager.class, "getAccountsByType", chain -> {
            List<Object> args = chain.getArgs();
            if (!args.isEmpty() && "com.google".equals(args.get(0))) {
                return accounts.clone();
            }
            return chain.proceed();
        });
    }

    private void hookHiddenApps(Map<Field, String> v) {
        Set<String> hidden = csv(v.get(Field.HIDDEN_APPS));
        // The module conceals itself whether or not a hide list was configured. A tool whose job is
        // concealment should not be the one package every scoped app can still enumerate.
        hidden.add(Prefs.PACKAGE);

        Class<?> pm = findClassIfExists(PACKAGE_MANAGER_CLASS, null);
        if (pm == null) {
            log(Log.WARN, TAG, "no " + PACKAGE_MANAGER_CLASS);
            return;
        }

        // Filtering the two list APIs is not enough on its own. Detection almost never enumerates;
        // it asks for the package it already suspects, so the by-name lookups have to fail the same
        // way they would for a package that genuinely is not installed.
        XposedInterface.Hooker notInstalled = chain -> {
            List<Object> args = chain.getArgs();
            if (!args.isEmpty() && args.get(0) instanceof String
                    && hidden.contains(args.get(0))) {
                throw new PackageManager.NameNotFoundException((String) args.get(0));
            }
            return chain.proceed();
        };
        // Only methods that declare NameNotFoundException; throwing it from one that does not
        // would surface as an UndeclaredThrowableException and be louder than the real answer.
        hookAll(pm, "getPackageInfo", notInstalled);
        hookAll(pm, "getPackageInfoAsUser", notInstalled);
        hookAll(pm, "getApplicationInfo", notInstalled);
        hookAll(pm, "getApplicationInfoAsUser", notInstalled);
        hookAll(pm, "getPackageUid", notInstalled);
        hookAll(pm, "getPackageUidAsUser", notInstalled);
        hookAll(pm, "getPackageGids", notInstalled);

        XposedInterface.Hooker noIntent = chain -> {
            List<Object> args = chain.getArgs();
            if (!args.isEmpty() && args.get(0) instanceof String
                    && hidden.contains(args.get(0))) {
                return null;
            }
            return chain.proceed();
        };
        hookAll(pm, "getLaunchIntentForPackage", noIntent);
        hookAll(pm, "getLeanbackLaunchIntentForPackage", noIntent);

        // An app that resolves an intent can discover a package without ever naming it.
        XposedInterface.Hooker filterResolveInfo = chain -> {
            Object result = chain.proceed();
            if (result instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> list = (List<Object>) result;
                List<Object> kept = new ArrayList<>();
                for (Object info : list) {
                    if (!hidden.contains(resolvedPackage(info))) {
                        kept.add(info);
                    }
                }
                return kept;
            } else if (result != null && hidden.contains(resolvedPackage(result))) {
                return null;
            }
            return result;
        };
        for (String name : new String[]{"queryIntentActivities", "queryIntentActivityOptions",
                "queryIntentServices", "queryBroadcastReceivers", "queryContentProviders",
                "resolveActivity", "resolveService", "resolveContentProvider"}) {
            hookAll(pm, name, filterResolveInfo);
        }

        hookAll(pm, "getPackagesForUid", chain -> {
            String[] packages = (String[]) chain.proceed();
            if (packages == null) {
                return null;
            }
            List<String> kept = new ArrayList<>();
            for (String name : packages) {
                if (!hidden.contains(name)) {
                    kept.add(name);
                }
            }
            return kept.isEmpty() ? null : kept.toArray(new String[0]);
        });

        hookAll(pm, "getInstalledPackages", chain -> {
            @SuppressWarnings("unchecked")
            List<PackageInfo> list = (List<PackageInfo>) chain.proceed();
            if (list == null) {
                return null;
            }
            List<PackageInfo> kept = new ArrayList<>();
            for (PackageInfo info : list) {
                if (!hidden.contains(info.packageName)) {
                    kept.add(info);
                }
            }
            return kept;
        });

        hookAll(pm, "getInstalledApplications", chain -> {
            @SuppressWarnings("unchecked")
            List<ApplicationInfo> list = (List<ApplicationInfo>) chain.proceed();
            if (list == null) {
                return null;
            }
            List<ApplicationInfo> kept = new ArrayList<>();
            for (ApplicationInfo info : list) {
                if (!hidden.contains(info.packageName)) {
                    kept.add(info);
                }
            }
            return kept;
        });
    }

    private void hookSensors(SharedPreferences prefs) {
        if (!prefs.getBoolean(Prefs.REALISTIC_SENSORS, false)) {
            return;
        }
        Class<?> queue = findClassIfExists(
                "android.hardware.SystemSensorManager$SensorEventQueue", null);
        if (queue == null) {
            log(Log.WARN, TAG, "no SensorEventQueue");
            return;
        }
        hookAll(queue, "dispatchSensorEvent", chain -> {
            List<Object> args = chain.getArgs();
            if (args.size() >= 2 && args.get(1) instanceof float[]) {
                float[] values = (float[]) args.get(1);
                for (int i = 0; i < values.length; i++) {
                    float value = values[i];
                    // Only perturb a reading that is already a varying measurement. Adding noise to
                    // an exact 0 or 1 would corrupt the step counter, proximity and trigger
                    // sensors, whose values are counts and flags rather than magnitudes.
                    if (value != 0f && value != 1f && !Float.isNaN(value) && !Float.isInfinite(value)) {
                        values[i] = value + (SENSOR_RANDOM.nextFloat() - 0.5f) * 0.02f;
                    }
                }
            }
            return chain.proceed();
        });
    }

    private void hookProxy(SharedPreferences prefs, Map<Field, String> v) {
        if (!prefs.getBoolean(Prefs.PROXY_ENABLED, false)) {
            return;
        }
        String host = v.get(Field.PROXY_HOST);
        if (host == null) {
            log(Log.WARN, TAG, "proxy enabled but no host set");
            return;
        }
        int port;
        try {
            port = Integer.parseInt(v.getOrDefault(Field.PROXY_PORT, "8080"));
        } catch (NumberFormatException e) {
            log(Log.WARN, TAG, "bad proxy port: " + v.get(Field.PROXY_PORT));
            return;
        }

        Proxy.Type type = "SOCKS".equalsIgnoreCase(v.get(Field.PROXY_TYPE))
                ? Proxy.Type.SOCKS : Proxy.Type.HTTP;
        List<Proxy> proxy =
                Collections.singletonList(new Proxy(type, InetSocketAddress.createUnresolved(host, port)));

        try {
            ProxySelector selector = new ProxySelector() {
                @Override
                public List<Proxy> select(URI uri) {
                    // Sending the app's own loopback and LAN traffic through an external proxy
                    // breaks it, so only route what actually leaves the device.
                    return isLocal(uri) ? Collections.singletonList(Proxy.NO_PROXY) : proxy;
                }

                @Override
                public void connectFailed(URI uri, SocketAddress address, java.io.IOException failure) {
                    log(Log.WARN, TAG, "proxy connect failed for " + uri, failure);
                }
            };
            ProxySelector.setDefault(selector);
            hookAll(ProxySelector.class, "getDefault", chain -> selector);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "hookProxy", t);
        }
    }

    private static boolean isLocal(URI uri) {
        String host = uri == null ? null : uri.getHost();
        if (host == null) {
            return true;
        }
        if ("localhost".equalsIgnoreCase(host) || host.startsWith("127.") || "::1".equals(host)) {
            return true;
        }
        return host.startsWith("10.") || host.startsWith("192.168.") || host.endsWith(".local");
    }

    /**
     * The package behind a {@link ResolveInfo}, {@link ProviderInfo} or the raw component info the
     * query APIs hand back, or null when it carries none.
     */
    private static String resolvedPackage(Object info) {
        if (info instanceof ResolveInfo) {
            ResolveInfo resolve = (ResolveInfo) info;
            if (resolve.activityInfo != null) {
                return resolve.activityInfo.packageName;
            }
            if (resolve.serviceInfo != null) {
                return resolve.serviceInfo.packageName;
            }
            if (resolve.providerInfo != null) {
                return resolve.providerInfo.packageName;
            }
        } else if (info instanceof ProviderInfo) {
            return ((ProviderInfo) info).packageName;
        } else if (info instanceof ComponentInfo) {
            return ((ComponentInfo) info).packageName;
        }
        return null;
    }

    /** The trimmed, non-empty entries of a comma-separated preference value. */
    private static Set<String> csv(String value) {
        Set<String> entries = new LinkedHashSet<>();
        if (value == null) {
            return entries;
        }
        for (String entry : value.split(",")) {
            String trimmed = entry.trim();
            if (!trimmed.isEmpty()) {
                entries.add(trimmed);
            }
        }
        return entries;
    }

    private void constant(Class<?> cls, String name, String value) {
        if (value == null) {
            return;
        }
        try {
            XposedInterface.Hooker hooker = chain -> value;
            for (Method method : cls.getDeclaredMethods()) {
                Class<?> type = method.getReturnType();
                if (method.getName().equals(name) && (type == String.class || type == CharSequence.class)
                        && !Modifier.isAbstract(method.getModifiers())) {
                    hook(method).intercept(hooker);
                }
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, cls.getName() + "." + name, t);
        }
    }

    private int hookAll(Class<?> cls, String name, XposedInterface.Hooker hooker) {
        int count = 0;
        try {
            for (Method method : cls.getDeclaredMethods()) {
                if (method.getName().equals(name) && !Modifier.isAbstract(method.getModifiers())) {
                    hook(method).intercept(hooker);
                    count++;
                }
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, cls.getName() + "." + name, t);
        }
        return count;
    }

    private static Class<?> findClassIfExists(String className, ClassLoader classLoader) {
        try {
            ClassLoader loader = classLoader != null ? classLoader : Hook.class.getClassLoader();
            return Class.forName(className, false, loader);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static java.lang.reflect.Field findField(Class<?> cls, String name)
            throws NoSuchFieldException {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(cls.getName() + "." + name);
    }

    private static void setStaticObjectField(Class<?> cls, String name, Object value)
            throws ReflectiveOperationException {
        findField(cls, name).set(null, value);
    }

    private static void setObjectField(Object target, String name, Object value)
            throws ReflectiveOperationException {
        findField(target.getClass(), name).set(target, value);
    }

    private static Object invokeMethod(
            Object target, String name, Class<?>[] paramTypes, Object... args)
            throws ReflectiveOperationException {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Method method = c.getDeclaredMethod(name, paramTypes);
                method.setAccessible(true);
                return method.invoke(target, args);
            } catch (NoSuchMethodException ignored) {
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + name);
    }

    private static byte[] macBytes(String mac) {
        return mac == null ? null : hexBytes(mac.replace(":", ""));
    }

    private static byte[] hexBytes(String hex) {
        if (hex == null || hex.isEmpty() || hex.length() % 2 != 0) {
            return null;
        }
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            int hi = Character.digit(hex.charAt(2 * i), 16);
            int lo = Character.digit(hex.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) {
                return null;
            }
            bytes[i] = (byte) (hi << 4 | lo);
        }
        return bytes;
    }
}
