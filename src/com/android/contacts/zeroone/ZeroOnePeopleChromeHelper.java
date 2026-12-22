/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.android.contacts.R;

import org.zeroone.support.appstyle.ZeroOneDock;
import org.zeroone.support.appstyle.ZeroOneDockInsets;
import org.zeroone.support.appstyle.ZeroOnePalette;
import org.zeroone.support.appstyle.ZeroOneUi;

import java.util.List;

/**
 * What is around the lists of the main screen: the header, the bar with the pages, and the bar with
 * what can be done with chosen contacts. The header covers the toolbar, which is only seen while
 * searching and inside a group.
 */
public final class ZeroOnePeopleChromeHelper {

    public static final int PAGE_CONTACTS = 0;
    public static final int PAGE_GROUPS = 1;
    public static final int PAGE_TIDY = 2;

    public static final int FILTER_ALL = 0;
    public static final int FILTER_FAVORITES = 1;
    public static final int FILTER_GOOGLE = 2;
    public static final int FILTER_LOCAL = 3;

    private static final int MENU_SETTINGS = 100;

    public interface NavigationCallbacks {
        void onPageSelected(int page);
        void onSearchClicked();
        void onFilterSelected(int filterKind);
        void onNewContact();
        void onNewGroup();
        void onSettings();
        /** The details of the contacts were read again, so the rows can show them. */
        void onDetailsLoaded();
        void onSelectionClosed();
        void onShareSelected();
        void onGroupSelected();
        void onMergeSelected();
        void onDeleteSelected();
        /** The all-contacts list, or null while its fragment has no view. */
        ListView getContactsListView();
    }

    private final Activity mActivity;
    private final NavigationCallbacks mCallbacks;

    private LinearLayout mHeader;
    private FrameLayout mBottom;
    private LinearLayout mDockRow;
    private ZeroOneDock mDock;
    private LinearLayout mSelectBar;

    private int mPage = PAGE_CONTACTS;
    private int mFilter = FILTER_ALL;
    private boolean mVisible = true;
    private int mSelected = -1;

    // The favorites scroll away with the list, so they are a header of it.
    private LinearLayout mListHeader;
    private ListView mListHeaderHost;
    private List<ZeroOneContactsDirectoryCache.FavoriteItem> mFavorites;

    public ZeroOnePeopleChromeHelper(Activity activity, NavigationCallbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;
    }

    public void attach() {
        FrameLayout toolbarFrame = mActivity.findViewById(R.id.toolbar_frame);
        mHeader = new LinearLayout(mActivity);
        mHeader.setGravity(Gravity.CENTER_VERTICAL);
        mHeader.setPadding(dp(14f), 0, dp(14f), 0);
        // Taps must not reach the toolbar under it
        mHeader.setClickable(true);
        toolbarFrame.addView(mHeader, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mBottom = mActivity.findViewById(R.id.zo_bottom);
        mDockRow = new LinearLayout(mActivity);
        mDockRow.setGravity(Gravity.CENTER_VERTICAL);
        mDock = new ZeroOneDock(mActivity);
        mDock.addPage(R.drawable.ic_zo_people, mActivity.getString(R.string.zo_nav_contacts));
        mDock.addPage(R.drawable.ic_zo_groups, mActivity.getString(R.string.zo_nav_groups));
        mDock.addPage(R.drawable.ic_zo_tidy, mActivity.getString(R.string.zo_nav_tidy));
        mDock.setListener(this::openPage);
        LinearLayout.LayoutParams dockParams = new LinearLayout.LayoutParams(0, dp(64f), 1f);
        dockParams.setMarginEnd(dp(10f));
        mDockRow.addView(mDock, dockParams);
        ImageView add = ZeroOneUi.iconButton(mActivity, R.drawable.ic_zo_person_add,
                mActivity.getString(R.string.zo_new_contact), Color.TRANSPARENT,
                ZeroOnePalette.onPrimary(mActivity));
        add.setBackground(ZeroOneUi.pressable(
                mActivity, ZeroOnePalette.primary(mActivity), 22f));
        add.setElevation(dp(5f));
        add.setOnClickListener(v -> mCallbacks.onNewContact());
        mDockRow.addView(add, new LinearLayout.LayoutParams(dp(64f), dp(64f)));
        mBottom.addView(mDockRow);

        mSelectBar = new LinearLayout(mActivity);
        mSelectBar.setPadding(dp(5f), dp(4f), dp(5f), dp(4f));
        mSelectBar.setElevation(dp(5f));
        mSelectBar.setClickable(true);
        mBottom.addView(mSelectBar);

        ZeroOneDockInsets.keepClearOfDock(
                mActivity.findViewById(R.id.contacts_list_container), mBottom, 0, 12f);
        applySurfaces();
        refreshDetails();
        mActivity.getWindow().getDecorView().post(this::moveHeaderIntoList);
    }

    public void onResume() {
        moveHeaderIntoList();
        applySurfaces();
        refreshDetails();
    }

    // Pages

    public int getPage() {
        return mPage;
    }

    /** Shows a page as the open one, without telling the owner. */
    public void setPage(int page) {
        mPage = page;
        if (page == PAGE_CONTACTS) {
            mActivity.getWindow().getDecorView().post(this::moveHeaderIntoList);
        }
        render();
    }

    private void openPage(int page) {
        if (page == PAGE_CONTACTS) mFilter = FILTER_ALL;
        setPage(page);
        mCallbacks.onPageSelected(page);
    }

    public void resetFilter() {
        mFilter = FILTER_ALL;
        render();
    }

    public boolean isFiltered() {
        return mFilter != FILTER_ALL;
    }

    /** Hides everything around the list, for a search and for the inside of a group. */
    public void setVisible(boolean visible) {
        if (mVisible == visible) return;
        mVisible = visible;
        render();
    }

    /** @param count how many contacts are chosen, or -1 when none are being chosen */
    public void setSelected(int count) {
        if (mSelected == count) return;
        mSelected = count;
        render();
    }

    public boolean isSelecting() {
        return mSelected >= 0;
    }

    public boolean isVisible() {
        return mVisible;
    }

    // What is on the screen

    private void render() {
        if (mHeader == null) return;
        boolean selecting = mSelected >= 0;
        mHeader.setVisibility(mVisible || selecting ? View.VISIBLE : View.GONE);
        mBottom.setVisibility(mVisible || selecting ? View.VISIBLE : View.GONE);
        mDockRow.setVisibility(selecting ? View.GONE : View.VISIBLE);
        mSelectBar.setVisibility(selecting ? View.VISIBLE : View.GONE);
        mDock.setSelected(mPage);
        mHeader.removeAllViews();
        if (selecting) {
            renderSelection();
        } else {
            renderTitle();
        }
        if (mListHeader != null) {
            boolean favorites = mVisible && !selecting && mFilter == FILTER_ALL
                    && mFavorites != null && !mFavorites.isEmpty();
            for (int i = 0; i < mListHeader.getChildCount(); i++) {
                mListHeader.getChildAt(i).setVisibility(favorites ? View.VISIBLE : View.GONE);
            }
        }
    }

    private void renderTitle() {
        int[] titles = {R.string.zo_nav_contacts, R.string.zo_nav_groups, R.string.zo_nav_tidy};
        int[] filters = {0, R.string.zo_chip_favorites, R.string.zo_chip_google,
                R.string.zo_chip_local};
        addTitle(mActivity.getString(mPage == PAGE_CONTACTS && mFilter != FILTER_ALL
                ? filters[mFilter] : titles[mPage]), 28f, 6f);
        if (mPage == PAGE_GROUPS) {
            addButton(R.drawable.ic_zo_add, R.string.zo_groups_create,
                    v -> mCallbacks.onNewGroup());
        } else if (mPage == PAGE_CONTACTS) {
            addButton(R.drawable.ic_zo_qr, R.string.zo_my_card_title,
                    v -> ZeroOneCardActivity.showMine(mActivity));
            addButton(R.drawable.ic_zo_search, R.string.zo_search,
                    v -> mCallbacks.onSearchClicked());
        }
        addButton(R.drawable.ic_zo_more, R.string.zo_more, this::showMenu);
    }

    private void renderSelection() {
        ImageView close = addButton(R.drawable.ic_zo_close, android.R.string.cancel,
                v -> mCallbacks.onSelectionClosed());
        ((LinearLayout.LayoutParams) close.getLayoutParams()).setMarginStart(0);
        TextView title = addTitle(
                mActivity.getString(R.string.zo_selected, mSelected), 22f, 14f);
        title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        mSelectBar.removeAllViews();
        boolean any = mSelected > 0;
        addAction(R.drawable.ic_zo_share, R.string.zo_share, any, false,
                mCallbacks::onShareSelected);
        addAction(R.drawable.ic_zo_group_add, R.string.zo_to_group, any, false,
                mCallbacks::onGroupSelected);
        addAction(R.drawable.ic_zo_merge, R.string.zo_twice_merge, mSelected > 1, false,
                mCallbacks::onMergeSelected);
        addAction(R.drawable.ic_zo_delete, R.string.zo_delete, any, true,
                mCallbacks::onDeleteSelected);
    }

    private TextView addTitle(CharSequence text, float sp, float startDp) {
        TextView title = ZeroOneUi.text(
                mActivity, text, sp, ZeroOnePalette.textPrimary(mActivity), true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(startDp), 0, dp(8f), 0);
        title.setAccessibilityHeading(true);
        mHeader.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return title;
    }

    private ImageView addButton(int icon, int description, View.OnClickListener listener) {
        ImageView button = ZeroOneUi.iconButton(mActivity, icon, mActivity.getString(description),
                ZeroOnePalette.surfaceMid(mActivity), ZeroOnePalette.textPrimary(mActivity));
        ((LinearLayout.LayoutParams) button.getLayoutParams()).setMarginStart(dp(8f));
        button.setOnClickListener(listener);
        mHeader.addView(button);
        return button;
    }

    private void addAction(int icon, int label, boolean enabled, boolean danger, Runnable run) {
        LinearLayout tile = ZeroOneUi.tile(mActivity, icon, mActivity.getString(label),
                Color.TRANSPARENT, danger ? ZeroOnePalette.danger(mActivity)
                        : ZeroOnePalette.textPrimary(mActivity), v -> run.run());
        tile.setEnabled(enabled);
        tile.setAlpha(enabled ? 1f : 0.35f);
        mSelectBar.addView(tile, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void showMenu(View anchor) {
        PopupMenu popup = new PopupMenu(mActivity, anchor, Gravity.END);
        Menu menu = popup.getMenu();
        if (mPage == PAGE_CONTACTS) {
            menu.add(1, FILTER_ALL, 0, R.string.zo_show_all).setChecked(mFilter == FILTER_ALL);
            menu.add(1, FILTER_FAVORITES, 1, R.string.zo_chip_favorites)
                    .setChecked(mFilter == FILTER_FAVORITES);
            menu.add(1, FILTER_GOOGLE, 2, R.string.zo_chip_google)
                    .setChecked(mFilter == FILTER_GOOGLE);
            menu.add(1, FILTER_LOCAL, 3, R.string.zo_chip_local)
                    .setChecked(mFilter == FILTER_LOCAL);
            menu.setGroupCheckable(1, true, true);
        }
        menu.add(0, MENU_SETTINGS, 10, R.string.zo_settings);
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == MENU_SETTINGS) {
                mCallbacks.onSettings();
            } else {
                mFilter = item.getItemId();
                render();
                mCallbacks.onFilterSelected(mFilter);
            }
            return true;
        });
        popup.show();
    }

    private void applySurfaces() {
        ZeroOneContactsStyleEngine.applyActivityChrome(mActivity);
        int canvas = ZeroOnePalette.canvas(mActivity);
        for (int id : new int[] {R.id.content_frame, R.id.root, R.id.toolbar_frame,
                R.id.pinned_header_list_layout}) {
            View view = mActivity.findViewById(id);
            if (view != null) view.setBackgroundColor(canvas);
        }
        mHeader.setBackgroundColor(canvas);
        mDock.applyStyle();
        mSelectBar.setBackground(ZeroOneUi.shape(
                ZeroOnePalette.surfaceHigh(mActivity), dp(30f)));
        render();
    }

    // The favorites above the list

    private void moveHeaderIntoList() {
        // Ask for the all-contacts list explicitly: contacts_list_container is reused by the
        // group members fragment, which has its own android.R.id.list.
        ListView list = mCallbacks.getContactsListView();
        if (list == null || list == mListHeaderHost) return;
        mListHeader = new LinearLayout(mActivity);
        mListHeader.setOrientation(LinearLayout.VERTICAL);
        mListHeader.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        list.addHeaderView(mListHeader, null, false);
        mListHeaderHost = list;
        renderFavorites();
    }

    private void renderFavorites() {
        if (mListHeader == null) return;
        mListHeader.removeAllViews();
        if (mFavorites != null && !mFavorites.isEmpty()) {
            HorizontalScrollView scroll = new HorizontalScrollView(mActivity);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setClipToPadding(false);
            scroll.setPadding(dp(8f), dp(6f), dp(8f), dp(4f));
            LinearLayout strip = new LinearLayout(mActivity);
            ZeroOneContactsDirectoryCache.populateFavoritesStrip(mActivity, strip, mFavorites);
            scroll.addView(strip);
            mListHeader.addView(scroll);
        }
        render();
    }

    private void refreshDetails() {
        ZeroOneContactsDirectoryCache.refreshAsync(mActivity, favorites -> {
            if (mActivity.isFinishing() || mActivity.isDestroyed()) return;
            mFavorites = favorites;
            renderFavorites();
            mCallbacks.onDetailsLoaded();
        });
    }

    private int dp(float value) {
        return ZeroOneUi.dp(mActivity, value);
    }
}
