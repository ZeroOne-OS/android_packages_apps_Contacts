/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.android.contacts.R;

/**
 * Expressive / Soft Depth modal displaying an offline scannable vCard 3.0 QR code
 * for My Card or any selected contact.
 */
public final class ZeroOneQrDialog {

    private ZeroOneQrDialog() {}

    public static void show(Context context, String displayName, String phone, String email) {
        final String vcard = ZeroOneQrCodeGenerator.buildVCardPayload(displayName, phone, email);
        final int qrSizePx = Math.round(ZeroOneContactsStyleEngine.dp(context, 210f));
        final Bitmap qrBitmap = ZeroOneQrCodeGenerator.generateBitmap(
                vcard, qrSizePx, 0xFF14161F, Color.WHITE);

        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        int pad = Math.round(ZeroOneContactsStyleEngine.dp(context, 22f));
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(pad, pad, pad, pad);
        ZeroOneContactsStyleEngine.applyCardSurface(root, 30f);

        TextView tag = new TextView(context);
        tag.setText(R.string.zo_qr_badge);
        tag.setTextSize(11f);
        tag.setAllCaps(true);
        tag.setTextColor(ZeroOneContactsStyleEngine.primary(context));
        tag.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(tag);

        TextView title = new TextView(context);
        title.setText(TextUtils.isEmpty(displayName)
                ? context.getString(R.string.zo_my_card_title) : displayName);
        title.setTextSize(19f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(ZeroOneContactsStyleEngine.textPrimary(context));
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Math.round(ZeroOneContactsStyleEngine.dp(context, 4f));
        root.addView(title, titleLp);

        if (!TextUtils.isEmpty(phone)) {
            TextView sub = new TextView(context);
            sub.setText(phone);
            sub.setTextSize(13f);
            sub.setTextColor(ZeroOneContactsStyleEngine.textSecondary(context));
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = Math.round(ZeroOneContactsStyleEngine.dp(context, 2f));
            root.addView(sub, subLp);
        }

        // White quiet-zone frame around QR
        LinearLayout qrFrame = new LinearLayout(context);
        int qrPad = Math.round(ZeroOneContactsStyleEngine.dp(context, 12f));
        qrFrame.setPadding(qrPad, qrPad, qrPad, qrPad);
        GradientDrawable whiteBg = new GradientDrawable();
        whiteBg.setColor(Color.WHITE);
        whiteBg.setCornerRadius(ZeroOneContactsStyleEngine.dp(context, 22f));
        qrFrame.setBackground(whiteBg);
        LinearLayout.LayoutParams frameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frameLp.topMargin = Math.round(ZeroOneContactsStyleEngine.dp(context, 16f));
        frameLp.bottomMargin = Math.round(ZeroOneContactsStyleEngine.dp(context, 14f));

        ImageView qrImage = new ImageView(context);
        qrImage.setImageBitmap(qrBitmap);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrFrame.addView(qrImage, new LinearLayout.LayoutParams(qrSizePx, qrSizePx));
        root.addView(qrFrame, frameLp);

        TextView hint = new TextView(context);
        hint.setText(R.string.zo_qr_hint);
        hint.setTextSize(12f);
        hint.setTextColor(ZeroOneContactsStyleEngine.textSecondary(context));
        hint.setGravity(Gravity.CENTER);
        root.addView(hint);

        // Action pills row: Share & Close
        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = Math.round(ZeroOneContactsStyleEngine.dp(context, 16f));

        TextView copyBtn = buildPillButton(context, context.getString(R.string.zo_qr_copy), false);
        copyBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager)
                    context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("vCard", vcard));
                Toast.makeText(context, R.string.zo_copied, Toast.LENGTH_SHORT).show();
            }
            dialog.dismiss();
        });

        TextView shareBtn = buildPillButton(context, context.getString(R.string.zo_qr_share), true);
        shareBtn.setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, vcard);
            send.putExtra(Intent.EXTRA_SUBJECT, displayName);
            context.startActivity(Intent.createChooser(send,
                    context.getString(R.string.zo_qr_share)));
            dialog.dismiss();
        });

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        int gap = Math.round(ZeroOneContactsStyleEngine.dp(context, 8f));
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(btnLp);
        copyLp.setMarginEnd(gap);
        actions.addView(copyBtn, copyLp);
        actions.addView(shareBtn, btnLp);
        root.addView(actions, actionsLp);

        dialog.setContentView(root);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.88f);
            win.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private static TextView buildPillButton(Context context, String label, boolean primary) {
        TextView btn = new TextView(context);
        btn.setText(label);
        btn.setTextSize(13f);
        btn.setTypeface(null, android.graphics.Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        int vPad = Math.round(ZeroOneContactsStyleEngine.dp(context, 12f));
        btn.setPadding(vPad, vPad, vPad, vPad);
        if (primary) {
            ZeroOneContactsStyleEngine.applyAccentTile(
                    btn, ZeroOneContactsStyleEngine.primary(context), 999f);
            btn.setTextColor(ZeroOneContactsStyleEngine.onPrimary(context));
        } else {
            ZeroOneContactsStyleEngine.applyPillSurface(btn, false);
            btn.setTextColor(ZeroOneContactsStyleEngine.textPrimary(context));
        }
        return btn;
    }
}
