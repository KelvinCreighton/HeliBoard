/*
 * Copyright (C) 2012 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package helium314.keyboard.latin.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.File;

import helium314.keyboard.latin.profiles.Profiles;

public final class DeviceProtectedUtils {

    static final String TAG = DeviceProtectedUtils.class.getSimpleName();
    private static SharedPreferences prefs;

    /** The settings of the current profile and those shared by all profiles, see {@link Profiles}. */
    public static synchronized SharedPreferences getSharedPreferences(final Context context) {
        if (prefs != null)
            return prefs;
        if (openPreferences(context, "").getAll() == null) {
            prefs = openPreferences(context, "");
            return prefs; // happens for compose previews
        }
        prefs = Profiles.INSTANCE.createPrefs(context);
        return prefs;
    }

    /** The settings of the first profile: this is where they were before there were profiles. */
    public static SharedPreferences getFirstProfilePreferences(final Context context) {
        final SharedPreferences prefs = openPreferences(context, "");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && prefs.getAll().isEmpty()) {
            Log.i(TAG, "Device encrypted storage is empty, copying values from credential encrypted storage");
            getDeviceProtectedContext(context).moveSharedPreferencesFrom(context, preferencesName(context, ""));
        }
        return prefs;
    }

    /** Preferences in device protected storage. Only for {@link Profiles}, everything else should use {@link #getSharedPreferences}. */
    public static SharedPreferences openPreferences(final Context context, final String suffix) {
        return getDeviceProtectedContext(context).getSharedPreferences(preferencesName(context, suffix), Context.MODE_PRIVATE);
    }

    @SuppressLint("ApplySharedPref") // the file is deleted right after
    public static void deletePreferences(final Context context, final String suffix) {
        openPreferences(context, suffix).edit().clear().commit();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            getDeviceProtectedContext(context).deleteSharedPreferences(preferencesName(context, suffix));
    }

    private static String preferencesName(final Context context, final String suffix) {
        // without suffix this is the default name, like in androidx.preference.PreferenceManager
        return context.getPackageName() + "_preferences" + suffix;
    }

    // keep this private to avoid accidental use of device protected context anywhere in the app
    private static Context getDeviceProtectedContext(final Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return context;
        final Context ctx = context.isDeviceProtectedStorage() ? context : context.createDeviceProtectedStorageContext();
        if (ctx == null) return context; // happens for compose previews
        else return ctx;
    }

    /** The files of the current profile that are needed before the device is unlocked. */
    public static File getFilesDir(final Context context) {
        return Profiles.INSTANCE.protectedFilesDir(context);
    }

    /** Files that don't belong to a profile. The first profile has its files there too. */
    public static File getGlobalFilesDir(final Context context) {
        return getDeviceProtectedContext(context).getFilesDir();
    }

    private DeviceProtectedUtils() {
        // This utility class is not publicly instantiable.
    }
}
