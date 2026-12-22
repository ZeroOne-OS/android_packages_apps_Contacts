/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Contacts;
import android.text.TextUtils;
import android.view.ViewGroup;
import android.widget.Toast;

import com.android.contacts.R;

import org.zeroone.support.appstyle.ZeroOneSheet;
import org.zeroone.support.appstyle.ZeroOneUi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Calls or writes to a contact, and asks for the number first when there are several. */
public final class ZeroOneNumberChooser {

    private static final class Number {
        String number;
        String label;
        boolean preferred;
    }

    private ZeroOneNumberChooser() {}

    public static void start(Activity activity, Uri contactLookup, boolean call) {
        Context app = activity.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            List<Number> numbers = numbers(app, contactLookup);
            main.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (numbers.isEmpty()) {
                    Toast.makeText(activity, R.string.zo_no_phone_number, Toast.LENGTH_SHORT)
                            .show();
                } else if (numbers.size() == 1 || numbers.get(0).preferred) {
                    use(activity, numbers.get(0).number, call);
                } else {
                    ask(activity, numbers, call);
                }
            });
        }, "zo-numbers").start();
    }

    private static void use(Activity activity, String number, boolean call) {
        if (call) {
            ZeroOneDirectActions.placeCall(activity, number);
        } else {
            ZeroOneDirectActions.openSms(activity, number);
        }
    }

    private static void ask(Activity activity, List<Number> numbers, boolean call) {
        ZeroOneSheet sheet = new ZeroOneSheet(activity);
        sheet.addTitle(activity.getString(call ? R.string.zo_which_call : R.string.zo_which_write));
        for (Number number : numbers) {
            sheet.content().addView(ZeroOneUi.row(activity,
                    call ? R.drawable.ic_zo_call : R.drawable.ic_zo_message,
                    number.number, number.label, null, v -> {
                        sheet.close();
                        use(activity, number.number, call);
                    }));
        }
        sheet.show((ViewGroup) activity.getWindow().getDecorView(), null);
    }

    private static List<Number> numbers(Context context, Uri contactLookup) {
        Map<String, Number> found = new LinkedHashMap<>();
        try {
            Uri contact = Contacts.lookupContact(context.getContentResolver(), contactLookup);
            if (contact == null) return new ArrayList<>();
            try (Cursor c = context.getContentResolver().query(Phone.CONTENT_URI,
                    new String[] {Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.IS_SUPER_PRIMARY},
                    Phone.CONTACT_ID + "=?", new String[] {contact.getLastPathSegment()},
                    Phone.IS_SUPER_PRIMARY + " DESC, " + Phone.IS_PRIMARY + " DESC")) {
                while (c != null && c.moveToNext()) {
                    Number number = new Number();
                    number.number = c.getString(0);
                    if (TextUtils.isEmpty(number.number)) continue;
                    number.label = String.valueOf(Phone.getTypeLabel(
                            context.getResources(), c.getInt(1), c.getString(2)));
                    number.preferred = c.getInt(3) != 0;
                    // The same number from two accounts is one number
                    found.putIfAbsent(ZeroOneDirectActions.toInternationalDigits(
                            context, number.number), number);
                }
            }
        } catch (RuntimeException e) {
            android.util.Log.w("ZeroOneNumberChooser", "Reading the numbers failed", e);
        }
        return new ArrayList<>(found.values());
    }
}
