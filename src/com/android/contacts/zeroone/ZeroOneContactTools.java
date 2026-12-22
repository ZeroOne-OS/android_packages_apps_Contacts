/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.ContactsContract.AggregationExceptions;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.Profile;
import android.provider.ContactsContract.RawContacts;
import android.text.TextUtils;
import android.util.Log;

import com.android.vcard.VCardComposer;
import com.android.vcard.VCardConfig;

import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Production-safe ContactsProvider utilities for ZeroOne Contacts 2.0:
 * - Multi-account Sync Hub status (Google GMS, CardDAV/DAVx5, Local, SIM) + manual sync trigger
 * - Smart Duplicate Scanner & Lossless Aggregation Merger
 * - Numbers without a country code
 * - Backup to a file
 * - My Card (Profile) reader for instant QR sharing
 */
public final class ZeroOneContactTools {

    private static final String TAG = "ZeroOneContactTools";

    private ZeroOneContactTools() {}

    public static final class SyncSummary {
        public int googleAccounts;
        public int cardDavAccounts;
        public boolean googleAutoSyncEnabled;
        public boolean anySyncActive;
        public String primaryGoogleEmail;
        public int googleContacts;
        public int cardDavContacts;
        public int localContacts;
        public int simContacts;
    }

    /** Contacts that share a number, so they are probably the same person. */
    public static final class DuplicateGroup {
        public String key;
        public final List<Person> people = new ArrayList<>();
        public final List<Long> rawContactIds = new ArrayList<>();
    }

    /** A contact, with what is needed to show it. */
    public static final class Person {
        public long contactId;
        public String lookupKey;
        public String name;
        public String phone;
        public long photoId;
        public int source;
    }

    public static final class NormalizeCandidate {
        public long dataId;
        public String displayName;
        public String oldNumber;
        public String newNumber;
    }

    public static final class MyCardInfo {
        public String name;
        public String phone;
        public String email;
        public String accountSummary;
    }

    public static SyncSummary inspectSyncAndAccounts(Context context) {
        SyncSummary s = new SyncSummary();
        try {
            AccountManager am = AccountManager.get(context);
            Account[] accounts = am.getAccounts();
            for (Account acc : accounts) {
                if ("com.google".equals(acc.type)) {
                    s.googleAccounts++;
                    if (s.primaryGoogleEmail == null) {
                        s.primaryGoogleEmail = acc.name;
                    }
                    if (ContentResolver.getSyncAutomatically(acc, ContactsContract.AUTHORITY)) {
                        s.googleAutoSyncEnabled = true;
                    }
                    if (ContentResolver.isSyncActive(acc, ContactsContract.AUTHORITY)) {
                        s.anySyncActive = true;
                    }
                } else if (isCardDavType(acc.type)) {
                    s.cardDavAccounts++;
                    if (ContentResolver.isSyncActive(acc, ContactsContract.AUTHORITY)) {
                        s.anySyncActive = true;
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Account inspection failed", e);
        }

        // Count non-deleted raw contacts by account type
        ContentResolver cr = context.getContentResolver();
        try (Cursor c = cr.query(
                RawContacts.CONTENT_URI,
                new String[]{RawContacts.ACCOUNT_TYPE},
                RawContacts.DELETED + "=0",
                null,
                null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String type = c.getString(0);
                    if ("com.google".equals(type)) {
                        s.googleContacts++;
                    } else if (isCardDavType(type)) {
                        s.cardDavContacts++;
                    } else if (isSimType(type)) {
                        s.simContacts++;
                    } else {
                        s.localContacts++;
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "RawContacts count query failed", e);
        }
        return s;
    }

    public static int triggerSyncNow(Context context) {
        int triggered = 0;
        try {
            AccountManager am = AccountManager.get(context);
            for (Account acc : am.getAccounts()) {
                if ("com.google".equals(acc.type) || isCardDavType(acc.type)) {
                    Bundle extras = new Bundle();
                    extras.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true);
                    extras.putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true);
                    ContentResolver.requestSync(acc, ContactsContract.AUTHORITY, extras);
                    triggered++;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "triggerSyncNow failed", e);
        }
        return triggered;
    }

    /** Contacts with the same number, however it is written, except those the user keeps apart. */
    public static List<DuplicateGroup> scanDuplicateContacts(Context context) {
        Map<String, Map<Long, Person>> byNumber = new LinkedHashMap<>();
        Map<String, Set<Long>> rawIds = new HashMap<>();
        String[] proj = {
                Phone.CONTACT_ID,
                Phone.RAW_CONTACT_ID,
                Phone.DISPLAY_NAME_PRIMARY,
                Phone.NUMBER,
                Phone.LOOKUP_KEY,
                Phone.PHOTO_ID,
        };
        try (Cursor c = context.getContentResolver().query(
                Phone.CONTENT_URI, proj, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String key = canonicalPhoneKey(context, c.getString(3));
                if (key == null) continue;
                long contactId = c.getLong(0);
                Map<Long, Person> people =
                        byNumber.computeIfAbsent(key, k -> new LinkedHashMap<>());
                if (!people.containsKey(contactId)) {
                    Person person = new Person();
                    person.contactId = contactId;
                    person.name = c.getString(2);
                    person.phone = c.getString(3);
                    person.lookupKey = c.getString(4);
                    person.photoId = c.getLong(5);
                    ZeroOneContactsDirectoryCache.ContactMeta meta =
                            ZeroOneContactsDirectoryCache.getMeta(contactId);
                    person.source = meta == null
                            ? ZeroOneContactsDirectoryCache.SOURCE_LOCAL : meta.source;
                    people.put(contactId, person);
                }
                rawIds.computeIfAbsent(key, k -> new HashSet<>()).add(c.getLong(1));
            }
        } catch (Exception e) {
            Log.w(TAG, "scanDuplicateContacts failed", e);
        }

        Set<String> apart = ZeroOneContactsPrefs.getKeptApart(context);
        Set<Set<Long>> seen = new HashSet<>();
        List<DuplicateGroup> groups = new ArrayList<>();
        for (Map.Entry<String, Map<Long, Person>> entry : byNumber.entrySet()) {
            Map<Long, Person> people = entry.getValue();
            // Two people with two numbers in common are asked about once
            if (people.size() < 2 || apart.contains(entry.getKey())
                    || !seen.add(new HashSet<>(people.keySet()))) {
                continue;
            }
            DuplicateGroup group = new DuplicateGroup();
            group.key = entry.getKey();
            group.people.addAll(people.values());
            group.rawContactIds.addAll(rawIds.get(entry.getKey()));
            groups.add(group);
        }
        return groups;
    }

    /** Contacts that can neither be called nor written to. */
    public static List<Person> scanWithoutNumber(Context context) {
        Set<Long> withMail = new HashSet<>();
        ContentResolver cr = context.getContentResolver();
        try (Cursor c = cr.query(Email.CONTENT_URI, new String[] {Email.CONTACT_ID},
                null, null, null)) {
            while (c != null && c.moveToNext()) withMail.add(c.getLong(0));
        }
        List<Person> people = new ArrayList<>();
        try (Cursor c = cr.query(ContactsContract.Contacts.CONTENT_URI, new String[] {
                ContactsContract.Contacts._ID,
                ContactsContract.Contacts.LOOKUP_KEY,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                ContactsContract.Contacts.PHOTO_ID,
        }, ContactsContract.Contacts.HAS_PHONE_NUMBER + "=0", null,
                ContactsContract.Contacts.SORT_KEY_PRIMARY)) {
            while (c != null && c.moveToNext()) {
                if (withMail.contains(c.getLong(0))) continue;
                Person person = new Person();
                person.contactId = c.getLong(0);
                person.lookupKey = c.getString(1);
                person.name = c.getString(2);
                person.photoId = c.getLong(3);
                people.add(person);
            }
        }
        return people;
    }

    /**
     * Losslessly merges duplicate raw contacts using ContactsProvider AggregationExceptions
     * (TYPE_KEEP_TOGETHER), preserving all fields and syncing cleanly.
     */
    public static int mergeDuplicates(Context context, List<DuplicateGroup> groups) {
        if (groups == null || groups.isEmpty()) return 0;
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        int mergedGroups = 0;
        for (DuplicateGroup g : groups) {
            if (g.rawContactIds.size() < 2) continue;
            long anchor = g.rawContactIds.get(0);
            for (int i = 1; i < g.rawContactIds.size(); i++) {
                long other = g.rawContactIds.get(i);
                ops.add(ContentProviderOperation.newUpdate(AggregationExceptions.CONTENT_URI)
                        .withValue(AggregationExceptions.TYPE,
                                AggregationExceptions.TYPE_KEEP_TOGETHER)
                        .withValue(AggregationExceptions.RAW_CONTACT_ID1, anchor)
                        .withValue(AggregationExceptions.RAW_CONTACT_ID2, other)
                        .build());
            }
            mergedGroups++;
        }
        if (ops.isEmpty()) return 0;
        try {
            applyInChunks(context.getContentResolver(), ops);
            return mergedGroups;
        } catch (Exception e) {
            Log.e(TAG, "mergeDuplicates batch failed", e);
            return 0;
        }
    }

    /** Numbers saved as they are dialed inside the country, with how they are written abroad. */
    public static List<NormalizeCandidate> scanLocalNumbers(Context context) {
        List<NormalizeCandidate> out = new ArrayList<>();
        String[] proj = {Phone._ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER};
        try (Cursor c = context.getContentResolver().query(
                Phone.CONTENT_URI, proj, null, null, Phone.SORT_KEY_PRIMARY)) {
            while (c != null && c.moveToNext()) {
                String number = c.getString(2);
                String international = ZeroOneDirectActions.toInternational(context, number);
                if (international == null) continue;
                NormalizeCandidate candidate = new NormalizeCandidate();
                candidate.dataId = c.getLong(0);
                candidate.displayName = c.getString(1);
                candidate.oldNumber = number;
                candidate.newNumber = international;
                out.add(candidate);
            }
        } catch (Exception e) {
            Log.w(TAG, "scanLocalNumbers failed", e);
        }
        return out;
    }

    public static int applyNumberNormalization(
            Context context, List<NormalizeCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) return 0;
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        for (NormalizeCandidate nc : candidates) {
            ops.add(ContentProviderOperation.newUpdate(Data.CONTENT_URI)
                    .withSelection(Data._ID + "=?", new String[]{String.valueOf(nc.dataId)})
                    .withValue(Phone.NUMBER, nc.newNumber)
                    .build());
        }
        try {
            applyInChunks(context.getContentResolver(), ops);
            return candidates.size();
        } catch (Exception e) {
            Log.e(TAG, "applyNumberNormalization failed", e);
            return 0;
        }
    }

    /**
     * Writes all contacts, with everything that is saved about them, to a file.
     *
     * @return how many contacts were written, or -1 when it failed
     */
    public static int exportAllToVCardUri(Context context, Uri destUri) {
        VCardComposer composer = new VCardComposer(context, VCardConfig.VCARD_TYPE_V30_GENERIC, true);
        try (OutputStream stream = context.getContentResolver().openOutputStream(destUri, "wt")) {
            if (stream == null) return -1;
            if (!composer.init(ContactsContract.Contacts.CONTENT_URI,
                    new String[] {ContactsContract.Contacts._ID}, null, null, null,
                    ContactsContract.RawContactsEntity.CONTENT_URI)) {
                return VCardComposer.FAILURE_REASON_NO_ENTRY.equals(composer.getErrorReason())
                        ? 0 : -1;
            }
            Writer writer = new BufferedWriter(
                    new OutputStreamWriter(stream, StandardCharsets.UTF_8));
            int count = 0;
            while (!composer.isAfterLast()) {
                writer.write(composer.createOneEntry());
                count++;
            }
            writer.flush();
            return count;
        } catch (Exception e) {
            Log.e(TAG, "Writing the contacts failed", e);
            return -1;
        } finally {
            composer.terminate();
        }
    }

    public static int countContacts(Context context) {
        try (Cursor c = context.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI,
                new String[] {ContactsContract.Contacts._ID}, null, null, null)) {
            return c == null ? 0 : c.getCount();
        }
    }

    /** Numbers (or mail addresses) of the contacts, the preferred one of each. */
    public static List<String> addressesOf(Context context, Set<Long> contactIds, boolean mail) {
        Map<Long, String> found = new LinkedHashMap<>();
        Uri uri = mail ? Email.CONTENT_URI : Phone.CONTENT_URI;
        // CONTACT_ID, DATA1 and IS_SUPER_PRIMARY are the same columns for both; a mobile number is
        // better for a message than another one
        String order = Data.IS_SUPER_PRIMARY + " DESC, " + Data.IS_PRIMARY + " DESC"
                + (mail ? "" : ", " + Phone.TYPE + "=" + Phone.TYPE_MOBILE + " DESC");
        try (Cursor c = context.getContentResolver().query(uri,
                new String[] {Data.CONTACT_ID, Data.DATA1}, null, null, order)) {
            while (c != null && c.moveToNext()) {
                long id = c.getLong(0);
                String address = c.getString(1);
                if (contactIds.contains(id) && !TextUtils.isEmpty(address)) {
                    found.putIfAbsent(id, address);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Reading addresses failed", e);
        }
        return new ArrayList<>(found.values());
    }

    public static MyCardInfo loadMyCard(Context context) {
        MyCardInfo info = new MyCardInfo();
        ContentResolver cr = context.getContentResolver();
        try (Cursor c = cr.query(
                Profile.CONTENT_URI,
                new String[]{Profile.DISPLAY_NAME_PRIMARY},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                info.name = c.getString(0);
            }
        } catch (Exception ignored) {}

        Uri profileDataUri = Uri.withAppendedPath(Profile.CONTENT_URI,
                ContactsContract.Contacts.Data.CONTENT_DIRECTORY);
        try (Cursor c = cr.query(
                profileDataUri,
                new String[]{Data.MIMETYPE, Data.DATA1},
                null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String mime = c.getString(0);
                    String val = c.getString(1);
                    if (Phone.CONTENT_ITEM_TYPE.equals(mime) && TextUtils.isEmpty(info.phone)) {
                        info.phone = val;
                    } else if (Email.CONTENT_ITEM_TYPE.equals(mime)
                            && TextUtils.isEmpty(info.email)) {
                        info.email = val;
                    }
                }
            }
        } catch (Exception ignored) {}

        SyncSummary sync = inspectSyncAndAccounts(context);
        if (TextUtils.isEmpty(info.email) && !TextUtils.isEmpty(sync.primaryGoogleEmail)) {
            info.email = sync.primaryGoogleEmail;
        }
        info.accountSummary = sync.googleAccounts > 0
                ? sync.primaryGoogleEmail
                : "Local Device";
        return info;
    }

    private static void applyInChunks(
            ContentResolver cr, List<ContentProviderOperation> ops) throws Exception {
        final int chunkSize = 200;
        for (int i = 0; i < ops.size(); i += chunkSize) {
            ArrayList<ContentProviderOperation> chunk = new ArrayList<>(
                    ops.subList(i, Math.min(ops.size(), i + chunkSize)));
            cr.applyBatch(ContactsContract.AUTHORITY, chunk);
        }
    }

    private static String canonicalPhoneKey(Context context, String raw) {
        String intl = ZeroOneDirectActions.toInternationalDigits(context, raw);
        if (intl.length() < 8) return null;
        return intl.length() > 10 ? intl.substring(intl.length() - 10) : intl;
    }

    private static boolean isCardDavType(String type) {
        if (TextUtils.isEmpty(type)) return false;
        String low = type.toLowerCase();
        return low.contains("carddav") || low.contains("davx") || low.contains("bitfire")
                || low.contains("nextcloud") || low.contains("owncloud");
    }

    private static boolean isSimType(String type) {
        if (TextUtils.isEmpty(type)) return false;
        String low = type.toLowerCase();
        return low.contains("sim") || low.contains("usim") || low.contains("icc");
    }
}
