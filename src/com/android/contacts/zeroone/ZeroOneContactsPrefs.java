/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

/**
 * SharedPreferences store for ZeroOne Contacts 2.0 visual variants and smart utilities.
 */
public final class ZeroOneContactsPrefs {

    private static final String PREFS_NAME = "zeroone_contacts_prefs";

    public static final int STYLE_EXPRESSIVE = 0;
    public static final int STYLE_SOFT_DEPTH = 1;

    private static final String KEY_UI_STYLE = "ui_style";
    private static final String KEY_AMOLED_DARK = "amoled_dark";
    private static final String KEY_SIM_PREFIX = "pref_sim_";
    private static final String KEY_COUNTRY_PREFIX = "country_prefix";

    private ZeroOneContactsPrefs() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static int getUiStyle(Context context) {
        int val = prefs(context).getInt(KEY_UI_STYLE, STYLE_EXPRESSIVE);
        return (val == STYLE_SOFT_DEPTH) ? STYLE_SOFT_DEPTH : STYLE_EXPRESSIVE;
    }

    public static boolean isSoftDepth(Context context) {
        return getUiStyle(context) == STYLE_SOFT_DEPTH;
    }

    public static void setUiStyle(Context context, int style) {
        int clamped = (style == STYLE_SOFT_DEPTH) ? STYLE_SOFT_DEPTH : STYLE_EXPRESSIVE;
        prefs(context).edit().putInt(KEY_UI_STYLE, clamped).apply();
    }

    public static int toggleUiStyle(Context context) {
        int next = isSoftDepth(context) ? STYLE_EXPRESSIVE : STYLE_SOFT_DEPTH;
        setUiStyle(context, next);
        return next;
    }

    public static boolean isAmoledDark(Context context) {
        return prefs(context).getBoolean(KEY_AMOLED_DARK, false);
    }

    public static void setAmoledDark(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_AMOLED_DARK, enabled).apply();
    }

    public static String getCountryPrefix(Context context) {
        return prefs(context).getString(KEY_COUNTRY_PREFIX, "+62");
    }

    public static void setCountryPrefix(Context context, String prefix) {
        if (TextUtils.isEmpty(prefix)) {
            prefix = "+62";
        }
        prefs(context).edit().putString(KEY_COUNTRY_PREFIX, prefix.trim()).apply();
    }

    /**
     * Preferred SIM slot index for a contact's number: -1 = Ask / Default, 0 = SIM 1, 1 = SIM 2.
     */
    public static int getPreferredSimSlot(Context context, String phoneNumber) {
        String key = normalizeKey(phoneNumber);
        if (key == null) return -1;
        return prefs(context).getInt(KEY_SIM_PREFIX + key, -1);
    }

    public static void setPreferredSimSlot(Context context, String phoneNumber, int slotIndex) {
        String key = normalizeKey(phoneNumber);
        if (key == null) return;
        if (slotIndex < 0) {
            prefs(context).edit().remove(KEY_SIM_PREFIX + key).apply();
        } else {
            prefs(context).edit().putInt(KEY_SIM_PREFIX + key, slotIndex).apply();
        }
    }

    private static String normalizeKey(String phoneNumber) {
        if (TextUtils.isEmpty(phoneNumber)) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < phoneNumber.length(); i++) {
            char c = phoneNumber.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        if (sb.length() < 5) return null;
        return sb.length() > 10 ? sb.substring(sb.length() - 10) : sb.toString();
    }
}
