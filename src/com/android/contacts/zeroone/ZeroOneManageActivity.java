/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.android.contacts.ContactPhotoManager;
import com.android.contacts.ContactSaveService;
import com.android.contacts.R;
import com.android.contacts.logging.ScreenEvent;
import com.android.contacts.util.ImplicitIntentsUtil;
import com.android.contacts.zeroone.ZeroOneContactTools.DuplicateGroup;
import com.android.contacts.zeroone.ZeroOneContactTools.NormalizeCandidate;
import com.android.contacts.zeroone.ZeroOneContactTools.Person;

import org.zeroone.support.appstyle.ZeroOnePalette;
import org.zeroone.support.appstyle.ZeroOneUi;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One thing at a time to put in order: people saved twice, numbers, empty contacts, the backup. */
public final class ZeroOneManageActivity extends Activity {

    public static final int PAGE_TWICE = 0;
    public static final int PAGE_NUMBERS = 1;
    public static final int PAGE_WITHOUT = 2;
    public static final int PAGE_BACKUP = 3;

    private static final String EXTRA_PAGE = "page";
    private static final int REQ_SAVE_AS = 7401;
    private static final int REQ_OPEN = 7402;

    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private int mPage;
    private TextView mTitle;
    private TextView mCorner;
    private LinearLayout mBody;
    private LinearLayout mFoot;

    private List<DuplicateGroup> mTwice = new ArrayList<>();
    private int mAsked;
    private List<NormalizeCandidate> mNumbers = new ArrayList<>();
    private List<Person> mWithout = new ArrayList<>();
    private final Set<Long> mChosen = new LinkedHashSet<>();

    public static Intent intent(Context context, int page) {
        return new Intent(context, ZeroOneManageActivity.class).putExtra(EXTRA_PAGE, page);
    }

    @Override
    protected void onCreate(Bundle state) {
        setTheme(R.style.PeopleActivityTheme);
        super.onCreate(state);
        mPage = getIntent().getIntExtra(EXTRA_PAGE, PAGE_BACKUP);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ZeroOnePalette.canvas(this));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14f), dp(10f), dp(14f), dp(10f));
        ImageView back = ZeroOneUi.iconButton(this, R.drawable.ic_zo_back,
                getString(R.string.zo_back), ZeroOnePalette.surfaceMid(this),
                ZeroOnePalette.textPrimary(this));
        back.setOnClickListener(v -> finish());
        header.addView(back);
        mTitle = ZeroOneUi.text(this, "", 24f, ZeroOnePalette.textPrimary(this), true);
        mTitle.setPadding(dp(14f), 0, dp(8f), 0);
        mTitle.setAccessibilityHeading(true);
        header.addView(mTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mCorner = ZeroOneUi.text(this, "", 14.5f, ZeroOnePalette.textSecondary(this), false);
        header.addView(mCorner);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        mBody = new LinearLayout(this);
        mBody.setOrientation(LinearLayout.VERTICAL);
        mBody.setPadding(dp(12f), dp(6f), dp(12f), dp(24f));
        scroll.addView(mBody);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        mFoot = new LinearLayout(this);
        mFoot.setOrientation(LinearLayout.VERTICAL);
        mFoot.setPadding(dp(14f), dp(8f), dp(14f), dp(8f));
        root.addView(mFoot);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(root);
        ZeroOneContactsStyleEngine.applyActivityChrome(this);
        int[] titles = {R.string.zo_twice_title, R.string.zo_numbers_title,
                R.string.zo_without_title, R.string.zo_backup_title};
        mTitle.setText(titles[mPage]);
        setTitle(titles[mPage]);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mExecutor.shutdownNow();
    }

    private void load() {
        Context app = getApplicationContext();
        switch (mPage) {
            case PAGE_TWICE:
                run(() -> ZeroOneContactTools.scanDuplicateContacts(app), found -> {
                    mTwice = found;
                    mAsked = 0;
                    showTwice();
                });
                break;
            case PAGE_NUMBERS:
                run(() -> ZeroOneContactTools.scanLocalNumbers(app), found -> {
                    mNumbers = found;
                    showNumbers();
                });
                break;
            case PAGE_WITHOUT:
                run(() -> ZeroOneContactTools.scanWithoutNumber(app), found -> {
                    mWithout = found;
                    showWithout();
                });
                break;
            default:
                run(() -> ZeroOneContactTools.countContacts(app), this::showBackup);
                break;
        }
    }

    private interface Work<T> {
        T run();
    }

    private interface Done<T> {
        void done(T result);
    }

    private <T> void run(Work<T> work, Done<T> done) {
        mExecutor.execute(() -> {
            T result = work.run();
            mMain.post(() -> {
                if (!isDestroyed()) done.done(result);
            });
        });
    }

    private void clear() {
        mBody.removeAllViews();
        mFoot.removeAllViews();
        mCorner.setText("");
    }

    private void showDone(int title) {
        clear();
        LinearLayout page = ZeroOneUi.empty(this, R.drawable.ic_zo_check, getString(title), null,
                getString(R.string.zo_done), v -> finish());
        page.setPadding(dp(36f), dp(96f), dp(36f), dp(24f));
        mBody.addView(page);
    }

    // People who are saved twice

    private void showTwice() {
        if (mAsked >= mTwice.size()) {
            showDone(R.string.zo_twice_none);
            return;
        }
        clear();
        DuplicateGroup group = mTwice.get(mAsked);
        mCorner.setText(getString(R.string.zo_twice_of, mAsked + 1, mTwice.size()));

        LinearLayout side = null;
        for (int i = 0; i < group.people.size(); i++) {
            if (i % 2 == 0) {
                side = new LinearLayout(this);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                params.bottomMargin = dp(8f);
                mBody.addView(side, params);
            }
            side.addView(portrait(group.people.get(i)), ZeroOneUi.share(this));
        }

        ImageView down = new ImageView(this);
        down.setImageResource(R.drawable.ic_zo_down);
        down.setImageTintList(ColorStateList.valueOf(ZeroOnePalette.textSecondary(this)));
        down.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams downParams = new LinearLayout.LayoutParams(dp(28f), dp(28f));
        downParams.gravity = Gravity.CENTER_HORIZONTAL;
        downParams.topMargin = dp(6f);
        downParams.bottomMargin = dp(14f);
        mBody.addView(down, downParams);

        // The provider keeps the longest name and all that is saved about each of them
        Person best = group.people.get(0);
        for (Person person : group.people) {
            if (length(person.name) > length(best.name)) best = person;
        }
        LinearLayout result = card(null);
        result.setBackground(ZeroOneUi.shape(ZeroOnePalette.primaryContainer(this), dp(24f)));
        result.addView(photo(best, 48f));
        result.addView(words(best.name, best.phone, ZeroOnePalette.onPrimaryContainer(this),
                ZeroOnePalette.onPrimaryContainer(this)));
        mBody.addView(result, wide(0f));
        TextView why = ZeroOneUi.text(this, getString(R.string.zo_twice_lossless), 14.5f,
                ZeroOnePalette.textSecondary(this), false);
        why.setPadding(dp(8f), dp(12f), dp(8f), 0);
        mBody.addView(why);

        addFoot(R.string.zo_twice_merge, true, v -> {
            v.setEnabled(false);
            Context app = getApplicationContext();
            run(() -> ZeroOneContactTools.mergeDuplicates(app, Collections.singletonList(group)),
                    merged -> {
                        if (merged == 0) {
                            Toast.makeText(this, R.string.zo_action_failed, Toast.LENGTH_SHORT)
                                    .show();
                            v.setEnabled(true);
                        } else {
                            next();
                        }
                    });
        });
        addFoot(R.string.zo_twice_keep, false, v -> {
            ZeroOneContactsPrefs.keepApart(this, group.key);
            next();
        });
    }

    private void next() {
        mAsked++;
        showTwice();
    }

    private static int length(String text) {
        return text == null ? 0 : text.length();
    }

    private View portrait(Person person) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(12f), dp(16f), dp(12f), dp(16f));
        card.setBackground(ZeroOneUi.pressable(this, ZeroOnePalette.surfaceLow(this), 24f));
        card.setOnClickListener(v -> openPerson(person));
        card.addView(photo(person, 60f));
        TextView name = ZeroOneUi.text(this, person.name, 16.5f,
                ZeroOnePalette.textPrimary(this), true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(10f), 0, 0);
        card.addView(name);
        card.addView(ZeroOneUi.text(this, person.phone, 14.5f,
                ZeroOnePalette.textSecondary(this), false));
        int[] sources = {R.string.zo_badge_local, R.string.zo_badge_google,
                R.string.zo_badge_carddav, R.string.zo_badge_sim};
        card.addView(ZeroOneUi.text(this, getString(sources[person.source]), 14.5f,
                ZeroOnePalette.textSecondary(this), false));
        return card;
    }

    // Numbers without a country code

    private void showNumbers() {
        if (mNumbers.isEmpty()) {
            showDone(R.string.zo_numbers_none);
            return;
        }
        clear();
        mCorner.setText(String.valueOf(mNumbers.size()));
        TextView why = ZeroOneUi.text(this, getString(R.string.zo_numbers_why), 15f,
                ZeroOnePalette.textSecondary(this), false);
        why.setPadding(dp(8f), 0, dp(8f), dp(12f));
        mBody.addView(why);
        for (NormalizeCandidate candidate : mNumbers) {
            LinearLayout card = card(null);
            card.addView(words(candidate.displayName,
                    getString(R.string.zo_numbers_change, candidate.oldNumber, candidate.newNumber),
                    ZeroOnePalette.textPrimary(this), ZeroOnePalette.textSecondary(this)));
            mBody.addView(card, wide(7f));
        }
        addFoot(R.string.zo_numbers_all, true, v -> {
            v.setEnabled(false);
            Context app = getApplicationContext();
            List<NormalizeCandidate> all = mNumbers;
            run(() -> ZeroOneContactTools.applyNumberNormalization(app, all), changed -> {
                if (changed == 0) {
                    Toast.makeText(this, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
                    v.setEnabled(true);
                    return;
                }
                showDone(R.string.zo_numbers_none);
                addFoot(R.string.zo_undo, false, undo -> {
                    List<NormalizeCandidate> back = new ArrayList<>();
                    for (NormalizeCandidate candidate : all) {
                        NormalizeCandidate old = new NormalizeCandidate();
                        old.dataId = candidate.dataId;
                        old.newNumber = candidate.oldNumber;
                        back.add(old);
                    }
                    run(() -> ZeroOneContactTools.applyNumberNormalization(app, back),
                            count -> load());
                });
            });
        });
    }

    // Contacts with neither a number nor a mail address

    private void showWithout() {
        if (mWithout.isEmpty()) {
            showDone(R.string.zo_without_none);
            return;
        }
        clear();
        Set<Long> there = new LinkedHashSet<>();
        for (Person person : mWithout) {
            there.add(person.contactId);
            LinearLayout card = card(v -> openPerson(person));
            card.addView(photo(person, 48f));
            card.addView(words(TextUtils.isEmpty(person.name)
                            ? getString(R.string.missing_name) : person.name, null,
                    ZeroOnePalette.textPrimary(this), 0));
            CheckBox box = new CheckBox(this);
            box.setChecked(mChosen.contains(person.contactId));
            box.setContentDescription(getString(R.string.zo_without_choose, person.name));
            box.setOnCheckedChangeListener((button, on) -> {
                if (on) mChosen.add(person.contactId);
                else mChosen.remove(person.contactId);
                showWithoutFoot();
            });
            card.addView(box);
            mBody.addView(card, wide(7f));
        }
        mChosen.retainAll(there);
        showWithoutFoot();
    }

    private void showWithoutFoot() {
        mFoot.removeAllViews();
        if (mChosen.isEmpty()) return;
        int count = mChosen.size();
        TextView delete = addFoot(0, true, v -> new AlertDialog.Builder(this)
                .setMessage(getString(R.string.zo_without_delete_ask, count))
                .setPositiveButton(R.string.zo_delete, (dialog, which) -> {
                    long[] ids = new long[mChosen.size()];
                    List<String> names = new ArrayList<>();
                    int i = 0;
                    for (Person person : mWithout) {
                        if (!mChosen.contains(person.contactId)) continue;
                        ids[i++] = person.contactId;
                        names.add(person.name);
                    }
                    ContactSaveService.startService(this,
                            ContactSaveService.createDeleteMultipleContactsIntent(
                                    this, ids, names.toArray(new String[0])));
                    mWithout.removeIf(person -> mChosen.contains(person.contactId));
                    mChosen.clear();
                    showWithout();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show());
        delete.setText(getString(R.string.zo_without_delete, count));
        delete.setTextColor(ZeroOnePalette.danger(this));
        delete.setBackground(ZeroOneUi.pressable(
                this, ZeroOnePalette.dangerContainer(this), 24f));
    }

    // Backup

    private void showBackup(int count) {
        clear();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18f), dp(18f), dp(18f), dp(16f));
        card.setBackground(ZeroOneUi.shape(ZeroOnePalette.surfaceLow(this), dp(24f)));
        card.addView(ZeroOneUi.text(this, getString(R.string.zo_backup_count, count), 23f,
                ZeroOnePalette.textPrimary(this), true));
        long last = ZeroOneContactsPrefs.getLastBackup(this);
        TextView when = ZeroOneUi.text(this, last == 0 ? getString(R.string.zo_backup_never)
                        : getString(R.string.zo_backup_last_in, ZeroOneTidyPanel.ago(last),
                                ZeroOneBackup.FOLDER), 14.5f,
                ZeroOnePalette.textSecondary(this), false);
        when.setPadding(0, dp(3f), 0, dp(14f));
        card.addView(when);
        TextView save = ZeroOneUi.button(this, getString(R.string.zo_backup_now), true);
        save.setEnabled(count > 0);
        save.setAlpha(count > 0 ? 1f : 0.4f);
        save.setOnClickListener(v -> {
            v.setEnabled(false);
            save.setText(R.string.zo_backup_busy);
            Context app = getApplicationContext();
            run(() -> ZeroOneBackup.saveNow(app), written -> {
                Toast.makeText(this, written > 0
                        ? getString(R.string.zo_backup_exported, written)
                        : getString(R.string.zo_action_failed), Toast.LENGTH_LONG).show();
                load();
            });
        });
        card.addView(save, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mBody.addView(card, wide(8f));

        Switch monthly = new Switch(this);
        monthly.setChecked(ZeroOneContactsPrefs.isMonthlyBackup(this));
        monthly.setClickable(false);
        monthly.setFocusable(false);
        mBody.addView(ZeroOneUi.row(this, R.drawable.ic_zo_calendar,
                getString(R.string.zo_backup_monthly), getString(R.string.zo_backup_monthly_text),
                monthly, v -> {
                    monthly.toggle();
                    ZeroOneBackup.setMonthly(this, monthly.isChecked());
                }));
        mBody.addView(ZeroOneUi.row(this, R.drawable.ic_zo_save,
                getString(R.string.zo_backup_elsewhere),
                getString(R.string.zo_backup_elsewhere_text), null, v -> saveAs()));
        mBody.addView(ZeroOneUi.row(this, R.drawable.ic_zo_open_file,
                getString(R.string.zo_backup_import), getString(R.string.zo_backup_import_text),
                null, v -> openFile(this, REQ_OPEN)));
    }

    private void saveAs() {
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        start(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/x-vcard")
                .putExtra(Intent.EXTRA_TITLE, "contacts-" + day + ".vcf"), REQ_SAVE_AS);
    }

    /** Asks for a file with contacts. The owner hands the answer to {@link #importFile}. */
    static void openFile(Activity activity, int request) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {
                        "text/x-vcard", "text/vcard", "application/octet-stream"});
        try {
            activity.startActivityForResult(intent, request);
        } catch (RuntimeException e) {
            Toast.makeText(activity, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
        }
    }

    static void importFile(Activity activity, Uri file) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(file, "text/x-vcard")
                    .setPackage(activity.getPackageName())
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException e) {
            Toast.makeText(activity, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        Uri file = result == RESULT_OK && data != null ? data.getData() : null;
        if (file == null) return;
        if (request == REQ_OPEN) {
            importFile(this, file);
        } else if (request == REQ_SAVE_AS) {
            Context app = getApplicationContext();
            run(() -> ZeroOneContactTools.exportAllToVCardUri(app, file), written ->
                    Toast.makeText(this, written >= 0
                            ? getString(R.string.zo_backup_exported, written)
                            : getString(R.string.zo_action_failed), Toast.LENGTH_LONG).show());
        }
    }

    // Pieces

    private void start(Intent intent, int request) {
        try {
            startActivityForResult(intent, request);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.zo_action_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void openPerson(Person person) {
        Uri uri = ContactsContract.Contacts.getLookupUri(person.contactId, person.lookupKey);
        if (uri != null) {
            ImplicitIntentsUtil.startQuickContact(this, uri, ScreenEvent.ScreenType.UNKNOWN);
        }
    }

    private LinearLayout card(View.OnClickListener listener) {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14f), dp(12f), dp(14f), dp(12f));
        card.setBackground(ZeroOneUi.pressable(this, ZeroOnePalette.surfaceLow(this), 24f));
        if (listener != null) {
            card.setOnClickListener(listener);
            card.setFocusable(true);
        }
        return card;
    }

    private LinearLayout.LayoutParams wide(float bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(bottom);
        return params;
    }

    private View photo(Person person, float size) {
        ImageView view = new ImageView(this);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ZeroOneUi.round(view, size * 0.33f);
        ContactPhotoManager.getInstance(this).loadThumbnail(view, person.photoId, false, false,
                new ContactPhotoManager.DefaultImageRequest(person.name, person.lookupKey, false));
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return view;
    }

    private View words(CharSequence title, CharSequence text, int titleColor, int textColor) {
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(13f), 0, dp(8f), 0);
        words.addView(ZeroOneUi.text(this, title, 17f, titleColor, true));
        if (!TextUtils.isEmpty(text)) {
            words.addView(ZeroOneUi.text(this, text, 14.5f, textColor, false));
        }
        words.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return words;
    }

    private TextView addFoot(int label, boolean primary, View.OnClickListener listener) {
        TextView button = ZeroOneUi.button(this, label == 0 ? "" : getString(label), primary);
        button.setMinHeight(dp(54f));
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = wide(0f);
        params.topMargin = dp(8f);
        mFoot.addView(button, params);
        return button;
    }

    private int dp(float value) {
        return ZeroOneUi.dp(this, value);
    }
}
