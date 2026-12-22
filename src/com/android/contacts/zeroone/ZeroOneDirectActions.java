/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.android.contacts.R;

import java.util.List;
import java.util.Locale;

/**
 * Direct ZeroOne Suite & messenger actions (Call with preferred SIM, SMS, WhatsApp, Telegram)
 * and numbers as they are written abroad.
 */
public final class ZeroOneDirectActions {

    private ZeroOneDirectActions() {}

    /**
     * The number as it is written abroad, going by the country of the SIM, or null when it has a
     * country code already or is not a full number (service and emergency numbers).
     */
    public static String toInternational(Context context, String raw) {
        if (TextUtils.isEmpty(raw)) return null;
        String number = PhoneNumberUtils.stripSeparators(raw.trim());
        if (number.startsWith("+") || number.startsWith("00") || extractDigits(number).length() < 7
                || !PhoneNumberUtils.isGlobalPhoneNumber(number)) {
            return null;
        }
        String country = country(context);
        // Null for anything that is not a possible number in that country
        return country == null ? null
                : PhoneNumberUtils.formatNumberToE164(number, country);
    }

    private static String country(Context context) {
        TelephonyManager telephony = context.getSystemService(TelephonyManager.class);
        if (telephony == null) return null;
        String country = telephony.getSimCountryIso();
        if (TextUtils.isEmpty(country)) country = telephony.getNetworkCountryIso();
        return TextUtils.isEmpty(country) ? null : country.toUpperCase(Locale.ROOT);
    }

    public static String toInternationalDigits(Context context, String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String international = toInternational(context, raw);
        return extractDigits(international != null ? international : raw);
    }

    public static String extractDigits(String input) {
        if (TextUtils.isEmpty(input)) return "";
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        return sb.toString();
    }

    public static void placeCall(Context context, String phoneNumber) {
        if (TextUtils.isEmpty(phoneNumber)) return;
        int simSlot = ZeroOneContactsPrefs.getPreferredSimSlot(context, phoneNumber);
        boolean canCall = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE)
                == PackageManager.PERMISSION_GRANTED;
        Intent intent = new Intent(canCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL,
                Uri.fromParts("tel", phoneNumber, null));
        if (simSlot >= 0) {
            PhoneAccountHandle handle = resolveSimAccountHandle(context, simSlot);
            if (handle != null) {
                intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle);
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(context, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
        }
    }

    public static void openSms(Context context, String phoneNumber) {
        if (TextUtils.isEmpty(phoneNumber)) return;
        Intent intent = new Intent(Intent.ACTION_SENDTO,
                Uri.fromParts("smsto", phoneNumber, null));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(context, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
        }
    }

    public static void openWhatsApp(Context context, String phoneNumber) {
        String digits = toInternationalDigits(context, phoneNumber);
        if (digits.length() < 6) {
            Toast.makeText(context, R.string.zo_no_phone_number, Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri = Uri.parse("https://wa.me/" + digits);
        if (tryLaunchWithPackage(context, uri, "com.whatsapp")) return;
        if (tryLaunchWithPackage(context, uri, "com.whatsapp.w4b")) return;
        Intent fallback = new Intent(Intent.ACTION_VIEW, uri);
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(fallback);
        } catch (Exception e) {
            Toast.makeText(context, R.string.zo_whatsapp_not_installed, Toast.LENGTH_SHORT).show();
        }
    }

    public static void openTelegram(Context context, String phoneNumber) {
        String digits = toInternationalDigits(context, phoneNumber);
        if (digits.length() < 6) {
            Toast.makeText(context, R.string.zo_no_phone_number, Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri = Uri.parse("https://t.me/+" + digits);
        if (tryLaunchWithPackage(context, uri, "org.telegram.messenger")) return;
        if (tryLaunchWithPackage(context, uri, "org.telegram.messenger.web")) return;
        if (tryLaunchWithPackage(context, uri, "org.thunderdog.challegram")) return;
        Intent fallback = new Intent(Intent.ACTION_VIEW, uri);
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(fallback);
        } catch (Exception e) {
            Toast.makeText(context, R.string.zo_telegram_not_installed, Toast.LENGTH_SHORT).show();
        }
    }

    private static boolean tryLaunchWithPackage(Context context, Uri uri, String pkg) {
        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
        intent.setPackage(pkg);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (intent.resolveActivity(context.getPackageManager()) != null) {
            try {
                context.startActivity(intent);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }
        return false;
    }

    private static PhoneAccountHandle resolveSimAccountHandle(Context context, int slotIndex) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        try {
            TelecomManager tm = (TelecomManager) context.getSystemService(Context.TELECOM_SERVICE);
            if (tm == null) return null;
            List<PhoneAccountHandle> accounts = tm.getCallCapablePhoneAccounts();
            if (accounts != null && slotIndex >= 0 && slotIndex < accounts.size()) {
                return accounts.get(slotIndex);
            }
        } catch (Exception ignored) {
            // Fall back to system default SIM selection
        }
        return null;
    }
}
