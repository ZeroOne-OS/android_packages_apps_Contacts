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

import java.io.OutputStream;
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
 * - Batch Indonesian 08xx -> +62 8xx Phone Normalizer
 * - Offline SAF vCard 3.0 Backup exporter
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

    public static final class DuplicateGroup {
        public String canonicalKey;
        public String displayName;
        public String samplePhone;
        public final List<Long> rawContactIds = new ArrayList<>();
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

    /**
     * Scans for contacts sharing the exact same canonical phone number across different
     * contact_ids (including mismatches like 0813... vs +62813...).
     */
    public static List<DuplicateGroup> scanDuplicateContacts(Context context) {
        Map<String, List<long[]>> keyToRows = new LinkedHashMap<>();
        Map<Long, String> rawToName = new HashMap<>();
        Map<Long, String> rawToPhone = new HashMap<>();

        ContentResolver cr = context.getContentResolver();
        String[] proj = {
                Phone.CONTACT_ID,
                Phone.RAW_CONTACT_ID,
                Phone.DISPLAY_NAME_PRIMARY,
                Phone.NUMBER
        };
        try (Cursor c = cr.query(Phone.CONTENT_URI, proj, null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    long contactId = c.getLong(0);
                    long rawId = c.getLong(1);
                    String name = c.getString(2);
                    String number = c.getString(3);
                    String key = canonicalPhoneKey(context, number);
                    if (key == null) continue;
                    List<long[]> list = keyToRows.get(key);
                    if (list == null) {
                        list = new ArrayList<>();
                        keyToRows.put(key, list);
                    }
                    list.add(new long[]{contactId, rawId});
                    if (!TextUtils.isEmpty(name)) rawToName.put(rawId, name);
                    if (!TextUtils.isEmpty(number)) rawToPhone.put(rawId, number);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "scanDuplicateContacts failed", e);
        }

        List<DuplicateGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<long[]>> entry : keyToRows.entrySet()) {
            Set<Long> distinctContactIds = new HashSet<>();
            Set<Long> distinctRawIds = new HashSet<>();
            for (long[] pair : entry.getValue()) {
                distinctContactIds.add(pair[0]);
                distinctRawIds.add(pair[1]);
            }
            if (distinctContactIds.size() >= 2 && distinctRawIds.size() >= 2) {
                DuplicateGroup g = new DuplicateGroup();
                g.canonicalKey = entry.getKey();
                g.rawContactIds.addAll(distinctRawIds);
                long firstRaw = g.rawContactIds.get(0);
                g.displayName = rawToName.get(firstRaw);
                g.samplePhone = rawToPhone.get(firstRaw);
                groups.add(g);
            }
        }
        return groups;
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

    public static List<NormalizeCandidate> scanLocalNumbers(Context context) {
        List<NormalizeCandidate> out = new ArrayList<>();
        String prefix = ZeroOneContactsPrefs.getCountryPrefix(context);
        ContentResolver cr = context.getContentResolver();
        String[] proj = {
                Phone._ID,
                Phone.DISPLAY_NAME_PRIMARY,
                Phone.NUMBER
        };
        try (Cursor c = cr.query(Phone.CONTENT_URI, proj, null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    long dataId = c.getLong(0);
                    String name = c.getString(1);
                    String number = c.getString(2);
                    String normalized = ZeroOneDirectActions.normalizeLocalMobile(number, prefix);
                    if (normalized != null && !normalized.equals(number)) {
                        NormalizeCandidate nc = new NormalizeCandidate();
                        nc.dataId = dataId;
                        nc.displayName = name;
                        nc.oldNumber = number;
                        nc.newNumber = normalized;
                        out.add(nc);
                    }
                }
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
     * Exports all contacts into a standard UTF-8 vCard 3.0 stream via SAF URI.
     * Returns number of exported contacts, or -1 on error.
     */
    public static int exportAllToVCardUri(Context context, Uri destUri) {
        ContentResolver cr = context.getContentResolver();
        Map<Long, String> names = new LinkedHashMap<>();
        Map<Long, List<String>> phones = new HashMap<>();
        Map<Long, List<String>> emails = new HashMap<>();

        try (Cursor c = cr.query(
                ContactsContract.Contacts.CONTENT_URI,
                new String[]{ContactsContract.Contacts._ID,
                        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY},
                null, null, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " ASC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    names.put(c.getLong(0), c.getString(1));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "export contacts query failed", e);
            return -1;
        }

        try (Cursor c = cr.query(
                Phone.CONTENT_URI,
                new String[]{Phone.CONTACT_ID, Phone.NUMBER},
                null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String num = c.getString(1);
                    if (TextUtils.isEmpty(num)) continue;
                    List<String> list = phones.get(id);
                    if (list == null) {
                        list = new ArrayList<>();
                        phones.put(id, list);
                    }
                    list.add(num.trim());
                }
            }
        } catch (Exception ignored) {}

        try (Cursor c = cr.query(
                Email.CONTENT_URI,
                new String[]{Email.CONTACT_ID, Email.ADDRESS},
                null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String addr = c.getString(1);
                    if (TextUtils.isEmpty(addr)) continue;
                    List<String> list = emails.get(id);
                    if (list == null) {
                        list = new ArrayList<>();
                        emails.put(id, list);
                    }
                    list.add(addr.trim());
                }
            }
        } catch (Exception ignored) {}

        int count = 0;
        try (OutputStream os = cr.openOutputStream(destUri)) {
            if (os == null) return -1;
            for (Map.Entry<Long, String> e : names.entrySet()) {
                long id = e.getKey();
                String name = e.getValue();
                List<String> ph = phones.get(id);
                List<String> em = emails.get(id);
                if (TextUtils.isEmpty(name) && (ph == null || ph.isEmpty())
                        && (em == null || em.isEmpty())) {
                    continue;
                }
                StringBuilder vc = new StringBuilder();
                vc.append("BEGIN:VCARD\r\nVERSION:3.0\r\n");
                String safeName = name == null ? "" : name.replace("\r", " ").replace("\n", " ");
                vc.append("FN:").append(safeName).append("\r\n");
                vc.append("N:;").append(safeName).append(";;;\r\n");
                if (ph != null) {
                    for (String p : ph) {
                        vc.append("TEL;TYPE=CELL:").append(p).append("\r\n");
                    }
                }
                if (em != null) {
                    for (String m : em) {
                        vc.append("EMAIL:").append(m).append("\r\n");
                    }
                }
                vc.append("END:VCARD\r\n");
                os.write(vc.toString().getBytes(StandardCharsets.UTF_8));
                count++;
            }
            os.flush();
            return count;
        } catch (Exception e) {
            Log.e(TAG, "exportAllToVCardUri write failed", e);
            return -1;
        }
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
