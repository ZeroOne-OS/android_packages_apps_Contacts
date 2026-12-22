/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.android.contacts.R;
import com.android.contacts.activities.SimImportActivity;

import org.zeroone.support.appstyle.ZeroOnePalette;
import org.zeroone.support.appstyle.ZeroOneUi;

/** What the main screen shows before there is any contact: the ways to get some. */
public final class ZeroOneEmptyContacts {

    private ZeroOneEmptyContacts() {}

    public static View create(Activity activity) {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        int side = ZeroOneUi.dp(activity, 12f);
        column.setPadding(side, 0, side, ZeroOneUi.dp(activity, 24f));
        LinearLayout top = ZeroOneUi.empty(activity, R.drawable.ic_zo_people,
                activity.getString(R.string.zo_empty_title), null, null, null);
        top.setPadding(0, ZeroOneUi.dp(activity, 72f), 0, ZeroOneUi.dp(activity, 36f));
        column.addView(top);
        column.addView(ZeroOneUi.row(activity, R.drawable.ic_zo_account,
                activity.getString(R.string.zo_empty_account),
                activity.getString(R.string.zo_empty_account_text), null,
                v -> ZeroOneTidyPanel.addAccount(activity)));
        column.addView(ZeroOneUi.row(activity, R.drawable.ic_zo_sim,
                activity.getString(R.string.zo_empty_sim), null, null,
                v -> activity.startActivity(new Intent(activity, SimImportActivity.class))));
        column.addView(ZeroOneUi.row(activity, R.drawable.ic_zo_open_file,
                activity.getString(R.string.zo_backup_import),
                activity.getString(R.string.zo_backup_import_text), null,
                v -> activity.startActivity(ZeroOneManageActivity.intent(
                        activity, ZeroOneManageActivity.PAGE_BACKUP))));

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(ZeroOnePalette.canvas(activity));
        scroll.setClipToPadding(false);
        scroll.setVisibility(View.GONE);
        scroll.addView(column, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return scroll;
    }
}
