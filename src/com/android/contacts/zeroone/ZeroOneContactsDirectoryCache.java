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
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.util.LongSparseArray;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.contacts.ContactPhotoManager;
import com.android.contacts.logging.ScreenEvent;
import com.android.contacts.util.ImplicitIntentsUtil;

import org.zeroone.support.appstyle.ZeroOneUi;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight background cache for ZeroOne Contacts 2.0 directory rows:
 * - Maps contactId -> Account source kind (Google / CardDAV / SIM / Local) + primary phone
 * - Loads Starred Favorites for the horizontal VIP & Favorites Orbit strip
 */
public final class ZeroOneContactsDirectoryCache {

    public static final int SOURCE_LOCAL = 0;
    public static final int SOURCE_GOOGLE = 1;
    public static final int SOURCE_CARDDAV = 2;
    public static final int SOURCE_SIM = 3;

    public static final class ContactMeta {
        public final int source;
        public final String phone;

        public ContactMeta(int source, String phone) {
            this.source = source;
            this.phone = phone;
        }
    }

    public static final class FavoriteItem {
        public final long contactId;
        public final String lookupKey;
        public final String displayName;
        public final String firstName;
        public final long photoId;

        public FavoriteItem(long contactId, String lookupKey, String displayName,
                String firstName, long photoId) {
            this.contactId = contactId;
            this.lookupKey = lookupKey;
            this.displayName = displayName;
            this.firstName = firstName;
            this.photoId = photoId;
        }
    }

    public interface OnRefreshedListener {
        void onRefreshed(List<FavoriteItem> favorites);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static LongSparseArray<ContactMeta> sMetaByContactId = new LongSparseArray<>();
    private static List<FavoriteItem> sFavorites = new ArrayList<>();
    private static volatile boolean sLoading = false;

    private ZeroOneContactsDirectoryCache() {}

    public static ContactMeta getMeta(long contactId) {
        synchronized (LOCK) {
            return sMetaByContactId.get(contactId);
        }
    }

    public static List<FavoriteItem> getCachedFavorites() {
        synchronized (LOCK) {
            return new ArrayList<>(sFavorites);
        }
    }

    public static void refreshAsync(Context context, OnRefreshedListener listener) {
        if (sLoading || context == null) {
            if (listener != null) {
                MAIN.post(() -> listener.onRefreshed(getCachedFavorites()));
            }
            return;
        }
        sLoading = true;
        final Context appCtx = context.getApplicationContext();
        new Thread(() -> {
            LongSparseArray<Integer> sourceMap = queryAccountSources(appCtx);
            LongSparseArray<String> phoneMap = queryPrimaryPhones(appCtx);
            LongSparseArray<ContactMeta> combined = new LongSparseArray<>();

            for (int i = 0; i < sourceMap.size(); i++) {
                long cid = sourceMap.keyAt(i);
                int src = sourceMap.valueAt(i);
                combined.put(cid, new ContactMeta(src, phoneMap.get(cid)));
            }
            for (int i = 0; i < phoneMap.size(); i++) {
                long cid = phoneMap.keyAt(i);
                if (combined.get(cid) == null) {
                    combined.put(cid, new ContactMeta(SOURCE_LOCAL, phoneMap.valueAt(i)));
                }
            }

            List<FavoriteItem> favs = queryFavorites(appCtx);

            synchronized (LOCK) {
                sMetaByContactId = combined;
                sFavorites = favs;
            }
            sLoading = false;
            if (listener != null) {
                MAIN.post(() -> listener.onRefreshed(favs));
            }
        }, "zo-contacts-dir-cache").start();
    }

    private static LongSparseArray<Integer> queryAccountSources(Context ctx) {
        LongSparseArray<Integer> out = new LongSparseArray<>();
        try (Cursor c = ctx.getContentResolver().query(
                ContactsContract.RawContacts.CONTENT_URI,
                new String[]{
                        ContactsContract.RawContacts.CONTACT_ID,
                        ContactsContract.RawContacts.ACCOUNT_TYPE
                },
                ContactsContract.RawContacts.DELETED + "=0",
                null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    long cid = c.getLong(0);
                    if (cid <= 0) continue;
                    int next = classifyAccountType(c.getString(1));
                    Integer cur = out.get(cid);
                    // Priority: Google > CardDAV > SIM > Local
                    if (cur == null || sourcePriority(next) > sourcePriority(cur)) {
                        out.put(cid, next);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static int sourcePriority(int src) {
        if (src == SOURCE_GOOGLE) return 3;
        if (src == SOURCE_CARDDAV) return 2;
        if (src == SOURCE_SIM) return 1;
        return 0;
    }

    private static int classifyAccountType(String accountType) {
        if (TextUtils.isEmpty(accountType)) return SOURCE_LOCAL;
        String lower = accountType.toLowerCase(Locale.US);
        if (lower.equals("com.google") || lower.contains("google")) return SOURCE_GOOGLE;
        if (lower.contains("dav") || lower.contains("carddav") || lower.contains("nextcloud")) {
            return SOURCE_CARDDAV;
        }
        if (lower.contains("sim") || lower.contains("icc") || lower.contains("usim")) {
            return SOURCE_SIM;
        }
        return SOURCE_LOCAL;
    }

    private static LongSparseArray<String> queryPrimaryPhones(Context ctx) {
        LongSparseArray<String> out = new LongSparseArray<>();
        try (Cursor c = ctx.getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY
                },
                null, null,
                ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY + " DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    long cid = c.getLong(0);
                    String num = c.getString(1);
                    if (cid > 0 && !TextUtils.isEmpty(num) && out.get(cid) == null) {
                        out.put(cid, num.trim());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static List<FavoriteItem> queryFavorites(Context ctx) {
        List<FavoriteItem> list = new ArrayList<>();
        try (Cursor c = ctx.getContentResolver().query(
                ContactsContract.Contacts.CONTENT_URI,
                new String[]{
                        ContactsContract.Contacts._ID,
                        ContactsContract.Contacts.LOOKUP_KEY,
                        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                        ContactsContract.Contacts.PHOTO_ID
                },
                ContactsContract.Contacts.STARRED + "=1",
                null,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " ASC")) {
            if (c != null) {
                while (c.moveToNext() && list.size() < 24) {
                    long id = c.getLong(0);
                    String lookup = c.getString(1);
                    String name = c.getString(2);
                    if (TextUtils.isEmpty(name)) continue;
                    list.add(new FavoriteItem(
                            id,
                            lookup,
                            name,
                            extractFirstName(name),
                            c.getLong(3)));
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static String extractFirstName(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        String t = raw.trim();
        int sp = t.indexOf(' ');
        String first = sp > 0 ? t.substring(0, sp) : t;
        return first.length() > 10 ? first.substring(0, 10) : first;
    }

    /** Fills the row of favorites: the picture with the first name under it. */
    public static void populateFavoritesStrip(
            Context ctx, LinearLayout container, List<FavoriteItem> items) {
        container.removeAllViews();
        int width = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 76f));
        int size = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 62f));
        for (FavoriteItem item : items) {
            LinearLayout cell = new LinearLayout(ctx);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setFocusable(true);
            cell.setContentDescription(item.displayName);

            ImageView photo = new ImageView(ctx);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ZeroOneUi.round(photo, 20f);
            ContactPhotoManager.getInstance(ctx).loadThumbnail(photo, item.photoId, false, false,
                    new ContactPhotoManager.DefaultImageRequest(
                            item.displayName, item.lookupKey, false));
            cell.addView(photo, new LinearLayout.LayoutParams(size, size));

            TextView name = ZeroOneUi.text(ctx, item.firstName, 14f,
                    ZeroOneContactsStyleEngine.textPrimary(ctx), true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(0, Math.round(ZeroOneContactsStyleEngine.dp(ctx, 6f)), 0, 0);
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            cell.addView(name);

            cell.setOnClickListener(v -> {
                Uri lookupUri = ContactsContract.Contacts.getLookupUri(
                        item.contactId, item.lookupKey);
                if (lookupUri != null) {
                    ImplicitIntentsUtil.startQuickContact(
                            (Activity) ctx, lookupUri, ScreenEvent.ScreenType.FAVORITES);
                }
            });
            container.addView(cell, new LinearLayout.LayoutParams(
                    width, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }
}
