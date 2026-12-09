/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;

import com.android.contacts.R;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Manages ZeroOne Contacts 2.0 live chrome in PeopleActivity:
 * - Editorial toolbar colors + 1-tap Style Switcher (M3 Expressive <-> Soft Depth) + Sync pill
 * - Search trigger pill + Smart filter chips (All | Favorites | Google | Local | Duplicates)
 * - My Card banner with squircle initials avatar & instant offline QR vCard button
 * - VIP & Favorites horizontal orbit strip
 * - Floating pill bottom navigation dock (Contacts | Groups | Manage) + detached squircle FAB
 */
public final class ZeroOnePeopleChromeHelper {

    public static final int FILTER_ALL = 0;
    public static final int FILTER_FAVORITES = 1;
    public static final int FILTER_GOOGLE = 2;
    public static final int FILTER_LOCAL = 3;

    public interface NavigationCallbacks {
        void onSelectContactsTab();
        void onSelectGroupsTab();
        void onSearchPillClicked();
        void onFilterChipSelected(int filterKind);
        void onStyleChanged();
        /** The all-contacts list, or null while its fragment has no view. */
        ListView getContactsListView();
    }

    private final Activity mActivity;
    private final NavigationCallbacks mCallbacks;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private View mToolbarFrame;
    private Toolbar mToolbar;
    private TextView mSyncPill;

    private View mSearchPill;
    private ImageView mSearchIcon;
    private TextView mSearchHintText;

    private View mFilterChipsScroll;
    private TextView mChipAll;
    private TextView mChipFavorites;
    private TextView mChipGoogle;
    private TextView mChipLocal;
    private TextView mChipDuplicates;

    private View mMyCardBanner;
    private TextView mMyCardAvatar;
    private TextView mMyCardOverline;
    private TextView mMyCardName;
    private TextView mMyCardSub;
    private TextView mMyCardQrBtn;

    private View mFavoritesSection;
    private TextView mFavSectionLabel;
    private TextView mFavSectionMeta;
    private LinearLayout mFavoritesStrip;

    private View mDockCapsule;
    private TextView mNavContacts;
    private TextView mNavGroups;
    private TextView mNavManage;

    private View mFabContainer;
    private ImageButton mFabButton;

    private ZeroOneContactTools.MyCardInfo mCachedMyCard;
    private int mActiveTab = 0; // 0 = Contacts, 1 = Groups
    private int mActiveFilter = FILTER_ALL;
    private boolean mChromeVisible = true;
    private boolean mHasFavorites = false;
    // My Card and the favorites strip are moved into the contact list as a header view, so
    // they scroll away with the list instead of pinning half the screen above it.
    private LinearLayout mListHeader;
    private ListView mListHeaderHost;

    public ZeroOnePeopleChromeHelper(Activity activity, NavigationCallbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;
    }

    public void attach() {
        mToolbarFrame = mActivity.findViewById(R.id.toolbar_frame);
        mToolbar = mActivity.findViewById(R.id.toolbar);
        mSyncPill = mActivity.findViewById(R.id.zo_sync_pill);

        mSearchPill = mActivity.findViewById(R.id.zo_search_pill);
        mSearchIcon = mActivity.findViewById(R.id.zo_search_icon);
        mSearchHintText = mActivity.findViewById(R.id.zo_search_hint_text);

        mFilterChipsScroll = mActivity.findViewById(R.id.zo_filter_chips_scroll);
        mChipAll = mActivity.findViewById(R.id.zo_chip_all);
        mChipFavorites = mActivity.findViewById(R.id.zo_chip_favorites);
        mChipGoogle = mActivity.findViewById(R.id.zo_chip_google);
        mChipLocal = mActivity.findViewById(R.id.zo_chip_local);
        mChipDuplicates = mActivity.findViewById(R.id.zo_chip_duplicates);

        mMyCardBanner = mActivity.findViewById(R.id.zo_my_card_banner);
        mMyCardAvatar = mActivity.findViewById(R.id.zo_my_card_avatar);
        mMyCardOverline = mActivity.findViewById(R.id.zo_my_card_overline);
        mMyCardName = mActivity.findViewById(R.id.zo_my_card_name);
        mMyCardSub = mActivity.findViewById(R.id.zo_my_card_sub);
        mMyCardQrBtn = mActivity.findViewById(R.id.zo_my_card_qr_btn);

        mFavoritesSection = mActivity.findViewById(R.id.zo_favorites_section);
        mFavSectionLabel = mActivity.findViewById(R.id.zo_fav_section_label);
        mFavSectionMeta = mActivity.findViewById(R.id.zo_fav_section_meta);
        mFavoritesStrip = mActivity.findViewById(R.id.zo_favorites_strip);

        mDockCapsule = mActivity.findViewById(R.id.zo_bottom_dock_capsule);
        mNavContacts = mActivity.findViewById(R.id.zo_nav_contacts);
        mNavGroups = mActivity.findViewById(R.id.zo_nav_groups);
        mNavManage = mActivity.findViewById(R.id.zo_nav_manage);

        mFabContainer = mActivity.findViewById(R.id.floating_action_button_container);
        mFabButton = mActivity.findViewById(R.id.floating_action_button);

        if (mSyncPill != null) {
            mSyncPill.setOnClickListener(v -> openManageHub());
        }
        if (mSearchPill != null) {
            mSearchPill.setOnClickListener(v -> {
                if (mCallbacks != null) mCallbacks.onSearchPillClicked();
            });
        }
        bindFilterChip(mChipAll, FILTER_ALL);
        bindFilterChip(mChipFavorites, FILTER_FAVORITES);
        bindFilterChip(mChipGoogle, FILTER_GOOGLE);
        bindFilterChip(mChipLocal, FILTER_LOCAL);
        if (mChipDuplicates != null) {
            mChipDuplicates.setOnClickListener(v -> openManageHub());
        }

        if (mMyCardQrBtn != null) {
            mMyCardQrBtn.setOnClickListener(v -> openMyQr());
        }
        if (mMyCardBanner != null) {
            mMyCardBanner.setOnClickListener(v -> openMyQr());
        }
        if (mNavContacts != null) {
            mNavContacts.setOnClickListener(v -> {
                mActiveTab = 0;
                mActiveFilter = FILTER_ALL;
                updateNavState();
                updateFilterChipStyles();
                updateTopSectionsVisibility();
                if (mCallbacks != null) mCallbacks.onSelectContactsTab();
                mActivity.getWindow().getDecorView().post(this::moveHeaderIntoList);
            });
        }
        if (mNavGroups != null) {
            mNavGroups.setOnClickListener(v -> {
                mActiveTab = 1;
                updateNavState();
                updateTopSectionsVisibility();
                if (mCallbacks != null) mCallbacks.onSelectGroupsTab();
            });
        }
        if (mNavManage != null) {
            mNavManage.setOnClickListener(v -> openManageHub());
        }

        applySurfaces();
        refreshHeaderData();

        mActivity.getWindow().getDecorView().post(this::moveHeaderIntoList);

        // Clear the floating dock by its real height (incl. the nav bar), not a fixed 96dp.
        org.zeroone.support.appstyle.ZeroOneDockInsets.keepClearOfDock(
                mActivity.findViewById(R.id.contacts_list_container), mDockCapsule, 0, 12f);
    }

    private void moveHeaderIntoList() {
        // Ask for the all-contacts list explicitly: contacts_list_container is reused by the
        // group members fragment, which has its own android.R.id.list.
        ListView list = mCallbacks != null ? mCallbacks.getContactsListView() : null;
        if (list == null || list == mListHeaderHost) return;

        // A new list (the fragment view was recreated, e.g. after the Groups tab) gets a fresh
        // container: the old one may still be a child of the dead list, so only the cards move.
        if (mListHeaderHost != null) {
            mListHeaderHost.removeHeaderView(mListHeader);
        }
        mListHeader = new LinearLayout(mActivity);
        mListHeader.setOrientation(LinearLayout.VERTICAL);
        mListHeader.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        reparentIntoHeader(mMyCardBanner);
        reparentIntoHeader(mFavoritesSection);
        list.addHeaderView(mListHeader, null, false);
        mListHeaderHost = list;
    }

    private void reparentIntoHeader(View child) {
        if (child == null || !(child.getParent() instanceof ViewGroup)) return;
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        ((ViewGroup) child.getParent()).removeView(child);
        mListHeader.addView(child, lp);
    }

    private void bindFilterChip(TextView chip, int filterKind) {
        if (chip == null) return;
        chip.setOnClickListener(v -> {
            mActiveFilter = filterKind;
            updateFilterChipStyles();
            updateTopSectionsVisibility();
            if (mCallbacks != null) {
                mCallbacks.onFilterChipSelected(filterKind);
            }
        });
    }

    public void onResume() {
        moveHeaderIntoList();
        applySurfaces();
        refreshHeaderData();
    }

    public void onDestroy() {
        mExecutor.shutdownNow();
    }

    public int getActiveTab() {
        return mActiveTab;
    }

    public void setActiveTab(int tab) {
        mActiveTab = tab;
        if (tab == 0) mActivity.getWindow().getDecorView().post(this::moveHeaderIntoList);
        updateNavState();
        updateTopSectionsVisibility();
    }

    /** Whether the header and the floating dock are shown (not in search or selection). */
    public boolean isChromeVisible() {
        return mChromeVisible && mDockCapsule != null
                && mDockCapsule.getVisibility() == View.VISIBLE;
    }

    /** Whether the filter chips are shown (Contacts page), so a swipe can move between them. */
    public boolean canSwipeFilters() {
        return isChromeVisible() && mActiveTab == 0 && mFilterChipsScroll != null
                && mFilterChipsScroll.getVisibility() == View.VISIBLE;
    }

    /**
     * Selects the filter chip next to the current one (All, Favorites, Google, Local), as if it
     * was tapped. Duplicates opens another screen and is skipped, as are hidden chips.
     *
     * @param direction +1 for the next chip, -1 for the previous one
     * @return whether the filter changed
     */
    public boolean selectAdjacentFilter(int direction) {
        if ((direction != 1 && direction != -1) || !canSwipeFilters()) {
            return false;
        }
        TextView[] chips = {mChipAll, mChipFavorites, mChipGoogle, mChipLocal};
        int[] filters = {FILTER_ALL, FILTER_FAVORITES, FILTER_GOOGLE, FILTER_LOCAL};
        java.util.List<Integer> shown = new java.util.ArrayList<>();
        int current = -1;
        for (int i = 0; i < chips.length; i++) {
            if (chips[i] == null || chips[i].getVisibility() != View.VISIBLE) continue;
            if (filters[i] == mActiveFilter) current = shown.size();
            shown.add(i);
        }
        if (current < 0) return false;
        int target = current + direction;
        if (target < 0 || target >= shown.size()) return false;
        TextView chip = chips[shown.get(target)];
        if (!chip.performClick()) return false;
        // Keep the new chip in view when the row is wider than the screen.
        if (mFilterChipsScroll instanceof android.widget.HorizontalScrollView) {
            android.widget.HorizontalScrollView row =
                    (android.widget.HorizontalScrollView) mFilterChipsScroll;
            row.post(() -> {
                View parent = (View) chip.getParent();
                int left = chip.getLeft() + (parent != null ? parent.getLeft() : 0);
                row.smoothScrollTo(Math.max(0, left - row.getPaddingStart()), 0);
            });
        }
        return true;
    }

    public void setChromeVisible(boolean visible) {
        mChromeVisible = visible;
        updateTopSectionsVisibility();
        if (mDockCapsule != null) {
            mDockCapsule.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void updateTopSectionsVisibility() {
        boolean showDirectory = mChromeVisible && mActiveTab == 0;
        int dirVis = showDirectory ? View.VISIBLE : View.GONE;
        if (mSearchPill != null) mSearchPill.setVisibility(dirVis);
        if (mFilterChipsScroll != null) mFilterChipsScroll.setVisibility(dirVis);
        if (mMyCardBanner != null) {
            mMyCardBanner.setVisibility(
                    (showDirectory && mActiveFilter == FILTER_ALL)
                            ? View.VISIBLE : View.GONE);
        }
        if (mFavoritesSection != null) {
            mFavoritesSection.setVisibility(
                    (showDirectory && mActiveFilter == FILTER_ALL && mHasFavorites)
                            ? View.VISIBLE : View.GONE);
        }
    }

    public void applySurfaces() {
        ZeroOneContactsStyleEngine.applyActivityChrome(mActivity);
        int bg = ZeroOneContactsStyleEngine.windowBg(mActivity);

        View contentFrame = mActivity.findViewById(R.id.content_frame);
        if (contentFrame != null) contentFrame.setBackgroundColor(bg);
        View root = mActivity.findViewById(R.id.root);
        if (root != null) root.setBackgroundColor(bg);
        if (mToolbarFrame != null) mToolbarFrame.setBackgroundColor(bg);
        // The list fragment's root draws ?attr/contact_browser_background (neutral1_900), which
        // showed as a grey band behind the cards under AMOLED black.
        View listLayout = mActivity.findViewById(R.id.pinned_header_list_layout);
        if (listLayout != null) listLayout.setBackgroundColor(bg);
        if (mToolbar != null) {
            mToolbar.setTitleTextColor(ZeroOneContactsStyleEngine.textPrimary(mActivity));
        }

        if (mSyncPill != null) {
            ZeroOneContactsStyleEngine.applyPillSurface(mSyncPill, false);
            mSyncPill.setTextColor(ZeroOneContactsStyleEngine.successText(mActivity));
        }

        if (mSearchPill != null) {
            mSearchPill.setBackground(ZeroOneContactsStyleEngine.createSearchPillDrawable(mActivity));
            mSearchPill.setElevation(ZeroOneContactsStyleEngine.isSoftDepth(mActivity)
                    ? ZeroOneContactsStyleEngine.dp(mActivity, 2.5f) : 0f);
        }
        if (mSearchIcon != null) {
            mSearchIcon.setImageTintList(
                    ColorStateList.valueOf(ZeroOneContactsStyleEngine.textSecondary(mActivity)));
        }
        if (mSearchHintText != null) {
            mSearchHintText.setTextColor(ZeroOneContactsStyleEngine.textSecondary(mActivity));
        }

        updateFilterChipStyles();

        if (mMyCardBanner != null) {
            ZeroOneContactsStyleEngine.applyHeroSurface(mMyCardBanner, 24f);
            int onHero = ZeroOneContactsStyleEngine.onPrimaryContainer(mActivity);
            if (mMyCardOverline != null) mMyCardOverline.setTextColor(onHero);
            if (mMyCardName != null) mMyCardName.setTextColor(onHero);
            if (mMyCardSub != null) mMyCardSub.setTextColor(onHero);
        }
        if (mMyCardAvatar != null) {
            ZeroOneContactsStyleEngine.applyAccentTile(
                    mMyCardAvatar, ZeroOneContactsStyleEngine.primary(mActivity), 16f);
            mMyCardAvatar.setTextColor(ZeroOneContactsStyleEngine.onPrimary(mActivity));
        }
        if (mMyCardQrBtn != null) {
            ZeroOneContactsStyleEngine.applyAccentTile(
                    mMyCardQrBtn, ZeroOneContactsStyleEngine.primary(mActivity), 16f);
            mMyCardQrBtn.setTextColor(ZeroOneContactsStyleEngine.onPrimary(mActivity));
        }

        if (mFavSectionLabel != null) {
            mFavSectionLabel.setTextColor(ZeroOneContactsStyleEngine.primary(mActivity));
        }
        if (mFavSectionMeta != null) {
            mFavSectionMeta.setTextColor(ZeroOneContactsStyleEngine.textSecondary(mActivity));
        }

        if (mDockCapsule != null) {
            ZeroOneContactsStyleEngine.applyDockCapsule(mDockCapsule);
        }
        updateNavState();

        if (mFabContainer != null) {
            ZeroOneContactsStyleEngine.applyFabSurface(mFabContainer);
        }
        if (mFabButton != null) {
            mFabButton.setColorFilter(ZeroOneContactsStyleEngine.onPrimary(mActivity));
        }
    }

    private void updateFilterChipStyles() {
        styleFilterChip(mChipAll, mActiveFilter == FILTER_ALL);
        styleFilterChip(mChipFavorites, mActiveFilter == FILTER_FAVORITES);
        styleFilterChip(mChipGoogle, mActiveFilter == FILTER_GOOGLE);
        styleFilterChip(mChipLocal, mActiveFilter == FILTER_LOCAL);
        styleFilterChip(mChipDuplicates, false);
    }

    private void styleFilterChip(TextView chip, boolean active) {
        if (chip == null) return;
        ZeroOneContactsStyleEngine.applyPillSurface(chip, active);
        chip.setTextColor(active
                ? ZeroOneContactsStyleEngine.onPrimaryContainer(mActivity)
                : ZeroOneContactsStyleEngine.textSecondary(mActivity));
    }

    private void updateNavState() {
        styleNavItem(mNavContacts, mActiveTab == 0);
        styleNavItem(mNavGroups, mActiveTab == 1);
        styleNavItem(mNavManage, false);
    }

    private void styleNavItem(TextView item, boolean active) {
        if (item == null) return;
        if (active) {
            ZeroOneContactsStyleEngine.applyPillSurface(item, true);
            item.setTextColor(ZeroOneContactsStyleEngine.onPrimaryContainer(mActivity));
        } else {
            item.setBackground(null);
            item.setElevation(0f);
            item.setTextColor(ZeroOneContactsStyleEngine.textSecondary(mActivity));
        }
    }

    private void refreshHeaderData() {
        mExecutor.execute(() -> {
            ZeroOneContactTools.SyncSummary sync =
                    ZeroOneContactTools.inspectSyncAndAccounts(mActivity);
            ZeroOneContactTools.MyCardInfo myCard =
                    ZeroOneContactTools.loadMyCard(mActivity);
            mMain.post(() -> {
                if (mActivity.isFinishing() || mActivity.isDestroyed()) return;
                mCachedMyCard = myCard;
                if (mSyncPill != null) {
                    if (sync.googleAccounts > 0) {
                        mSyncPill.setText(sync.googleAutoSyncEnabled
                                ? R.string.zo_pill_synced : R.string.zo_pill_sync_paused);
                    } else if (sync.cardDavAccounts > 0) {
                        mSyncPill.setText("↻ DAV");
                    } else {
                        mSyncPill.setText(R.string.zo_account_local);
                    }
                }
                String displayName = !TextUtils.isEmpty(myCard.name)
                        ? myCard.name : mActivity.getString(R.string.zo_my_card_title);
                if (mMyCardName != null) {
                    mMyCardName.setText(displayName);
                }
                if (mMyCardAvatar != null) {
                    mMyCardAvatar.setText(
                            ZeroOneContactsDirectoryCache.extractInitials(displayName));
                }
                if (mMyCardSub != null) {
                    String sub = !TextUtils.isEmpty(myCard.phone)
                            ? myCard.phone
                            : (!TextUtils.isEmpty(myCard.accountSummary)
                                    ? myCard.accountSummary
                                    : mActivity.getString(R.string.zo_my_card_sub_fallback));
                    mMyCardSub.setText(sub);
                }
            });
        });

        ZeroOneContactsDirectoryCache.refreshAsync(mActivity, favorites -> {
            if (mActivity.isFinishing() || mActivity.isDestroyed()) return;
            refreshFavoritesStrip(favorites);
            if (mCallbacks != null) {
                mCallbacks.onStyleChanged();
            }
        });
    }

    private void refreshFavoritesStrip(List<ZeroOneContactsDirectoryCache.FavoriteItem> favorites) {
        mHasFavorites = favorites != null && !favorites.isEmpty();
        if (mFavoritesStrip != null && mHasFavorites) {
            ZeroOneContactsDirectoryCache.populateFavoritesStrip(
                    mActivity, mFavoritesStrip, favorites);
        }
        updateTopSectionsVisibility();
    }

    private void openMyQr() {
        String name = (mCachedMyCard != null && !TextUtils.isEmpty(mCachedMyCard.name))
                ? mCachedMyCard.name : mActivity.getString(R.string.zo_my_card_title);
        String phone = mCachedMyCard != null ? mCachedMyCard.phone : "";
        String email = mCachedMyCard != null ? mCachedMyCard.email : "";
        ZeroOneQrDialog.show(mActivity, name, phone, email);
    }

    private void openManageHub() {
        mActivity.startActivity(new Intent(mActivity, ZeroOneManageActivity.class));
    }
}
