/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the contacts in a file in Documents/Contacts, where any computer or other phone can read
 * them: when the user asks for it, and once a month when that is switched on.
 */
public class ZeroOneBackup extends JobService {

    private static final String TAG = "ZeroOneBackup";
    public static final String FOLDER = Environment.DIRECTORY_DOCUMENTS + "/Contacts/";
    private static final String NAME = "contacts-";
    private static final int JOB_ID = 0x5A01;
    private static final int KEEP = 3;

    /** Switches the monthly file on or off. */
    public static void setMonthly(Context context, boolean on) {
        ZeroOneContactsPrefs.setMonthlyBackup(context, on);
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        if (!on) {
            scheduler.cancel(JOB_ID);
            return;
        }
        scheduler.schedule(new JobInfo.Builder(JOB_ID,
                new ComponentName(context, ZeroOneBackup.class))
                .setPeriodic(TimeUnit.DAYS.toMillis(30), TimeUnit.DAYS.toMillis(5))
                .setRequiresCharging(true)
                .setPersisted(true)
                .build());
    }

    /**
     * Writes a new file and removes the oldest ones, so three stay. Not for the main thread.
     *
     * @return how many contacts were written, or -1 when it failed
     */
    public static int saveNow(Context context) {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, NAME
                + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.ROOT).format(new Date()) + ".vcf");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "text/x-vcard");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri file = null;
        try {
            file = resolver.insert(collection, values);
            if (file == null) return -1;
            int count = ZeroOneContactTools.exportAllToVCardUri(context, file);
            if (count <= 0) {
                resolver.delete(file, null, null);
                return count;
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(file, values, null, null);
            ZeroOneContactsPrefs.setLastBackup(context, System.currentTimeMillis());
            removeOldest(resolver, collection);
            return count;
        } catch (RuntimeException e) {
            Log.e(TAG, "Saving the contacts failed", e);
            if (file != null) resolver.delete(file, null, null);
            return -1;
        }
    }

    /** Only files this app made are seen here, so nothing of the user can be removed. */
    private static void removeOldest(ContentResolver resolver, Uri collection) {
        try (Cursor c = resolver.query(collection, new String[] {MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.RELATIVE_PATH + "=? AND "
                        + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE '" + NAME + "%.vcf' AND "
                        + MediaStore.MediaColumns.OWNER_PACKAGE_NAME + "=?",
                new String[] {FOLDER, "com.android.contacts"},
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            int seen = 0;
            while (c != null && c.moveToNext()) {
                if (++seen > KEEP) {
                    resolver.delete(ContentUris.withAppendedId(collection, c.getLong(0)),
                            null, null);
                }
            }
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            int count = saveNow(getApplicationContext());
            jobFinished(params, count < 0);
        }, "zo-contacts-backup").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
