/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.android.contacts.R;
import com.android.contacts.model.Contact;
import com.android.contacts.model.RawContact;
import com.android.contacts.model.dataitem.DataItem;
import com.android.contacts.model.dataitem.EmailDataItem;
import com.android.contacts.model.dataitem.PhoneDataItem;

import java.util.List;

/**
 * Injects the ZeroOne Contacts 2.0 Expressive Contact Poster action bar (Call, SMS, WhatsApp,
 * Telegram) and quick utilities strip (Account Sync badge, Preferred SIM toggle, Offline QR vCard)
 * into QuickContactActivity, and styles cards with the active M3 Expressive / Soft Depth engine.
 */
public final class ZeroOneQuickContactBinder {

    private static final String TAG_ACTION_STRIP = "zeroone_qc_action_strip";

    private ZeroOneQuickContactBinder() {}

    public static void bind(Activity activity, ViewGroup cardContainer, Contact contact) {
        if (activity == null || cardContainer == null || contact == null) return;

        // Extract primary phone, email, and account source
        String displayName = contact.getDisplayName();
        String primaryPhone = null;
        String primaryEmail = null;
        String accountLabel = null;

        List<RawContact> rawContacts = contact.getRawContacts();
        if (rawContacts != null) {
            for (RawContact rc : rawContacts) {
                if (accountLabel == null) {
                    accountLabel = formatAccountLabel(
                            activity, rc.getAccountTypeString(), rc.getAccountName());
                }
                List<DataItem> items = rc.getDataItems();
                if (items == null) continue;
                for (DataItem item : items) {
                    if (primaryPhone == null && item instanceof PhoneDataItem) {
                        String n = ((PhoneDataItem) item).getNumber();
                        if (!TextUtils.isEmpty(n)) primaryPhone = n.trim();
                    } else if (primaryEmail == null && item instanceof EmailDataItem) {
                        String e = ((EmailDataItem) item).getAddress();
                        if (!TextUtils.isEmpty(e)) primaryEmail = e.trim();
                    }
                }
            }
        }

        // Apply canvas color to parent scroll view
        if (cardContainer.getParent() instanceof View) {
            ((View) cardContainer.getParent())
                    .setBackgroundColor(ZeroOneContactsStyleEngine.windowBg(activity));
        }

        // Remove previous injected strip if contact re-bound
        View existing = cardContainer.findViewWithTag(TAG_ACTION_STRIP);
        if (existing != null) {
            cardContainer.removeView(existing);
        }

        LinearLayout wrapper = new LinearLayout(activity);
        wrapper.setTag(TAG_ACTION_STRIP);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(activity, 12);
        wrapper.setPadding(hPad, dp(activity, 8), hPad, dp(activity, 6));

        final String finalName = displayName != null ? displayName : "";
        final String finalPhone = primaryPhone;
        final String finalEmail = primaryEmail;

        // 1. 4-Tile Expressive Action Bar (Call / SMS / WhatsApp / Telegram)
        if (!TextUtils.isEmpty(finalPhone)) {
            LinearLayout grid = new LinearLayout(activity);
            grid.setOrientation(LinearLayout.HORIZONTAL);

            int gap = dp(activity, 8);
            View callTile = buildActionTile(
                    activity,
                    activity.getString(R.string.zo_action_call),
                    ZeroOneContactsStyleEngine.primary(activity),
                    ZeroOneContactsStyleEngine.onPrimary(activity),
                    true);
            callTile.setOnClickListener(v -> ZeroOneDirectActions.placeCall(activity, finalPhone));

            View smsTile = buildActionTile(
                    activity,
                    activity.getString(R.string.zo_action_sms),
                    ZeroOneContactsStyleEngine.surfaceLow(activity),
                    ZeroOneContactsStyleEngine.textPrimary(activity),
                    false);
            smsTile.setOnClickListener(v -> ZeroOneDirectActions.openSms(activity, finalPhone));

            boolean dark = ZeroOneContactsStyleEngine.isNight(activity);
            View waTile = buildActionTile(
                    activity,
                    "WhatsApp",
                    dark ? 0x2B25D366 : 0xFFDCFCE7,
                    dark ? 0xFF4ADE80 : 0xFF15803D,
                    true);
            waTile.setOnClickListener(v -> ZeroOneDirectActions.openWhatsApp(activity, finalPhone));

            View tgTile = buildActionTile(
                    activity,
                    "Telegram",
                    dark ? 0x2B38BDF8 : 0xFFE0F2FE,
                    dark ? 0xFF60C5FF : 0xFF0369A1,
                    true);
            tgTile.setOnClickListener(v -> ZeroOneDirectActions.openTelegram(activity, finalPhone));

            addGridTile(grid, callTile, gap);
            addGridTile(grid, smsTile, gap);
            addGridTile(grid, waTile, gap);
            addGridTile(grid, tgTile, 0);
            wrapper.addView(grid);
        }

        // 2. Quick Utilities Row (Account badge + Preferred SIM cycler + Share QR)
        LinearLayout metaRow = new LinearLayout(activity);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = dp(activity, 10);

        if (!TextUtils.isEmpty(accountLabel)) {
            TextView accPill = buildUtilityPill(activity, accountLabel, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginEnd(dp(activity, 6));
            accPill.setSingleLine(true);
            accPill.setEllipsize(TextUtils.TruncateAt.END);
            metaRow.addView(accPill, lp);
        }

        if (!TextUtils.isEmpty(finalPhone)) {
            TextView simPill = buildUtilityPill(
                    activity, formatSimLabel(activity, finalPhone), false);
            simPill.setOnClickListener(v -> {
                int curr = ZeroOneContactsPrefs.getPreferredSimSlot(activity, finalPhone);
                int next = (curr < 0) ? 0 : (curr == 0 ? 1 : -1);
                ZeroOneContactsPrefs.setPreferredSimSlot(activity, finalPhone, next);
                simPill.setText(formatSimLabel(activity, finalPhone));
                Toast.makeText(activity, formatSimLabel(activity, finalPhone),
                        Toast.LENGTH_SHORT).show();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(activity, 6));
            metaRow.addView(simPill, lp);
        }

        TextView qrPill = buildUtilityPill(activity, activity.getString(R.string.zo_qr_open), true);
        qrPill.setOnClickListener(v ->
                ZeroOneQrDialog.show(activity, finalName, finalPhone, finalEmail));
        metaRow.addView(qrPill);

        wrapper.addView(metaRow, metaLp);
        cardContainer.addView(wrapper, 0);
    }

    private static View buildActionTile(
            Context ctx, String label, int bgColor, int textColor, boolean accentFill) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(12f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setTextColor(textColor);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        int vPad = dp(ctx, 13);
        int hPad = dp(ctx, 6);
        tv.setPadding(hPad, vPad, hPad, vPad);
        if (accentFill) {
            ZeroOneContactsStyleEngine.applyAccentTile(tv, bgColor, 20f);
        } else {
            ZeroOneContactsStyleEngine.applyCardSurface(tv, 20f);
        }
        return tv;
    }

    private static void addGridTile(LinearLayout grid, View tile, int endMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(endMargin);
        grid.addView(tile, lp);
    }

    private static TextView buildUtilityPill(Context ctx, String text, boolean active) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(11.5f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 11), dp(ctx, 7), dp(ctx, 11), dp(ctx, 7));
        ZeroOneContactsStyleEngine.applyPillSurface(tv, active);
        tv.setTextColor(active
                ? ZeroOneContactsStyleEngine.onPrimaryContainer(ctx)
                : ZeroOneContactsStyleEngine.textSecondary(ctx));
        return tv;
    }

    private static String formatSimLabel(Context ctx, String phone) {
        int slot = ZeroOneContactsPrefs.getPreferredSimSlot(ctx, phone);
        if (slot == 0) return "SIM 1";
        if (slot == 1) return "SIM 2";
        return ctx.getString(R.string.zo_sim_auto);
    }

    private static String formatAccountLabel(Context ctx, String type, String name) {
        if ("com.google".equals(type)) {
            return "☁ " + (!TextUtils.isEmpty(name) ? name : "Google");
        }
        if (type != null) {
            String low = type.toLowerCase();
            if (low.contains("carddav") || low.contains("davx") || low.contains("nextcloud")) {
                return "↻ CardDAV";
            }
            if (low.contains("sim") || low.contains("icc")) {
                return "SIM";
            }
        }
        return ctx.getString(R.string.zo_account_local);
    }

    private static int dp(Context ctx, float v) {
        return Math.round(ZeroOneContactsStyleEngine.dp(ctx, v));
    }
}
