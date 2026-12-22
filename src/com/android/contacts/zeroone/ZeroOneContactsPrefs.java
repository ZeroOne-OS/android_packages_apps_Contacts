/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.HashSet;
import java.util.Set;

/**
 * SharedPreferences store for ZeroOne Contacts 2.0 visual variants and smart utilities.
 */
public final class ZeroOneContactsPrefs {

    private static final String PREFS_NAME = "zeroone_contacts_prefs";

    public static final int STYLE_EXPRESSIVE = 0;
    public static final int STYLE_SOFT_DEPTH = 1;

    private static final String KEY_UI_STYLE = "ui_style";
    private static final String KEY_SIM_PREFIX = "pref_sim_";
    private static final String KEY_KEPT_APART = "zo_kept_apart";
    private static final String KEY_MONTHLY_BACKUP = "zo_monthly_backup";
    private static final String KEY_LAST_BACKUP = "zo_last_backup";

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

    /** Numbers whose contacts are different people, as the user said. */
    public static Set<String> getKeptApart(Context context) {
        Set<String> kept = prefs(context).getStringSet(KEY_KEPT_APART, null);
        return kept == null ? new HashSet<>() : new HashSet<>(kept);
    }

    public static void keepApart(Context context, String key) {
        Set<String> kept = getKeptApart(context);
        kept.add(key);
        prefs(context).edit().putStringSet(KEY_KEPT_APART, kept).apply();
    }

    public static boolean isMonthlyBackup(Context context) {
        return prefs(context).getBoolean(KEY_MONTHLY_BACKUP, false);
    }

    public static void setMonthlyBackup(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_MONTHLY_BACKUP, on).apply();
    }

    /** When the contacts were last written to a file, or 0. */
    public static long getLastBackup(Context context) {
        return prefs(context).getLong(KEY_LAST_BACKUP, 0L);
    }

    public static void setLastBackup(Context context, long time) {
        prefs(context).edit().putLong(KEY_LAST_BACKUP, time).apply();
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
