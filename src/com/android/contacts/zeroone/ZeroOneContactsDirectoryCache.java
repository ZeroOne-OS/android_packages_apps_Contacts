/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.util.LongSparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.contacts.R;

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
        public final String initials;
        public final int toneIndex;

        public FavoriteItem(long contactId, String lookupKey, String displayName,
                String firstName, String initials, int toneIndex) {
            this.contactId = contactId;
            this.lookupKey = lookupKey;
            this.displayName = displayName;
            this.firstName = firstName;
            this.initials = initials;
            this.toneIndex = toneIndex;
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
                        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
                },
                ContactsContract.Contacts.STARRED + "=1",
                null,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " ASC")) {
            if (c != null) {
                int idx = 0;
                while (c.moveToNext() && list.size() < 12) {
                    long id = c.getLong(0);
                    String lookup = c.getString(1);
                    String name = c.getString(2);
                    if (TextUtils.isEmpty(name)) continue;
                    list.add(new FavoriteItem(
                            id,
                            lookup,
                            name,
                            extractFirstName(name),
                            extractInitials(name),
                            idx % 3));
                    idx++;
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

    public static String extractInitials(String raw) {
        if (TextUtils.isEmpty(raw)) return "#";
        String[] parts = raw.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty() && Character.isLetter(p.charAt(0))) {
                sb.append(Character.toUpperCase(p.charAt(0)));
                if (sb.length() == 2) return sb.toString();
            }
        }
        if (sb.length() == 1 && parts[0].length() >= 2 && Character.isLetter(parts[0].charAt(1))) {
            sb.append(Character.toUpperCase(parts[0].charAt(1)));
        }
        return sb.length() > 0 ? sb.toString() : "#";
    }

    public static void populateFavoritesStrip(
            Context ctx, LinearLayout container, List<FavoriteItem> items) {
        container.removeAllViews();
        int cardW = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 84f));
        int gap = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 9f));
        int avSize = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 44f));
        int starSize = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 17f));

        for (FavoriteItem item : items) {
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setClickable(true);
            card.setFocusable(true);
            int padH = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 8f));
            int padTop = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 11f));
            int padBot = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 9f));
            card.setPadding(padH, padTop, padH, padBot);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    cardW, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(gap);
            card.setLayoutParams(lp);
            ZeroOneContactsStyleEngine.applyCardSurface(card, 22f);

            FrameLayout avWrap = new FrameLayout(ctx);
            avWrap.setLayoutParams(new LinearLayout.LayoutParams(avSize, avSize));

            TextView av = new TextView(ctx);
            av.setLayoutParams(new FrameLayout.LayoutParams(avSize, avSize));
            av.setGravity(Gravity.CENTER);
            av.setText(item.initials);
            av.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            av.setTypeface(Typeface.DEFAULT_BOLD);
            int fill = item.toneIndex == 1
                    ? ZeroOneContactsStyleEngine.tertiaryContainer(ctx)
                    : (item.toneIndex == 2
                            ? ZeroOneContactsStyleEngine.warnContainer(ctx)
                            : ZeroOneContactsStyleEngine.primaryContainer(ctx));
            int ink = item.toneIndex == 1
                    ? ZeroOneContactsStyleEngine.onTertiaryContainer(ctx)
                    : (item.toneIndex == 2
                            ? ZeroOneContactsStyleEngine.warnText(ctx)
                            : ZeroOneContactsStyleEngine.onPrimaryContainer(ctx));
            av.setTextColor(ink);
            GradientDrawable avBg = new GradientDrawable();
            avBg.setCornerRadius(ZeroOneContactsStyleEngine.dp(ctx, 16f));
            avBg.setColor(fill);
            av.setBackground(avBg);
            avWrap.addView(av);

            TextView star = new TextView(ctx);
            FrameLayout.LayoutParams starLp = new FrameLayout.LayoutParams(starSize, starSize);
            starLp.gravity = Gravity.BOTTOM | Gravity.END;
            star.setLayoutParams(starLp);
            star.setGravity(Gravity.CENTER);
            star.setText("★");
            star.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            star.setTextColor(ZeroOneContactsStyleEngine.warnText(ctx));
            GradientDrawable starBg = new GradientDrawable();
            starBg.setShape(GradientDrawable.OVAL);
            starBg.setColor(ZeroOneContactsStyleEngine.windowBg(ctx));
            star.setBackground(starBg);
            avWrap.addView(star);

            TextView nameTv = new TextView(ctx);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nameLp.topMargin = Math.round(ZeroOneContactsStyleEngine.dp(ctx, 6f));
            nameTv.setLayoutParams(nameLp);
            nameTv.setGravity(Gravity.CENTER);
            nameTv.setMaxLines(1);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            nameTv.setText(item.firstName);
            nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            nameTv.setTypeface(Typeface.DEFAULT_BOLD);
            nameTv.setTextColor(ZeroOneContactsStyleEngine.textPrimary(ctx));

            card.addView(avWrap);
            card.addView(nameTv);

            card.setOnClickListener(v -> {
                Uri lookupUri = ContactsContract.Contacts.getLookupUri(
                        item.contactId, item.lookupKey);
                if (lookupUri != null) {
                    ContactsContract.QuickContact.showQuickContact(
                            ctx, v, lookupUri,
                            ContactsContract.QuickContact.MODE_LARGE, null);
                }
            });
            container.addView(card);
        }
    }
}
