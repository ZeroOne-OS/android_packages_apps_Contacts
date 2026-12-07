/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.widget.Toolbar;

import com.android.contacts.R;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Manages ZeroOne Contacts 2.0 live chrome in PeopleActivity:
 * - Editorial toolbar colors + 1-tap Style Switcher (M3 Expressive <-> Soft Depth) + Sync pill
 * - My Card banner with instant offline QR vCard button
 * - Floating pill bottom navigation dock (Contacts | Groups | Manage) + detached squircle FAB
 */
public final class ZeroOnePeopleChromeHelper {

    public interface NavigationCallbacks {
        void onSelectContactsTab();
        void onSelectGroupsTab();
    }

    private final Activity mActivity;
    private final NavigationCallbacks mCallbacks;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private View mToolbarFrame;
    private Toolbar mToolbar;
    private TextView mSyncPill;
    private TextView mStylePill;

    private View mMyCardBanner;
    private TextView mMyCardName;
    private TextView mMyCardSub;
    private TextView mMyCardQrBtn;

    private View mDockCapsule;
    private TextView mNavContacts;
    private TextView mNavGroups;
    private TextView mNavManage;

    private View mFabContainer;
    private ImageButton mFabButton;

    private ZeroOneContactTools.MyCardInfo mCachedMyCard;
    private int mActiveTab = 0; // 0 = Contacts, 1 = Groups

    public ZeroOnePeopleChromeHelper(Activity activity, NavigationCallbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;
    }

    public void attach() {
        mToolbarFrame = mActivity.findViewById(R.id.toolbar_frame);
        mToolbar = mActivity.findViewById(R.id.toolbar);
        mSyncPill = mActivity.findViewById(R.id.zo_sync_pill);
        mStylePill = mActivity.findViewById(R.id.zo_style_pill);

        mMyCardBanner = mActivity.findViewById(R.id.zo_my_card_banner);
        mMyCardName = mActivity.findViewById(R.id.zo_my_card_name);
        mMyCardSub = mActivity.findViewById(R.id.zo_my_card_sub);
        mMyCardQrBtn = mActivity.findViewById(R.id.zo_my_card_qr_btn);

        mDockCapsule = mActivity.findViewById(R.id.zo_bottom_dock_capsule);
        mNavContacts = mActivity.findViewById(R.id.zo_nav_contacts);
        mNavGroups = mActivity.findViewById(R.id.zo_nav_groups);
        mNavManage = mActivity.findViewById(R.id.zo_nav_manage);

        mFabContainer = mActivity.findViewById(R.id.floating_action_button_container);
        mFabButton = mActivity.findViewById(R.id.floating_action_button);

        if (mSyncPill != null) {
            mSyncPill.setOnClickListener(v -> openManageHub());
        }
        if (mStylePill != null) {
            mStylePill.setOnClickListener(v -> {
                ZeroOneContactsPrefs.toggleUiStyle(mActivity);
                applySurfaces();
                Toast.makeText(mActivity,
                        ZeroOneContactsPrefs.isSoftDepth(mActivity)
                                ? R.string.zo_style_soft_depth : R.string.zo_style_expressive,
                        Toast.LENGTH_SHORT).show();
            });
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
                updateNavState();
                if (mCallbacks != null) mCallbacks.onSelectContactsTab();
            });
        }
        if (mNavGroups != null) {
            mNavGroups.setOnClickListener(v -> {
                mActiveTab = 1;
                updateNavState();
                if (mCallbacks != null) mCallbacks.onSelectGroupsTab();
            });
        }
        if (mNavManage != null) {
            mNavManage.setOnClickListener(v -> openManageHub());
        }

        applySurfaces();
        refreshHeaderData();
    }

    public void onResume() {
        applySurfaces();
        refreshHeaderData();
    }

    public void onDestroy() {
        mExecutor.shutdownNow();
    }

    public void setActiveTab(int tab) {
        mActiveTab = tab;
        updateNavState();
        if (mMyCardBanner != null) {
            mMyCardBanner.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        }
    }

    public void setChromeVisible(boolean visible) {
        int vis = visible ? View.VISIBLE : View.GONE;
        if (mMyCardBanner != null) {
            mMyCardBanner.setVisibility((visible && mActiveTab == 0) ? View.VISIBLE : View.GONE);
        }
        if (mDockCapsule != null) {
            mDockCapsule.setVisibility(vis);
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
        if (mToolbar != null) {
            mToolbar.setTitleTextColor(ZeroOneContactsStyleEngine.textPrimary(mActivity));
        }

        if (mSyncPill != null) {
            ZeroOneContactsStyleEngine.applyPillSurface(mSyncPill, false);
            mSyncPill.setTextColor(ZeroOneContactsStyleEngine.successText(mActivity));
        }
        if (mStylePill != null) {
            mStylePill.setText(ZeroOneContactsPrefs.isSoftDepth(mActivity) ? "◈ Soft" : "✦ M3");
            ZeroOneContactsStyleEngine.applyPillSurface(mStylePill, true);
            mStylePill.setTextColor(ZeroOneContactsStyleEngine.onPrimaryContainer(mActivity));
        }

        if (mMyCardBanner != null) {
            ZeroOneContactsStyleEngine.applyHeroSurface(mMyCardBanner, 24f);
            int onHero = ZeroOneContactsStyleEngine.onPrimaryContainer(mActivity);
            if (mMyCardName != null) mMyCardName.setTextColor(onHero);
            if (mMyCardSub != null) mMyCardSub.setTextColor(onHero);
        }
        if (mMyCardQrBtn != null) {
            ZeroOneContactsStyleEngine.applyAccentTile(
                    mMyCardQrBtn, ZeroOneContactsStyleEngine.primary(mActivity), 16f);
            mMyCardQrBtn.setTextColor(ZeroOneContactsStyleEngine.onPrimary(mActivity));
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
                if (mMyCardName != null) {
                    mMyCardName.setText(!TextUtils.isEmpty(myCard.name)
                            ? myCard.name : mActivity.getString(R.string.zo_my_card_title));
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
