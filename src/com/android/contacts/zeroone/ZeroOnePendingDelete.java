/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract.Contacts;
import android.text.TextUtils;

import com.android.contacts.ContactSaveService;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Contacts that were deleted a moment ago, and can still come back. They are left out of the list
 * at once; the provider is told when the time for Undo is over, or when the user leaves.
 */
public final class ZeroOnePendingDelete {

    private static final long UNDO_MS = 6000L;

    /** Shows the list again after something was deleted or brought back. */
    public interface Listener {
        void onPendingDeleteChanged();
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Long> sIds = new ArrayList<>();
    private static final List<String> sNames = new ArrayList<>();
    private static Context sContext;
    private static Listener sListener;
    private static final Runnable FINISH = ZeroOnePendingDelete::commit;

    private ZeroOnePendingDelete() {}

    /** The screen that shows Undo. While there is none, deleting asks first. */
    public static void setListener(Listener listener) {
        sListener = listener;
    }

    public static Listener getListener() {
        return sListener;
    }

    public static boolean canUndo() {
        return sListener != null;
    }

    /** Deletes the contacts, with time to undo it. What was deleted before is final now. */
    public static void delete(Context context, Collection<Long> ids, Collection<String> names) {
        commit();
        sContext = context.getApplicationContext();
        sIds.addAll(ids);
        sNames.addAll(names);
        MAIN.postDelayed(FINISH, UNDO_MS);
        changed();
    }

    public static boolean isEmpty() {
        return sIds.isEmpty();
    }

    public static int count() {
        return sIds.size();
    }

    /** The name of the only contact that was deleted, or null. */
    public static String singleName() {
        return sIds.size() == 1 && sNames.size() == 1 && !TextUtils.isEmpty(sNames.get(0))
                ? sNames.get(0) : null;
    }

    public static void undo() {
        MAIN.removeCallbacks(FINISH);
        sIds.clear();
        sNames.clear();
        changed();
    }

    /** Tells the provider. The contacts stay out of the list until it has answered. */
    public static void commit() {
        MAIN.removeCallbacks(FINISH);
        if (sIds.isEmpty() || sContext == null) return;
        long[] ids = new long[sIds.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = sIds.get(i);
        Intent intent = ContactSaveService.createDeleteMultipleContactsIntent(
                sContext, ids, sNames.toArray(new String[0]));
        try {
            ContactSaveService.startService(sContext, intent);
        } catch (RuntimeException e) {
            // Not deleted, so they have to be seen again.
            undo();
            return;
        }
        List<Long> done = new ArrayList<>(sIds);
        MAIN.postDelayed(() -> {
            if (sIds.equals(done)) {
                sIds.clear();
                sNames.clear();
            }
        }, 1500L);
    }

    /** What the list has to leave out, as a part of a query, or null. */
    public static String selection() {
        return sIds.isEmpty() ? null
                : Contacts._ID + " NOT IN (" + TextUtils.join(",", sIds) + ")";
    }

    private static void changed() {
        if (sListener != null) sListener.onPendingDeleteChanged();
    }
}
