/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.contacts.R;
import com.android.contacts.editor.ContactEditorFragment;
import com.android.contacts.util.ImplicitIntentsUtil;

import org.zeroone.support.appstyle.ZeroOnePalette;
import org.zeroone.support.appstyle.ZeroOneUi;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A card with a code another phone can read: the user's own, or that of a contact. The code is
 * always black on white and the screen is bright, so any camera reads it.
 */
public final class ZeroOneCardActivity extends Activity {

    private static final String EXTRA_NAME = "name";
    private static final String EXTRA_PHONE = "phone";
    private static final String EXTRA_MAIL = "mail";
    private static final String EXTRA_MINE = "mine";
    /** Answered by camera and scanner apps that can read a code. */
    private static final String SCAN = "com.google.zxing.client.android.SCAN";

    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private LinearLayout mHeader;
    private FrameLayout mPage;

    public static void showMine(Context context) {
        context.startActivity(new Intent(context, ZeroOneCardActivity.class)
                .putExtra(EXTRA_MINE, true));
    }

    public static void show(Context context, String name, String phone, String mail) {
        context.startActivity(new Intent(context, ZeroOneCardActivity.class)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_PHONE, phone)
                .putExtra(EXTRA_MAIL, mail));
    }

    @Override
    protected void onCreate(Bundle state) {
        setTheme(R.style.PeopleActivityTheme);
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ZeroOnePalette.canvas(this));
        mHeader = new LinearLayout(this);
        mHeader.setGravity(Gravity.CENTER_VERTICAL);
        mHeader.setPadding(dp(14f), dp(10f), dp(14f), dp(10f));
        root.addView(mHeader);
        mPage = new FrameLayout(this);
        root.addView(mPage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(root);
        ZeroOneContactsStyleEngine.applyActivityChrome(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!getIntent().getBooleanExtra(EXTRA_MINE, false)) {
            show(getIntent().getStringExtra(EXTRA_NAME), getIntent().getStringExtra(EXTRA_PHONE),
                    getIntent().getStringExtra(EXTRA_MAIL), false);
            return;
        }
        Context app = getApplicationContext();
        mExecutor.execute(() -> {
            ZeroOneContactTools.MyCardInfo card = ZeroOneContactTools.loadMyCard(app);
            mMain.post(() -> {
                if (!isDestroyed()) show(card.name, card.phone, card.email, true);
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mExecutor.shutdownNow();
    }

    private void show(String name, String phone, String mail, boolean mine) {
        mHeader.removeAllViews();
        mPage.removeAllViews();
        ImageView back = headerButton(R.drawable.ic_zo_back, R.string.zo_back);
        back.setOnClickListener(v -> finish());
        mHeader.addView(back);
        mHeader.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        if (mine) {
            ImageView edit = headerButton(R.drawable.ic_zo_edit, R.string.zo_card_edit);
            edit.setOnClickListener(v -> editMine());
            mHeader.addView(edit);
        }
        boolean empty = TextUtils.isEmpty(name) || TextUtils.isEmpty(phone);
        if (mine && empty) {
            setBright(false);
            mPage.addView(ZeroOneUi.empty(this, R.drawable.ic_zo_qr,
                    getString(R.string.zo_card_none), getString(R.string.zo_card_none_text),
                    getString(R.string.zo_card_make), v -> editMine()));
            return;
        }
        setBright(true);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setPadding(dp(24f), 0, dp(24f), dp(24f));
        String card = ZeroOneQrCodeGenerator.buildVCardPayload(name, phone, mail);
        int shortest = Math.min(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        int size = Math.min(Math.round(shortest * 0.66f), dp(330f));
        Bitmap code = ZeroOneQrCodeGenerator.generateBitmap(card, size, Color.BLACK, Color.WHITE);
        ImageView image = new ImageView(this);
        image.setImageBitmap(code);
        image.setContentDescription(getString(R.string.zo_card_code, name));
        int quiet = dp(20f);
        image.setPadding(quiet, quiet, quiet, quiet);
        image.setBackground(ZeroOneUi.shape(Color.WHITE, dp(28f)));
        column.addView(image, new LinearLayout.LayoutParams(size + 2 * quiet, size + 2 * quiet));

        TextView title = ZeroOneUi.text(this, name, 25f, ZeroOnePalette.textPrimary(this), true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(22f), 0, dp(3f));
        column.addView(title);
        if (!TextUtils.isEmpty(phone)) {
            column.addView(ZeroOneUi.text(this, phone, 16f,
                    ZeroOnePalette.textSecondary(this), false));
        }

        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        buttons.setPadding(0, dp(24f), 0, 0);
        TextView share = ZeroOneUi.button(this, getString(R.string.zo_qr_share), true);
        share.setOnClickListener(v -> startActivity(Intent.createChooser(
                new Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, name)
                        .putExtra(Intent.EXTRA_TEXT, asText(name, phone, mail)),
                getString(R.string.zo_qr_share))));
        buttons.addView(share);
        Intent scan = new Intent(SCAN).putExtra("SCAN_MODE", "QR_CODE_MODE");
        if (mine && scan.resolveActivity(getPackageManager()) != null) {
            TextView read = ZeroOneUi.button(this, getString(R.string.zo_card_scan), false);
            read.setOnClickListener(v -> startActivity(scan));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMarginStart(dp(10f));
            buttons.addView(read, params);
        }
        column.addView(buttons);
        mPage.addView(column);
    }

    /** What a person can read, for a message. */
    private static String asText(String name, String phone, String mail) {
        StringBuilder text = new StringBuilder(name);
        if (!TextUtils.isEmpty(phone)) text.append('\n').append(phone);
        if (!TextUtils.isEmpty(mail)) text.append('\n').append(mail);
        return text.toString();
    }

    private void setBright(boolean bright) {
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.screenBrightness = bright ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
                : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(params);
    }

    /** Opens the user's own contact, or starts one. */
    private void editMine() {
        try (android.database.Cursor c = getContentResolver().query(
                ContactsContract.Profile.CONTENT_URI,
                new String[] {ContactsContract.Profile._ID}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                ImplicitIntentsUtil.startActivityInApp(this, new Intent(Intent.ACTION_EDIT,
                        android.content.ContentUris.withAppendedId(
                                ContactsContract.Contacts.CONTENT_URI, c.getLong(0))));
                return;
            }
        }
        ImplicitIntentsUtil.startActivityInApp(this, new Intent(Intent.ACTION_INSERT,
                ContactsContract.Contacts.CONTENT_URI)
                .putExtra(ContactEditorFragment.INTENT_EXTRA_NEW_LOCAL_PROFILE, true));
    }

    private ImageView headerButton(int icon, int description) {
        return ZeroOneUi.iconButton(this, icon, getString(description),
                ZeroOnePalette.surfaceMid(this), ZeroOnePalette.textPrimary(this));
    }

    private int dp(float value) {
        return ZeroOneUi.dp(this, value);
    }
}
