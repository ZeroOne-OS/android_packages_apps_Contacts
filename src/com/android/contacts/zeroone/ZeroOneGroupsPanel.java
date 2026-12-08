/*
 * SPDX-FileCopyrightText: 2026 ZeroOne-OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.contacts.GroupListLoader;
import com.android.contacts.R;
import com.android.contacts.group.GroupListItem;
import com.android.contacts.group.GroupUtil;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Groups tab: a page of group cards with a "New group" action, shown over the contact list.
 *
 * <p>It replaces the old behaviour of opening the AOSP navigation drawer (labels, accounts and
 * settings in one long list). Opening a group still uses the existing group members screen.
 */
public final class ZeroOneGroupsPanel {
    private static final String TAG = "ZeroOneGroupsPanel";

    public interface Callbacks {
        void onOpenGroup(long groupId);
        void onCreateGroup();
    }

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private final ScrollView mScroll;
    private final LinearLayout mContainer;
    private List<GroupListItem> mGroups = new ArrayList<>();
    private boolean mLoaded;
    private int mLoadGeneration;

    public ZeroOneGroupsPanel(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;
        mScroll = new ScrollView(activity);
        mScroll.setClipToPadding(false);
        mScroll.setFillViewport(true);
        mScroll.setVisibility(View.GONE);
        mContainer = new LinearLayout(activity);
        mContainer.setOrientation(LinearLayout.VERTICAL);
        mContainer.setPadding(dp(14), dp(8), dp(14), dp(16));
        mScroll.addView(mContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Adds the panel on top of {@code host} (the contact list container), hidden. */
    public void attachTo(FrameLayout host) {
        host.addView(mScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public boolean isShown() {
        return mScroll.getVisibility() == View.VISIBLE;
    }

    public void show() {
        mScroll.setVisibility(View.VISIBLE);
        mScroll.bringToFront();
        render();
        reload();
    }

    public void hide() {
        mScroll.setVisibility(View.GONE);
    }

    /** Re-reads the groups (they change after create, rename or delete) when visible. */
    public void onResume() {
        if (isShown()) {
            render();
            reload();
        }
    }

    public void onDestroy() {
        mExecutor.shutdownNow();
    }

    private void reload() {
        final Context app = mActivity.getApplicationContext();
        final int generation = ++mLoadGeneration;
        mExecutor.execute(() -> {
            List<GroupListItem> groups = new ArrayList<>();
            try (Cursor c = new GroupListLoader(app).loadInBackground()) {
                if (c != null) {
                    int i = 0;
                    while (c.moveToNext()) {
                        groups.add(GroupUtil.getGroupListItem(c, i++));
                    }
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "Loading groups failed", e);
            }
            mMain.post(() -> {
                if (generation != mLoadGeneration || mActivity.isDestroyed()) return;
                mGroups = groups;
                mLoaded = true;
                render();
            });
        });
    }

    private void render() {
        Context ctx = mActivity;
        mContainer.removeAllViews();
        mScroll.setBackgroundColor(ZeroOneContactsStyleEngine.windowBg(ctx));

        // Header
        TextView title = new TextView(ctx);
        title.setText(R.string.zo_nav_groups);
        title.setTextSize(22f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(ZeroOneContactsStyleEngine.textPrimary(ctx));
        title.setPadding(dp(4), dp(4), dp(4), 0);
        mContainer.addView(title);

        TextView count = new TextView(ctx);
        count.setText(mLoaded
                ? ctx.getResources().getQuantityString(
                        R.plurals.zo_groups_count, mGroups.size(), mGroups.size())
                : ctx.getString(R.string.zo_groups_loading));
        count.setTextSize(13f);
        count.setTextColor(ZeroOneContactsStyleEngine.textSecondary(ctx));
        count.setPadding(dp(4), dp(2), dp(4), dp(12));
        mContainer.addView(count);

        // New group
        mContainer.addView(buildCreateCard(ctx), cardLp(12));

        if (!mLoaded) return;

        if (mGroups.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText(R.string.zo_groups_empty);
            empty.setTextSize(14f);
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(ZeroOneContactsStyleEngine.textSecondary(ctx));
            empty.setPadding(dp(24), dp(32), dp(24), dp(32));
            mContainer.addView(empty);
            return;
        }

        // Show the account only when groups come from more than one account.
        Set<String> accounts = new HashSet<>();
        for (GroupListItem g : mGroups) accounts.add(g.getAccountType() + "/" + g.getAccountName());
        boolean showAccount = accounts.size() > 1;

        for (int i = 0; i < mGroups.size(); i++) {
            mContainer.addView(buildGroupCard(ctx, mGroups.get(i), i, showAccount), cardLp(8));
        }
    }

    private View buildCreateCard(Context ctx) {
        LinearLayout card = row(ctx);
        ZeroOneContactsStyleEngine.applyHeroSurface(card, 24f);
        int onHero = ZeroOneContactsStyleEngine.onPrimaryContainer(ctx);

        TextView plus = tile(ctx, "+", ZeroOneContactsStyleEngine.primary(ctx),
                ZeroOneContactsStyleEngine.onPrimary(ctx));
        plus.setTextSize(22f);
        card.addView(plus, new LinearLayout.LayoutParams(dp(44), dp(44)));

        card.addView(texts(ctx, ctx.getString(R.string.zo_groups_create),
                ctx.getString(R.string.zo_groups_create_sub), onHero, onHero), textLp());

        card.setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onCreateGroup();
        });
        return card;
    }

    private View buildGroupCard(Context ctx, GroupListItem group, int index, boolean showAccount) {
        LinearLayout card = row(ctx);
        ZeroOneContactsStyleEngine.applyCardSurface(card, 22f);

        String name = TextUtils.isEmpty(group.getTitle()) ? "?" : group.getTitle();
        boolean alt = index % 2 == 1;
        TextView initial = tile(ctx, name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(),
                alt ? ZeroOneContactsStyleEngine.tertiaryContainer(ctx)
                        : ZeroOneContactsStyleEngine.primaryContainer(ctx),
                alt ? ZeroOneContactsStyleEngine.onTertiaryContainer(ctx)
                        : ZeroOneContactsStyleEngine.onPrimaryContainer(ctx));
        card.addView(initial, new LinearLayout.LayoutParams(dp(44), dp(44)));

        String members = ctx.getResources().getQuantityString(
                R.plurals.zo_group_members, group.getMemberCount(), group.getMemberCount());
        String sub = showAccount && !TextUtils.isEmpty(group.getAccountName())
                ? members + " · " + group.getAccountName() : members;
        card.addView(texts(ctx, name, sub, ZeroOneContactsStyleEngine.textPrimary(ctx),
                ZeroOneContactsStyleEngine.textSecondary(ctx)), textLp());

        TextView chevron = new TextView(ctx);
        chevron.setText("›");
        chevron.setTextSize(22f);
        chevron.setTextColor(ZeroOneContactsStyleEngine.textSecondary(ctx));
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(chevron);

        card.setContentDescription(name + ", " + sub);
        card.setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onOpenGroup(group.getGroupId());
        });
        return card;
    }

    private LinearLayout row(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(72));
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    private TextView tile(Context ctx, String label, int fill, int ink) {
        TextView tile = new TextView(ctx);
        tile.setText(label);
        tile.setTextSize(17f);
        tile.setTypeface(null, Typeface.BOLD);
        tile.setGravity(Gravity.CENTER);
        tile.setTextColor(ink);
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ZeroOneContactsStyleEngine.applyAccentTile(tile, fill, 16f);
        return tile;
    }

    private LinearLayout texts(Context ctx, String title, String sub, int titleColor, int subColor) {
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextSize(15.5f);
        t.setTypeface(null, Typeface.BOLD);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextColor(titleColor);
        col.addView(t);
        TextView s = new TextView(ctx);
        s.setText(sub);
        s.setTextSize(12.5f);
        s.setMaxLines(1);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setTextColor(subColor);
        s.setPadding(0, dp(2), 0, 0);
        col.addView(s);
        return col;
    }

    private LinearLayout.LayoutParams textLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(dp(14));
        lp.setMarginEnd(dp(8));
        return lp;
    }

    private LinearLayout.LayoutParams cardLp(int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private int dp(float value) {
        return Math.round(ZeroOneContactsStyleEngine.dp(mActivity, value));
    }
}
