/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.android.contacts.R;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ZeroOne Contacts 2.0 Fix & Manage Hub:
 * - Multi-account Sync Hub (Google GMS, CardDAV/DAVx5, Local, SIM) + 1-tap Sync Now
 * - Smart Duplicate Scanner & Lossless Merger
 * - Batch 08xx -> +62 8xx Indonesian Number Normalizer
 * - Offline SAF .vcf Backup & Restore
 * - My Card QR vCard 3.0 Generator
 * - Live ZeroOne Appearance Controls (M3 Expressive <-> Soft Depth, AMOLED Pure Black)
 */
public class ZeroOneManageActivity extends AppCompatActivity {

    private static final int REQ_EXPORT_VCF = 9101;
    private static final int REQ_IMPORT_VCF = 9102;

    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private LinearLayout mContainer;
    private ScrollView mScroll;
    private TextView mHeaderTitle;
    private TextView mSyncTitle;
    private TextView mSyncSubtitle;
    private TextView mSyncBreakdown;
    private TextView mSyncNowBtn;

    private TextView mDupDesc;
    private TextView mDupPreview;
    private TextView mDupBtn;

    private TextView mNormDesc;
    private TextView mNormPreview;
    private TextView mNormBtn;

    private View mSyncHeroCard;
    private View mDupCard;
    private View mNormCard;
    private View mBackupCard;
    private View mQrCard;
    private View mAppearanceCard;
    private Switch mAmoledSwitch;

    private List<ZeroOneContactTools.DuplicateGroup> mDupGroups;
    private List<ZeroOneContactTools.NormalizeCandidate> mNormCandidates;
    private ZeroOneContactTools.MyCardInfo mMyCard;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(R.style.PeopleActivityTheme);
        super.onCreate(savedInstanceState);
        buildUi();
        applyThemeAndSurfaces();
        refreshAllData();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mExecutor.shutdownNow();
    }

    private void buildUi() {
        mScroll = new ScrollView(this);
        mScroll.setFillViewport(true);
        mScroll.setVerticalScrollBarEnabled(false);

        int pad = dp(16);
        mContainer = new LinearLayout(this);
        mContainer.setOrientation(LinearLayout.VERTICAL);
        mContainer.setPadding(pad, dp(12), pad, dp(32));

        // Top editorial header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(4), 0, dp(14));

        TextView backBtn = new TextView(this);
        backBtn.setText("←");
        backBtn.setTextSize(20f);
        backBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        backBtn.setGravity(Gravity.CENTER);
        int backSize = dp(40);
        ZeroOneContactsStyleEngine.applyPillSurface(backBtn, false);
        backBtn.setTextColor(ZeroOneContactsStyleEngine.textPrimary(this));
        backBtn.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(backSize, backSize);
        backLp.setMarginEnd(dp(12));
        header.addView(backBtn, backLp);

        mHeaderTitle = new TextView(this);
        mHeaderTitle.setText(R.string.zo_manage_title);
        mHeaderTitle.setTextSize(24f);
        mHeaderTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(mHeaderTitle, titleLp);

        mContainer.addView(header);

        // 1. Sync Hub Hero Card
        mSyncHeroCard = buildSyncHeroCard();
        mContainer.addView(mSyncHeroCard, cardLp());

        // 2. Smart Duplicate Merger Card
        mDupCard = buildDuplicateCard();
        mContainer.addView(mDupCard, cardLp());

        // 3. Batch +62 Normalizer Card
        mNormCard = buildNormalizerCard();
        mContainer.addView(mNormCard, cardLp());

        // 4. Offline SAF .vcf Backup & Restore Card
        mBackupCard = buildBackupCard();
        mContainer.addView(mBackupCard, cardLp());

        // 5. My Card QR vCard Card
        mQrCard = buildMyQrCard();
        mContainer.addView(mQrCard, cardLp());

        // 6. ZeroOne Appearance Card
        mAppearanceCard = buildAppearanceCard();
        mContainer.addView(mAppearanceCard, cardLp());

        mScroll.addView(mContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // The window is edge-to-edge: keep the header below the status bar / cutout and the last
        // card above the gesture bar, while the background still runs under both.
        final int padTop = dp(12);
        final int padBottom = dp(32);
        mScroll.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            mContainer.setPadding(pad + bars.left, padTop + bars.top,
                    pad + bars.right, padBottom + bars.bottom);
            return insets;
        });
        setContentView(mScroll);
    }

    private View buildSyncHeroCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        mSyncTitle = new TextView(this);
        mSyncTitle.setText(R.string.zo_sync_hub_title);
        mSyncTitle.setTextSize(16.5f);
        mSyncTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        textCol.addView(mSyncTitle);

        mSyncSubtitle = new TextView(this);
        mSyncSubtitle.setText(R.string.zo_scanning);
        mSyncSubtitle.setTextSize(12.5f);
        mSyncSubtitle.setPadding(0, dp(3), 0, 0);
        textCol.addView(mSyncSubtitle);
        top.addView(textCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mSyncNowBtn = new TextView(this);
        mSyncNowBtn.setText(R.string.zo_sync_now);
        mSyncNowBtn.setTextSize(12.5f);
        mSyncNowBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        mSyncNowBtn.setPadding(dp(14), dp(9), dp(14), dp(9));
        mSyncNowBtn.setOnClickListener(v -> {
            mExecutor.execute(() -> {
                int count = ZeroOneContactTools.triggerSyncNow(this);
                mMain.post(() -> {
                    Toast.makeText(this,
                            count > 0 ? R.string.zo_sync_triggered : R.string.zo_sync_no_accounts,
                            Toast.LENGTH_SHORT).show();
                    refreshAllData();
                });
            });
        });
        top.addView(mSyncNowBtn);
        card.addView(top);

        mSyncBreakdown = new TextView(this);
        mSyncBreakdown.setTextSize(12f);
        mSyncBreakdown.setPadding(0, dp(10), 0, 0);
        card.addView(mSyncBreakdown);

        TextView accountsLink = new TextView(this);
        accountsLink.setText(R.string.zo_sync_accounts_hint);
        accountsLink.setTextSize(11.5f);
        accountsLink.setPadding(0, dp(8), 0, 0);
        accountsLink.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_SYNC_SETTINGS));
            } catch (Exception ignored) {}
        });
        card.addView(accountsLink);

        return card;
    }

    private View buildDuplicateCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(R.string.zo_dup_title);
        title.setTextSize(15f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTag("textPrimary");
        col.addView(title);

        mDupDesc = new TextView(this);
        mDupDesc.setText(R.string.zo_scanning);
        mDupDesc.setTextSize(12.5f);
        mDupDesc.setTag("textSecondary");
        mDupDesc.setPadding(0, dp(2), 0, 0);
        col.addView(mDupDesc);
        row.addView(col, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mDupBtn = new TextView(this);
        mDupBtn.setText(R.string.zo_dup_clean);
        mDupBtn.setTextSize(12f);
        mDupBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        mDupBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        mDupBtn.setOnClickListener(v -> {
            if (mDupGroups == null || mDupGroups.isEmpty()) return;
            mDupBtn.setEnabled(false);
            final List<ZeroOneContactTools.DuplicateGroup> target = mDupGroups;
            mExecutor.execute(() -> {
                int merged = ZeroOneContactTools.mergeDuplicates(this, target);
                mMain.post(() -> {
                    Toast.makeText(this,
                            getString(R.string.zo_dup_merged_toast, merged),
                            Toast.LENGTH_SHORT).show();
                    refreshAllData();
                });
            });
        });
        row.addView(mDupBtn);
        card.addView(row);

        mDupPreview = new TextView(this);
        mDupPreview.setTextSize(12f);
        mDupPreview.setTag("textSecondary");
        mDupPreview.setPadding(0, dp(8), 0, 0);
        mDupPreview.setVisibility(View.GONE);
        card.addView(mDupPreview);

        return card;
    }

    private View buildNormalizerCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(R.string.zo_norm_title);
        title.setTextSize(15f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTag("textPrimary");
        col.addView(title);

        mNormDesc = new TextView(this);
        mNormDesc.setText(R.string.zo_scanning);
        mNormDesc.setTextSize(12.5f);
        mNormDesc.setTag("textSecondary");
        mNormDesc.setPadding(0, dp(2), 0, 0);
        col.addView(mNormDesc);
        row.addView(col, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mNormBtn = new TextView(this);
        mNormBtn.setText(R.string.zo_norm_done);
        mNormBtn.setTextSize(12f);
        mNormBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        mNormBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        mNormBtn.setOnClickListener(v -> {
            if (mNormCandidates == null || mNormCandidates.isEmpty()) return;
            mNormBtn.setEnabled(false);
            final List<ZeroOneContactTools.NormalizeCandidate> target = mNormCandidates;
            mExecutor.execute(() -> {
                int fixed = ZeroOneContactTools.applyNumberNormalization(this, target);
                mMain.post(() -> {
                    Toast.makeText(this,
                            getString(R.string.zo_norm_fixed_toast, fixed),
                            Toast.LENGTH_SHORT).show();
                    refreshAllData();
                });
            });
        });
        row.addView(mNormBtn);
        card.addView(row);

        mNormPreview = new TextView(this);
        mNormPreview.setTextSize(12f);
        mNormPreview.setTag("textSecondary");
        mNormPreview.setPadding(0, dp(8), 0, 0);
        mNormPreview.setVisibility(View.GONE);
        card.addView(mNormPreview);

        return card;
    }

    private View buildBackupCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView title = new TextView(this);
        title.setText(R.string.zo_backup_title);
        title.setTextSize(15f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTag("textPrimary");
        card.addView(title);

        TextView desc = new TextView(this);
        desc.setText(R.string.zo_backup_desc);
        desc.setTextSize(12.5f);
        desc.setTag("textSecondary");
        desc.setPadding(0, dp(3), 0, dp(12));
        card.addView(desc);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);

        TextView exportBtn = new TextView(this);
        exportBtn.setText(R.string.zo_backup_export);
        exportBtn.setTextSize(12.5f);
        exportBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        exportBtn.setGravity(Gravity.CENTER);
        exportBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        exportBtn.setTag("pillActive");
        exportBtn.setOnClickListener(v -> launchExportVcf());

        TextView importBtn = new TextView(this);
        importBtn.setText(R.string.zo_backup_import);
        importBtn.setTextSize(12.5f);
        importBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        importBtn.setGravity(Gravity.CENTER);
        importBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        importBtn.setTag("pillIdle");
        importBtn.setOnClickListener(v -> launchImportVcf());

        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMarginEnd(dp(8));
        btns.addView(exportBtn, lp1);
        btns.addView(importBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(btns);

        return card;
    }

    private View buildMyQrCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(R.string.zo_my_qr_title);
        title.setTextSize(15f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTag("textPrimary");
        col.addView(title);

        TextView desc = new TextView(this);
        desc.setText(R.string.zo_my_qr_desc);
        desc.setTextSize(12.5f);
        desc.setTag("textSecondary");
        desc.setPadding(0, dp(2), 0, 0);
        col.addView(desc);
        card.addView(col, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView qrBtn = new TextView(this);
        qrBtn.setText(R.string.zo_qr_open);
        qrBtn.setTextSize(12.5f);
        qrBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        qrBtn.setPadding(dp(14), dp(9), dp(14), dp(9));
        qrBtn.setTag("pillActive");
        qrBtn.setOnClickListener(v -> {
            String name = (mMyCard != null && !TextUtils.isEmpty(mMyCard.name))
                    ? mMyCard.name : getString(R.string.zo_my_card_title);
            String phone = mMyCard != null ? mMyCard.phone : "";
            String email = mMyCard != null ? mMyCard.email : "";
            ZeroOneQrDialog.show(this, name, phone, email);
        });
        card.addView(qrBtn);
        return card;
    }

    private View buildAppearanceCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView title = new TextView(this);
        title.setText(R.string.zo_appearance_title);
        title.setTextSize(15f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTag("textPrimary");
        card.addView(title);

        // UI style (moved here from the header pill), same control as in Gallery.
        LinearLayout styleRow = new LinearLayout(this);
        styleRow.setOrientation(LinearLayout.HORIZONTAL);
        styleRow.setGravity(Gravity.CENTER_VERTICAL);
        styleRow.setPadding(0, dp(10), 0, 0);
        LinearLayout styleCol = new LinearLayout(this);
        styleCol.setOrientation(LinearLayout.VERTICAL);
        TextView styleTitle = new TextView(this);
        styleTitle.setText(R.string.zo_soft_depth_title);
        styleTitle.setTextSize(14f);
        styleTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        styleTitle.setTag("textPrimary");
        styleCol.addView(styleTitle);
        TextView styleSub = new TextView(this);
        styleSub.setText(R.string.zo_soft_depth_summary);
        styleSub.setTextSize(12f);
        styleSub.setTag("textSecondary");
        styleCol.addView(styleSub);
        styleRow.addView(styleCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch styleSwitch = new Switch(this);
        styleSwitch.setChecked(ZeroOneContactsPrefs.isSoftDepth(this));
        styleSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (checked != ZeroOneContactsPrefs.isSoftDepth(this)) {
                ZeroOneContactsPrefs.toggleUiStyle(this);
            }
            applyThemeAndSurfaces();
        });
        styleRow.addView(styleSwitch);
        card.addView(styleRow);

        LinearLayout amoledRow = new LinearLayout(this);
        amoledRow.setOrientation(LinearLayout.HORIZONTAL);
        amoledRow.setGravity(Gravity.CENTER_VERTICAL);
        amoledRow.setPadding(0, dp(10), 0, 0);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView amTitle = new TextView(this);
        amTitle.setText(R.string.zo_amoled_title);
        amTitle.setTextSize(14f);
        amTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        amTitle.setTag("textPrimary");
        col.addView(amTitle);

        TextView amSub = new TextView(this);
        amSub.setText(R.string.zo_amoled_summary);
        amSub.setTextSize(12f);
        amSub.setTag("textSecondary");
        col.addView(amSub);
        amoledRow.addView(col, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Pure black is the system setting (Settings > Dark theme > Pure black): the switch
        // only shows its state and the row opens that screen.
        mAmoledSwitch = new Switch(this);
        mAmoledSwitch.setChecked(ZeroOneContactsStyleEngine.isAmoled(this));
        mAmoledSwitch.setClickable(false);
        mAmoledSwitch.setFocusable(false);
        amoledRow.addView(mAmoledSwitch);
        amoledRow.setOnClickListener(v -> ZeroOneContactsStyleEngine.openPureBlackSettings(this));
        card.addView(amoledRow);

        return card;
    }

    private void refreshAllData() {
        mExecutor.execute(() -> {
            ZeroOneContactTools.SyncSummary sync = ZeroOneContactTools.inspectSyncAndAccounts(this);
            List<ZeroOneContactTools.DuplicateGroup> dups =
                    ZeroOneContactTools.scanDuplicateContacts(this);
            List<ZeroOneContactTools.NormalizeCandidate> norms =
                    ZeroOneContactTools.scanLocalNumbers(this);
            ZeroOneContactTools.MyCardInfo myCard = ZeroOneContactTools.loadMyCard(this);

            mMain.post(() -> {
                mDupGroups = dups;
                mNormCandidates = norms;
                mMyCard = myCard;

                // Sync Hero
                if (sync.googleAccounts > 0) {
                    mSyncTitle.setText(sync.googleAutoSyncEnabled
                            ? R.string.zo_sync_google_active
                            : R.string.zo_sync_google_paused);
                    mSyncSubtitle.setText(sync.primaryGoogleEmail != null
                            ? sync.primaryGoogleEmail + " · GMS ContactsProvider"
                            : getString(R.string.zo_sync_gms_sub));
                } else if (sync.cardDavAccounts > 0) {
                    mSyncTitle.setText(R.string.zo_sync_carddav_active);
                    mSyncSubtitle.setText(R.string.zo_sync_carddav_sub);
                } else {
                    mSyncTitle.setText(R.string.zo_sync_local_only);
                    mSyncSubtitle.setText(R.string.zo_sync_local_sub);
                }
                mSyncBreakdown.setText(getString(R.string.zo_sync_breakdown,
                        sync.googleContacts, sync.cardDavContacts,
                        sync.localContacts, sync.simContacts));

                // Duplicates
                if (dups.isEmpty()) {
                    mDupDesc.setText(R.string.zo_dup_none);
                    mDupBtn.setText(R.string.zo_dup_clean);
                    mDupBtn.setEnabled(false);
                    mDupPreview.setVisibility(View.GONE);
                } else {
                    mDupDesc.setText(getString(R.string.zo_dup_found, dups.size()));
                    mDupBtn.setText(getString(R.string.zo_dup_merge_btn, dups.size()));
                    mDupBtn.setEnabled(true);
                    ZeroOneContactTools.DuplicateGroup sample = dups.get(0);
                    mDupPreview.setText("• " + (sample.displayName != null ? sample.displayName : "?")
                            + " (" + sample.samplePhone + ")");
                    mDupPreview.setVisibility(View.VISIBLE);
                }

                // Normalizer
                if (norms.isEmpty()) {
                    mNormDesc.setText(R.string.zo_norm_none);
                    mNormBtn.setText(R.string.zo_norm_done);
                    mNormBtn.setEnabled(false);
                    mNormPreview.setVisibility(View.GONE);
                } else {
                    mNormDesc.setText(getString(R.string.zo_norm_found, norms.size()));
                    mNormBtn.setText(getString(R.string.zo_norm_fix_btn, norms.size()));
                    mNormBtn.setEnabled(true);
                    ZeroOneContactTools.NormalizeCandidate sample = norms.get(0);
                    mNormPreview.setText("• " + sample.oldNumber + " → " + sample.newNumber);
                    mNormPreview.setVisibility(View.VISIBLE);
                }
                applyThemeAndSurfaces();
            });
        });
    }

    private void applyThemeAndSurfaces() {
        ZeroOneContactsStyleEngine.applyActivityChrome(this);
        mScroll.setBackgroundColor(ZeroOneContactsStyleEngine.windowBg(this));
        mHeaderTitle.setTextColor(ZeroOneContactsStyleEngine.textPrimary(this));


        ZeroOneContactsStyleEngine.applyHeroSurface(mSyncHeroCard, 26f);
        int onHero = ZeroOneContactsStyleEngine.onPrimaryContainer(this);
        mSyncTitle.setTextColor(onHero);
        mSyncSubtitle.setTextColor(onHero);
        mSyncBreakdown.setTextColor(onHero);
        ZeroOneContactsStyleEngine.applyAccentTile(
                mSyncNowBtn, ZeroOneContactsStyleEngine.primary(this), 999f);
        mSyncNowBtn.setTextColor(ZeroOneContactsStyleEngine.onPrimary(this));

        View[] cards = {mDupCard, mNormCard, mBackupCard, mQrCard, mAppearanceCard};
        for (View c : cards) {
            ZeroOneContactsStyleEngine.applyCardSurface(c, 24f);
            recolorTaggedChildren(c);
        }

        styleCta(mDupBtn, mDupGroups != null && !mDupGroups.isEmpty());
        styleCta(mNormBtn, mNormCandidates != null && !mNormCandidates.isEmpty());
    }

    private void styleCta(TextView btn, boolean actionable) {
        if (actionable) {
            ZeroOneContactsStyleEngine.applyAccentTile(
                    btn, ZeroOneContactsStyleEngine.primary(this), 999f);
            btn.setTextColor(ZeroOneContactsStyleEngine.onPrimary(this));
        } else {
            ZeroOneContactsStyleEngine.applyPillSurface(btn, false);
            btn.setTextColor(ZeroOneContactsStyleEngine.successText(this));
        }
    }

    private void recolorTaggedChildren(View view) {
        Object tag = view.getTag();
        if (view instanceof TextView && tag instanceof String) {
            TextView tv = (TextView) view;
            switch ((String) tag) {
                case "textPrimary":
                    tv.setTextColor(ZeroOneContactsStyleEngine.textPrimary(this));
                    break;
                case "textSecondary":
                    tv.setTextColor(ZeroOneContactsStyleEngine.textSecondary(this));
                    break;
                case "pillActive":
                    ZeroOneContactsStyleEngine.applyPillSurface(tv, true);
                    tv.setTextColor(ZeroOneContactsStyleEngine.onPrimaryContainer(this));
                    break;
                case "pillIdle":
                    ZeroOneContactsStyleEngine.applyPillSurface(tv, false);
                    tv.setTextColor(ZeroOneContactsStyleEngine.textPrimary(this));
                    break;
                default:
                    break;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                recolorTaggedChildren(vg.getChildAt(i));
            }
        }
    }

    private void launchExportVcf() {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/x-vcard");
        intent.putExtra(Intent.EXTRA_TITLE, "zeroone-contacts-" + ts + ".vcf");
        startActivityForResult(intent, REQ_EXPORT_VCF);
    }

    private void launchImportVcf() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"text/x-vcard", "text/vcard", "application/octet-stream"});
        startActivityForResult(intent, REQ_IMPORT_VCF);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_VCF) {
            mExecutor.execute(() -> {
                int count = ZeroOneContactTools.exportAllToVCardUri(this, uri);
                mMain.post(() -> Toast.makeText(this,
                        count >= 0
                                ? getString(R.string.zo_backup_exported, count)
                                : getString(R.string.zo_action_failed),
                        Toast.LENGTH_LONG).show());
            });
        } else if (requestCode == REQ_IMPORT_VCF) {
            Intent viewVcf = new Intent(Intent.ACTION_VIEW);
            viewVcf.setDataAndType(uri, "text/x-vcard");
            viewVcf.setPackage(getPackageName());
            viewVcf.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(viewVcf);
            } catch (Exception e) {
                Toast.makeText(this, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        return lp;
    }

    private int dp(float v) {
        return Math.round(ZeroOneContactsStyleEngine.dp(this, v));
    }
}
