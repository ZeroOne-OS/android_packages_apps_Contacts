/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract.CommonDataKinds.GroupMembership;
import android.provider.ContactsContract.Data;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.android.contacts.ContactPhotoManager;
import com.android.contacts.GroupListLoader;
import com.android.contacts.R;
import com.android.contacts.group.GroupListItem;
import com.android.contacts.group.GroupUtil;

import org.zeroone.support.appstyle.ZeroOneDockInsets;
import org.zeroone.support.appstyle.ZeroOnePalette;
import org.zeroone.support.appstyle.ZeroOneUi;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The page with groups. A group can be written to as a whole, without opening it. */
public final class ZeroOneGroupsPanel {
    private static final String TAG = "ZeroOneGroupsPanel";
    private static final int FACES = 3;

    public interface Callbacks {
        void onOpenGroup(long groupId);
        void onCreateGroup();
    }

    private static final class Face {
        long contactId;
        long photoId;
        String name;
        String lookupKey;
    }

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private final ScrollView mScroll;
    private final LinearLayout mContainer;
    private List<GroupListItem> mGroups = new ArrayList<>();
    private Map<Long, List<Face>> mFaces = new LinkedHashMap<>();
    private boolean mLoaded;
    private int mLoadGeneration;

    public ZeroOneGroupsPanel(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;
        mScroll = new ScrollView(activity);
        mScroll.setClipToPadding(false);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setFillViewport(true);
        mScroll.setVisibility(View.GONE);
        mContainer = new LinearLayout(activity);
        mContainer.setOrientation(LinearLayout.VERTICAL);
        mContainer.setPadding(dp(12f), dp(4f), dp(12f), dp(16f));
        mScroll.addView(mContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Adds the page on top of {@code host}, hidden. */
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
            Map<Long, List<Face>> faces = new LinkedHashMap<>();
            try (Cursor c = new GroupListLoader(app).loadInBackground()) {
                int i = 0;
                while (c != null && c.moveToNext()) {
                    groups.add(GroupUtil.getGroupListItem(c, i++));
                }
                faces.putAll(members(app));
            } catch (RuntimeException e) {
                Log.w(TAG, "Loading groups failed", e);
            }
            mMain.post(() -> {
                if (generation != mLoadGeneration || mActivity.isDestroyed()) return;
                mGroups = groups;
                mFaces = faces;
                mLoaded = true;
                render();
            });
        });
    }

    /** Who is in which group. */
    private static Map<Long, List<Face>> members(Context context) {
        Map<Long, List<Face>> groups = new LinkedHashMap<>();
        Map<Long, Set<Long>> seen = new LinkedHashMap<>();
        try (Cursor c = context.getContentResolver().query(Data.CONTENT_URI, new String[] {
                GroupMembership.GROUP_ROW_ID, Data.CONTACT_ID, Data.PHOTO_ID,
                Data.DISPLAY_NAME_PRIMARY, Data.LOOKUP_KEY,
        }, Data.MIMETYPE + "=?", new String[] {GroupMembership.CONTENT_ITEM_TYPE},
                Data.SORT_KEY_PRIMARY)) {
            while (c != null && c.moveToNext()) {
                long group = c.getLong(0);
                if (!seen.computeIfAbsent(group, k -> new HashSet<>()).add(c.getLong(1))) continue;
                Face face = new Face();
                face.contactId = c.getLong(1);
                face.photoId = c.getLong(2);
                face.name = c.getString(3);
                face.lookupKey = c.getString(4);
                groups.computeIfAbsent(group, k -> new ArrayList<>()).add(face);
            }
        }
        return groups;
    }

    private void render() {
        mContainer.removeAllViews();
        mScroll.setBackgroundColor(ZeroOnePalette.canvas(mActivity));
        if (!mLoaded) return;
        if (mGroups.isEmpty()) {
            LinearLayout page = ZeroOneUi.empty(mActivity, R.drawable.ic_zo_groups,
                    mActivity.getString(R.string.zo_groups_none),
                    mActivity.getString(R.string.zo_groups_empty),
                    mActivity.getString(R.string.zo_groups_create),
                    v -> mCallbacks.onCreateGroup());
            page.setPadding(dp(36f), dp(96f), dp(36f), dp(24f));
            mContainer.addView(page);
            return;
        }
        // Show the account only when groups come from more than one account.
        Set<String> accounts = new HashSet<>();
        for (GroupListItem g : mGroups) accounts.add(g.getAccountType() + "/" + g.getAccountName());
        for (GroupListItem group : mGroups) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(8f);
            mContainer.addView(card(group, accounts.size() > 1), params);
        }
    }

    private View card(GroupListItem group, boolean showAccount) {
        List<Face> faces = mFaces.getOrDefault(group.getGroupId(), new ArrayList<>());
        LinearLayout card = new LinearLayout(mActivity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16f), dp(16f), dp(14f), dp(14f));
        card.setBackground(ZeroOneUi.pressable(
                mActivity, ZeroOnePalette.surfaceLow(mActivity), 24f));
        card.setFocusable(true);
        card.setOnClickListener(v -> mCallbacks.onOpenGroup(group.getGroupId()));

        LinearLayout top = new LinearLayout(mActivity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = new LinearLayout(mActivity);
        words.setOrientation(LinearLayout.VERTICAL);
        String title = TextUtils.isEmpty(group.getTitle()) ? "?" : group.getTitle();
        TextView name = ZeroOneUi.text(mActivity, title, 19f,
                ZeroOnePalette.textPrimary(mActivity), true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(name);
        String people = mActivity.getResources().getQuantityString(
                R.plurals.zo_group_members, faces.size(), faces.size());
        words.addView(ZeroOneUi.text(mActivity,
                showAccount && !TextUtils.isEmpty(group.getAccountName())
                        ? people + ", " + group.getAccountName() : people, 14.5f,
                ZeroOnePalette.textSecondary(mActivity), false));
        top.addView(words, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        for (int i = 0; i < Math.min(FACES, faces.size()); i++) {
            top.addView(face(faces.get(i)), faceParams(i));
        }
        card.addView(top);

        if (!faces.isEmpty()) {
            LinearLayout buttons = new LinearLayout(mActivity);
            buttons.setPadding(0, dp(14f), 0, 0);
            Set<Long> ids = new HashSet<>();
            for (Face face : faces) ids.add(face.contactId);
            addButton(buttons, R.string.zo_group_message, v -> write(ids, false));
            addButton(buttons, R.string.zo_group_mail, v -> write(ids, true));
            card.addView(buttons, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return card;
    }

    private void addButton(LinearLayout row, int label, View.OnClickListener listener) {
        TextView button = ZeroOneUi.button(mActivity, mActivity.getString(label), false);
        button.setPadding(dp(8f), dp(6f), dp(8f), dp(6f));
        button.setOnClickListener(listener);
        row.addView(button, ZeroOneUi.share(mActivity));
    }

    private View face(Face face) {
        ImageView view = new ImageView(mActivity);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int edge = dp(2f);
        view.setPadding(edge, edge, edge, edge);
        view.setBackground(ZeroOneUi.shape(ZeroOnePalette.surfaceLow(mActivity), dp(14f)));
        ZeroOneUi.round(view, 14f);
        ContactPhotoManager.getInstance(mActivity).loadThumbnail(view, face.photoId, false, false,
                new ContactPhotoManager.DefaultImageRequest(face.name, face.lookupKey, false));
        return view;
    }

    /** The faces lie a little over each other. */
    private LinearLayout.LayoutParams faceParams(int index) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(40f), dp(40f));
        if (index > 0) params.setMarginStart(-dp(9f));
        return params;
    }

    private void write(Set<Long> contactIds, boolean mail) {
        Context app = mActivity.getApplicationContext();
        mExecutor.execute(() -> {
            List<String> addresses = ZeroOneContactTools.addressesOf(app, contactIds, mail);
            mMain.post(() -> {
                if (!mActivity.isDestroyed()) {
                    writeTo(mActivity, addresses, contactIds.size(), mail);
                }
            });
        });
    }

    /** Writes to everybody in a group. */
    public static void writeToGroup(Activity activity, long groupId, boolean mail) {
        Context app = activity.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Set<Long> ids = new HashSet<>();
            List<String> addresses = new ArrayList<>();
            try {
                for (Face face : members(app).getOrDefault(groupId, new ArrayList<>())) {
                    ids.add(face.contactId);
                }
                addresses.addAll(ZeroOneContactTools.addressesOf(app, ids, mail));
            } catch (RuntimeException e) {
                Log.w(TAG, "Reading the group failed", e);
            }
            main.post(() -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    writeTo(activity, addresses, ids.size(), mail);
                }
            });
        }, "zo-group-write").start();
    }

    /** Starts one message to everybody, and says so when somebody could not be included. */
    static void writeTo(Activity activity, List<String> addresses, int people, boolean mail) {
        if (addresses.isEmpty()) {
            Toast.makeText(activity, mail ? R.string.zo_group_no_mail : R.string.zo_group_no_number,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.fromParts(
                mail ? "mailto" : "smsto", TextUtils.join(mail ? "," : ";", addresses), null));
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        int missing = people - addresses.size();
        if (missing > 0) {
            Toast.makeText(activity, activity.getString(
                    R.string.zo_group_missing, missing), Toast.LENGTH_LONG).show();
        }
    }

    private int dp(float value) {
        return ZeroOneUi.dp(mActivity, value);
    }
}
