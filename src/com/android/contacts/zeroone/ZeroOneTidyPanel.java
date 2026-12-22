/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.text.format.DateUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.android.contacts.R;
import com.android.contacts.activities.SimImportActivity;

import org.zeroone.support.appstyle.ZeroOneDockInsets;
import org.zeroone.support.appstyle.ZeroOnePalette;
import org.zeroone.support.appstyle.ZeroOneUi;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The page that keeps the contacts in order. What needs attention comes first, with the number of
 * contacts it is about; what is in order is not mentioned.
 */
public final class ZeroOneTidyPanel {

    private final Activity mActivity;
    private final ScrollView mScroll;
    private final LinearLayout mList;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private int mRun;

    public ZeroOneTidyPanel(Activity activity) {
        mActivity = activity;
        mScroll = new ScrollView(activity);
        mScroll.setClipToPadding(false);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setVisibility(View.GONE);
        mList = new LinearLayout(activity);
        mList.setOrientation(LinearLayout.VERTICAL);
        mList.setPadding(dp(12f), dp(4f), dp(12f), dp(16f));
        mScroll.addView(mList);
    }

    public void attachTo(FrameLayout host, View dock) {
        host.addView(mScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ZeroOneDockInsets.keepClearOfDock(mScroll, dock, dp(16f), 12f);
    }

    public boolean isShown() {
        return mScroll.getVisibility() == View.VISIBLE;
    }

    public void show() {
        mScroll.setVisibility(View.VISIBLE);
        mScroll.bringToFront();
        refresh();
    }

    public void hide() {
        mScroll.setVisibility(View.GONE);
    }

    public void onResume() {
        if (isShown()) refresh();
    }

    public void onDestroy() {
        mExecutor.shutdownNow();
    }

    private static final class State {
        List<ZeroOneContactTools.DuplicateGroup> twice;
        List<ZeroOneContactTools.NormalizeCandidate> numbers;
        List<ZeroOneContactTools.Person> without;
        ZeroOneContactTools.SyncSummary sync;
    }

    private void refresh() {
        mScroll.setBackgroundColor(ZeroOnePalette.canvas(mActivity));
        if (mList.getChildCount() == 0) {
            mList.addView(note(mActivity.getString(R.string.zo_scanning)));
        }
        int run = ++mRun;
        Context app = mActivity.getApplicationContext();
        mExecutor.execute(() -> {
            State state = new State();
            state.twice = ZeroOneContactTools.scanDuplicateContacts(app);
            state.numbers = ZeroOneContactTools.scanLocalNumbers(app);
            state.without = ZeroOneContactTools.scanWithoutNumber(app);
            state.sync = ZeroOneContactTools.inspectSyncAndAccounts(app);
            mMain.post(() -> {
                if (run == mRun && !mActivity.isDestroyed()) render(state);
            });
        });
    }

    private void render(State state) {
        mList.removeAllViews();
        if (!state.twice.isEmpty()) {
            addTask(R.drawable.ic_zo_merge,
                    count(R.string.zo_tidy_twice, state.twice.size()),
                    mActivity.getString(R.string.zo_tidy_twice_text),
                    R.string.zo_tidy_twice_see, true, ZeroOneManageActivity.PAGE_TWICE);
        }
        if (!state.numbers.isEmpty()) {
            ZeroOneContactTools.NormalizeCandidate first = state.numbers.get(0);
            addTask(R.drawable.ic_zo_globe,
                    count(R.string.zo_tidy_numbers, state.numbers.size()),
                    mActivity.getString(R.string.zo_tidy_numbers_text,
                            first.oldNumber, first.newNumber),
                    R.string.zo_tidy_look, false, ZeroOneManageActivity.PAGE_NUMBERS);
        }
        if (!state.without.isEmpty()) {
            addTask(R.drawable.ic_zo_person_off,
                    count(R.string.zo_tidy_without, state.without.size()), null,
                    R.string.zo_tidy_look, false, ZeroOneManageActivity.PAGE_WITHOUT);
        }
        if (mList.getChildCount() == 0) {
            mList.addView(ZeroOneUi.row(mActivity, R.drawable.ic_zo_check,
                    mActivity.getString(R.string.zo_tidy_clean),
                    mActivity.getString(R.string.zo_tidy_clean_text), null, null));
        }

        long last = ZeroOneContactsPrefs.getLastBackup(mActivity);
        mList.addView(row(R.drawable.ic_zo_backup, R.string.zo_backup_title, last == 0
                        ? mActivity.getString(R.string.zo_backup_never)
                        : mActivity.getString(R.string.zo_backup_last, ago(last)),
                v -> open(ZeroOneManageActivity.PAGE_BACKUP)));
        addSims();
        if (state.sync.googleAccounts > 0 || state.sync.cardDavAccounts > 0) {
            boolean on = state.sync.googleAccounts == 0 || state.sync.googleAutoSyncEnabled;
            mList.addView(row(R.drawable.ic_zo_sync,
                    state.sync.googleAccounts > 0
                            ? R.string.zo_tidy_google : R.string.zo_tidy_carddav,
                    mActivity.getString(on ? R.string.zo_tidy_sync_on : R.string.zo_tidy_sync_off),
                    v -> {
                        if (on) {
                            mExecutor.execute(() -> ZeroOneContactTools.triggerSyncNow(mActivity));
                            Toast.makeText(mActivity, R.string.zo_sync_triggered,
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            start(new Intent(Settings.ACTION_SYNC_SETTINGS));
                        }
                    }));
        } else {
            mList.addView(row(R.drawable.ic_zo_account, R.string.zo_empty_account,
                    mActivity.getString(R.string.zo_empty_account_text), v -> addAccount(mActivity)));
        }
    }

    /** One row for every SIM, as each has its own contacts. */
    private void addSims() {
        SubscriptionManager manager = mActivity.getSystemService(SubscriptionManager.class);
        List<SubscriptionInfo> sims = null;
        try {
            sims = manager == null ? null : manager.getActiveSubscriptionInfoList();
        } catch (SecurityException ignored) {
            // Without the permission there is no way to tell the SIMs
        }
        if (sims == null) return;
        for (SubscriptionInfo sim : sims) {
            mList.addView(row(R.drawable.ic_zo_sim, R.string.zo_empty_sim, sims.size() == 1
                            ? null : String.valueOf(sim.getDisplayName()),
                    v -> start(new Intent(mActivity, SimImportActivity.class).putExtra(
                            SimImportActivity.EXTRA_SUBSCRIPTION_ID, sim.getSubscriptionId()))));
        }
    }

    static void addAccount(Activity activity) {
        try {
            activity.startActivity(new Intent(Settings.ACTION_ADD_ACCOUNT).putExtra(
                    Settings.EXTRA_AUTHORITIES,
                    new String[] {ContactsContract.AUTHORITY}));
        } catch (RuntimeException e) {
            Toast.makeText(activity, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void addTask(int icon, CharSequence title, CharSequence text, int action,
            boolean primary, int page) {
        LinearLayout card = new LinearLayout(mActivity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ZeroOneUi.shape(ZeroOnePalette.surfaceLow(mActivity), dp(24f)));
        LinearLayout row = ZeroOneUi.row(mActivity, icon, title, text, null, null);
        row.setBackground(null);
        ((LinearLayout.LayoutParams) row.getLayoutParams()).bottomMargin = 0;
        card.addView(row);
        TextView button = ZeroOneUi.button(mActivity, mActivity.getString(action), primary);
        button.setOnClickListener(v -> open(page));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(14f), 0, dp(14f), dp(14f));
        card.addView(button, params);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(8f);
        mList.addView(card, cardParams);
    }

    private View row(int icon, int title, CharSequence text, View.OnClickListener listener) {
        ImageView more = new ImageView(mActivity);
        more.setImageResource(R.drawable.ic_zo_chevron);
        more.setColorFilter(ZeroOnePalette.textSecondary(mActivity));
        more.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return ZeroOneUi.row(mActivity, icon, mActivity.getString(title), text, more, listener);
    }

    private TextView note(CharSequence text) {
        TextView view = ZeroOneUi.text(mActivity, text, 15f,
                ZeroOnePalette.textSecondary(mActivity), false);
        view.setPadding(dp(8f), dp(12f), dp(8f), dp(12f));
        return view;
    }

    private CharSequence count(int text, int number) {
        return mActivity.getString(text, number);
    }

    static CharSequence ago(long time) {
        return DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(),
                DateUtils.DAY_IN_MILLIS);
    }

    private void open(int page) {
        start(ZeroOneManageActivity.intent(mActivity, page));
    }

    private void start(Intent intent) {
        try {
            mActivity.startActivity(intent);
        } catch (RuntimeException e) {
            Toast.makeText(mActivity, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(float value) {
        return ZeroOneUi.dp(mActivity, value);
    }
}
