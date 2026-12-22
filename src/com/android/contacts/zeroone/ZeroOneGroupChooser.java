/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;

import com.android.contacts.GroupListLoader;
import com.android.contacts.R;
import com.android.contacts.group.GroupListItem;
import com.android.contacts.group.GroupUtil;
import com.android.contacts.group.UpdateGroupMembersAsyncTask;

import org.zeroone.support.appstyle.ZeroOneSheet;
import org.zeroone.support.appstyle.ZeroOneUi;

import java.util.ArrayList;
import java.util.List;

/** Asks which group chosen contacts are put in. */
public final class ZeroOneGroupChooser {

    private ZeroOneGroupChooser() {}

    /** @param done run when the contacts are on their way to the group */
    public static void show(Activity activity, long[] contactIds, Runnable done) {
        Context app = activity.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            List<GroupListItem> groups = new ArrayList<>();
            try (Cursor c = new GroupListLoader(app).loadInBackground()) {
                int i = 0;
                while (c != null && c.moveToNext()) {
                    GroupListItem group = GroupUtil.getGroupListItem(c, i++);
                    if (!group.isReadOnly()) groups.add(group);
                }
            } catch (RuntimeException e) {
                android.util.Log.w("ZeroOneGroupChooser", "Loading groups failed", e);
            }
            main.post(() -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    ask(activity, groups, contactIds, done);
                }
            });
        }, "zo-groups").start();
    }

    private static void ask(Activity activity, List<GroupListItem> groups, long[] contactIds,
            Runnable done) {
        ZeroOneSheet sheet = new ZeroOneSheet(activity);
        sheet.addTitle(activity.getString(R.string.zo_group_which));
        if (groups.isEmpty()) {
            sheet.content().addView(ZeroOneUi.row(activity, R.drawable.ic_zo_groups,
                    activity.getString(R.string.zo_groups_none),
                    activity.getString(R.string.zo_groups_empty), null, v -> sheet.close()));
        }
        for (GroupListItem group : groups) {
            sheet.content().addView(ZeroOneUi.row(activity, R.drawable.ic_zo_groups,
                    group.getTitle(), group.getAccountName(), null, v -> {
                        sheet.close();
                        // Contacts of another account cannot be in this group and are left out
                        new UpdateGroupMembersAsyncTask(UpdateGroupMembersAsyncTask.TYPE_ADD,
                                activity.getApplicationContext(), contactIds, group.getGroupId(),
                                group.getAccountName(), group.getAccountType(),
                                group.getDataSet()).execute();
                        done.run();
                    }));
        }
        sheet.show((ViewGroup) activity.getWindow().getDecorView(), null);
    }
}
