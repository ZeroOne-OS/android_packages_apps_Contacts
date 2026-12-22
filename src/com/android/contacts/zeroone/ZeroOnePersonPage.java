/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.cardview.widget.CardView;

import com.android.contacts.CallUtil;
import com.android.contacts.R;
import com.android.contacts.model.Contact;
import com.android.contacts.model.RawContact;
import com.android.contacts.model.dataitem.DataItem;
import com.android.contacts.model.dataitem.EmailDataItem;
import com.android.contacts.model.dataitem.OrganizationDataItem;
import com.android.contacts.model.dataitem.PhoneDataItem;
import com.android.contacts.detail.ContactDisplayUtils;
import com.android.contacts.util.ImageViewDrawableSetter;

import org.zeroone.support.appstyle.ZeroOnePalette;
import org.zeroone.support.appstyle.ZeroOneUi;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The page of a contact: who it is, a large button to call, the other ways to reach them, and under
 * that the cards with everything that is saved.
 */
@SuppressLint("ViewConstructor")
public final class ZeroOnePersonPage extends FrameLayout {

    private static final float CLOSE_DP = 110f;

    private final Activity mActivity;
    private final LinearLayout mHeader;
    private final ScrollView mScroll;
    private final LinearLayout mTop;
    private final LinearLayout mEnd;
    private final int mSlop;
    private float mDownX;
    private float mDownY;
    private boolean mPulling;
    private boolean mMayPull;

    /** @param cards the cards with the details, which are moved into this page */
    public ZeroOnePersonPage(Activity activity, View cards) {
        super(activity);
        mActivity = activity;
        mSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        setBackgroundColor(ZeroOnePalette.canvas(activity));
        // What is under this page must not be touched through it
        setClickable(true);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        addView(column);
        mHeader = new LinearLayout(activity);
        mHeader.setGravity(Gravity.CENTER_VERTICAL);
        mHeader.setPadding(dp(14f), dp(8f), dp(14f), dp(8f));
        mHeader.setMinimumHeight(dp(62f));
        column.addView(mHeader);

        mScroll = new ScrollView(activity);
        mScroll.setClipToPadding(false);
        mScroll.setVerticalScrollBarEnabled(false);
        column.addView(mScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        mScroll.addView(body);
        mTop = new LinearLayout(activity);
        mTop.setOrientation(LinearLayout.VERTICAL);
        mTop.setGravity(Gravity.CENTER_HORIZONTAL);
        mTop.setPadding(dp(14f), dp(6f), dp(14f), dp(10f));
        body.addView(mTop);
        ((ViewGroup) cards.getParent()).removeView(cards);
        cards.setPadding(0, 0, 0, 0);
        for (int i = 0; i < ((ViewGroup) cards).getChildCount(); i++) {
            View child = ((ViewGroup) cards).getChildAt(i);
            if (!(child instanceof CardView)) continue;
            CardView card = (CardView) child;
            card.setCardBackgroundColor(ZeroOnePalette.surfaceLow(activity));
            card.setRadius(dp(24f));
            card.setCardElevation(0f);
            ViewGroup.MarginLayoutParams params =
                    (ViewGroup.MarginLayoutParams) card.getLayoutParams();
            params.setMargins(dp(14f), 0, dp(14f), dp(8f));
            card.setLayoutParams(params);
        }
        body.addView(cards, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mEnd = new LinearLayout(activity);
        mEnd.setOrientation(LinearLayout.VERTICAL);
        mEnd.setPadding(dp(14f), dp(2f), dp(14f), dp(24f));
        body.addView(mEnd);

        setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, 0);
            mScroll.setPadding(0, 0, 0, bars.bottom);
            return insets;
        });
        renderHeader(false, false);
    }

    /** Shows the contact, again every time it changed. */
    public void bind(Contact contact) {
        mTop.removeAllViews();
        mEnd.removeAllViews();

        Set<String> numbers = new LinkedHashSet<>();
        String mail = null;
        String company = null;
        Set<String> places = new LinkedHashSet<>();
        for (RawContact raw : contact.getRawContacts()) {
            String place = place(raw.getAccountTypeString(), raw.getAccountName());
            if (place != null) places.add(place);
            for (DataItem item : raw.getDataItems()) {
                if (item instanceof PhoneDataItem) {
                    String number = ((PhoneDataItem) item).getNumber();
                    if (TextUtils.isEmpty(number)) continue;
                    if (item.isSuperPrimary()) {
                        // The preferred number is first
                        Set<String> others = new LinkedHashSet<>(numbers);
                        numbers.clear();
                        numbers.add(number.trim());
                        numbers.addAll(others);
                    } else {
                        numbers.add(number.trim());
                    }
                } else if (mail == null && item instanceof EmailDataItem) {
                    mail = ((EmailDataItem) item).getAddress();
                } else if (company == null && item instanceof OrganizationDataItem) {
                    OrganizationDataItem work = (OrganizationDataItem) item;
                    String title = work.getTitle();
                    company = TextUtils.isEmpty(title) ? work.getCompany()
                            : TextUtils.isEmpty(work.getCompany()) ? title
                                    : title + ", " + work.getCompany();
                }
            }
        }
        boolean mine = contact.isUserProfile();
        renderHeader(contact.getStarred(), !contact.isDirectoryEntry() && !mine);

        ImageView photo = new ImageView(mActivity);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        ZeroOneUi.round(photo, 40f);
        new ImageViewDrawableSetter().setupContactPhoto(contact, photo);
        mTop.addView(photo, new LinearLayout.LayoutParams(dp(124f), dp(124f)));

        String name = String.valueOf(ContactDisplayUtils.getDisplayName(mActivity, contact));
        TextView title = ZeroOneUi.text(mActivity, name, 28f,
                ZeroOnePalette.textPrimary(mActivity), true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(14f), 0, 0);
        title.setAccessibilityHeading(true);
        title.setTextIsSelectable(true);
        mTop.addView(title);
        if (!TextUtils.isEmpty(company) && !company.equals(name)) {
            TextView work = ZeroOneUi.text(mActivity, company, 16f,
                    ZeroOnePalette.textSecondary(mActivity), false);
            work.setGravity(Gravity.CENTER);
            work.setPadding(0, dp(2f), 0, 0);
            mTop.addView(work);
        }

        String number = numbers.isEmpty() ? null : numbers.iterator().next();
        String address = mail;
        Uri lookup = contact.getLookupUri();
        boolean several = numbers.size() > 1 && lookup != null && !contact.isDirectoryEntry();
        if (number != null && !mine) {
            TextView call = ZeroOneUi.button(mActivity, mActivity.getString(R.string.zo_action_call),
                    true);
            call.setTextSize(18f);
            call.setTextColor(ZeroOnePalette.onSuccess(mActivity));
            call.setBackground(ZeroOneUi.pressable(
                    mActivity, ZeroOnePalette.success(mActivity), 32f));
            android.graphics.drawable.Drawable icon =
                    mActivity.getDrawable(R.drawable.ic_zo_call).mutate();
            icon.setTint(ZeroOnePalette.onSuccess(mActivity));
            icon.setBounds(0, 0, dp(24f), dp(24f));
            // The icon is beside the word, not at the edge of the wide button
            LinearLayout wide = new LinearLayout(mActivity);
            wide.setGravity(Gravity.CENTER);
            call.setCompoundDrawablesRelative(icon, null, null, null);
            call.setCompoundDrawablePadding(dp(10f));
            call.setMinHeight(dp(64f));
            wide.setBackground(call.getBackground());
            call.setBackground(null);
            call.setClickable(false);
            wide.addView(call);
            wide.setFocusable(true);
            wide.setContentDescription(call.getText());
            call.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            wide.setOnClickListener(v -> {
                if (several) ZeroOneNumberChooser.start(mActivity, lookup, true);
                else ZeroOneDirectActions.placeCall(mActivity, number);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMargins(0, dp(18f), 0, dp(8f));
            mTop.addView(wide, params);
        }

        List<View> tiles = new ArrayList<>();
        if (number != null && !mine) {
            tiles.add(tile(R.drawable.ic_zo_message, R.string.zo_action_sms, v -> {
                if (several) ZeroOneNumberChooser.start(mActivity, lookup, false);
                else ZeroOneDirectActions.openSms(mActivity, number);
            }));
            if ((CallUtil.getVideoCallingAvailability(mActivity)
                    & CallUtil.VIDEO_CALLING_ENABLED) != 0) {
                tiles.add(tile(R.drawable.ic_zo_video, R.string.zo_action_video,
                        v -> start(CallUtil.getVideoCallIntent(number, null))));
            }
            if (installed("com.whatsapp") || installed("com.whatsapp.w4b")) {
                tiles.add(tile(R.drawable.ic_zo_chat, "WhatsApp",
                        v -> ZeroOneDirectActions.openWhatsApp(mActivity, number)));
            }
            if (installed("org.telegram.messenger") || installed("org.telegram.messenger.web")
                    || installed("org.thunderdog.challegram")) {
                tiles.add(tile(R.drawable.ic_zo_send, "Telegram",
                        v -> ZeroOneDirectActions.openTelegram(mActivity, number)));
            }
        }
        if (!TextUtils.isEmpty(address)) {
            tiles.add(tile(R.drawable.ic_zo_mail, R.string.zo_action_mail, v -> start(
                    new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null)))));
        }
        tiles.add(tile(R.drawable.ic_zo_qr, R.string.zo_action_card, v -> {
            if (mine) ZeroOneCardActivity.showMine(mActivity);
            else ZeroOneCardActivity.show(mActivity, name, number, address);
        }));
        addTiles(tiles);

        if (number != null && !mine) addSim(number);
        if (!places.isEmpty()) {
            mEnd.addView(ZeroOneUi.row(mActivity, R.drawable.ic_zo_account,
                    mActivity.getString(R.string.zo_saved_in),
                    TextUtils.join("\n", places), null, null));
        }
    }

    /** Four beside each other, or rows of three when there are more. */
    private void addTiles(List<View> tiles) {
        int columns = tiles.size() <= 4 ? tiles.size() : 3;
        LinearLayout row = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % columns == 0) {
                row = new LinearLayout(mActivity);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                params.setMargins(-dp(3f), dp(4f), -dp(3f), dp(3f));
                mTop.addView(row, params);
            }
            row.addView(tiles.get(i), ZeroOneUi.share(mActivity));
        }
        for (int i = tiles.size(); i % columns != 0; i++) {
            row.addView(new View(mActivity), ZeroOneUi.share(mActivity));
        }
    }

    private View tile(int icon, int label, OnClickListener listener) {
        return tile(icon, mActivity.getString(label), listener);
    }

    private View tile(int icon, CharSequence label, OnClickListener listener) {
        return ZeroOneUi.tile(mActivity, icon, label, ZeroOnePalette.surfaceMid(mActivity),
                ZeroOnePalette.textPrimary(mActivity), listener);
    }

    /** Which SIM calls this contact; a tap goes to the next choice. */
    private void addSim(String number) {
        android.telephony.TelephonyManager telephony =
                mActivity.getSystemService(android.telephony.TelephonyManager.class);
        if (telephony == null || telephony.getActiveModemCount() < 2) return;
        LinearLayout[] row = new LinearLayout[1];
        row[0] = ZeroOneUi.row(mActivity, R.drawable.ic_zo_sim,
                mActivity.getString(R.string.zo_call_with), sim(number), null, v -> {
                    int now = ZeroOneContactsPrefs.getPreferredSimSlot(mActivity, number);
                    ZeroOneContactsPrefs.setPreferredSimSlot(
                            mActivity, number, now < 0 ? 0 : now == 0 ? 1 : -1);
                    LinearLayout words = (LinearLayout) row[0].getChildAt(1);
                    ((TextView) words.getChildAt(1)).setText(sim(number));
                });
        mEnd.addView(row[0]);
    }

    private CharSequence sim(String number) {
        int slot = ZeroOneContactsPrefs.getPreferredSimSlot(mActivity, number);
        return slot < 0 ? mActivity.getString(R.string.zo_sim_auto) : "SIM " + (slot + 1);
    }

    private String place(String type, String name) {
        if (type == null) return mActivity.getString(R.string.zo_badge_local);
        if ("com.google".equals(type)) return TextUtils.isEmpty(name) ? "Google" : name;
        String low = type.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("dav")) return "CardDAV";
        if (low.contains("sim") || low.contains("icc")) {
            return mActivity.getString(R.string.zo_badge_sim);
        }
        // Chat apps put their own entries beside the contact; those are not where it is saved
        return low.contains("whatsapp") || low.contains("telegram") ? null
                : TextUtils.isEmpty(name) ? mActivity.getString(R.string.zo_badge_local) : name;
    }

    private boolean installed(String name) {
        return mActivity.getPackageManager().getLaunchIntentForPackage(name) != null;
    }

    private void start(Intent intent) {
        try {
            mActivity.startActivity(intent);
        } catch (RuntimeException e) {
            android.widget.Toast.makeText(mActivity, R.string.zo_action_failed,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    // The header. The activity keeps deciding what the contact allows, through its menu.

    private void renderHeader(boolean starred, boolean canStar) {
        mHeader.removeAllViews();
        ImageView back = headerButton(R.drawable.ic_zo_back, R.string.zo_back);
        back.setOnClickListener(v -> mActivity.finish());
        mHeader.addView(back);
        mHeader.addView(new View(mActivity), new LinearLayout.LayoutParams(0, 1, 1f));
        if (canStar) {
            ImageView star = headerButton(
                    starred ? R.drawable.ic_zo_star : R.drawable.ic_zo_star_off,
                    starred ? R.string.zo_unstar : R.string.zo_star);
            if (starred) {
                star.setImageTintList(ColorStateList.valueOf(ZeroOnePalette.primary(mActivity)));
            }
            star.setOnClickListener(v -> choose(v, R.id.menu_star));
            addButton(star);
        }
        ImageView edit = headerButton(R.drawable.ic_zo_edit, R.string.zo_edit);
        edit.setOnClickListener(v -> choose(v, R.id.menu_edit));
        addButton(edit);
        ImageView more = headerButton(R.drawable.ic_zo_more, R.string.zo_more);
        more.setOnClickListener(v -> {
            PopupMenu popup = menu(v);
            popup.getMenu().findItem(R.id.menu_star).setVisible(false);
            popup.getMenu().findItem(R.id.menu_edit).setVisible(false);
            popup.show();
        });
        addButton(more);
    }

    private PopupMenu menu(View anchor) {
        PopupMenu popup = new PopupMenu(mActivity, anchor, Gravity.END);
        popup.inflate(R.menu.quickcontact);
        mActivity.onPrepareOptionsMenu(popup.getMenu());
        popup.setOnMenuItemClickListener(mActivity::onOptionsItemSelected);
        return popup;
    }

    private void choose(View anchor, int item) {
        Menu menu = menu(anchor).getMenu();
        if (menu.findItem(item).isVisible()) mActivity.onOptionsItemSelected(menu.findItem(item));
    }

    private ImageView headerButton(int icon, int description) {
        return ZeroOneUi.iconButton(mActivity, icon, mActivity.getString(description),
                ZeroOnePalette.surfaceMid(mActivity), ZeroOnePalette.textPrimary(mActivity));
    }

    private void addButton(ImageView button) {
        ((LinearLayout.LayoutParams) button.getLayoutParams()).setMarginStart(dp(8f));
        mHeader.addView(button);
    }

    // Pulling the page down from its top closes it

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = ev.getX();
                mDownY = ev.getY();
                mPulling = false;
                mMayPull = mScroll.getScrollY() == 0;
                break;
            case MotionEvent.ACTION_MOVE: {
                float dy = ev.getY() - mDownY;
                if (mMayPull && dy > mSlop * 2 && dy > Math.abs(ev.getX() - mDownX) * 1.5f) {
                    mPulling = true;
                    mDownY = ev.getY();
                    return true;
                }
                if (dy < -mSlop) mMayPull = false;
                break;
            }
            default:
                break;
        }
        return super.onInterceptTouchEvent(ev);
    }

    @SuppressLint("ClickableViewAccessibility") // Back does the same for everyone else
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!mPulling) return super.onTouchEvent(ev);
        View page = getChildAt(0);
        float pull = Math.max(0f, ev.getY() - mDownY);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                page.setTranslationY(pull * 0.6f);
                page.setAlpha(1f - Math.min(0.5f, pull / (dp(CLOSE_DP) * 4f)));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mPulling = false;
                if (ev.getActionMasked() == MotionEvent.ACTION_UP && pull > dp(CLOSE_DP)) {
                    mActivity.finish();
                } else {
                    page.animate().translationY(0f).alpha(1f).setDuration(180).start();
                }
                return true;
            default:
                return true;
        }
    }

    private int dp(float value) {
        return ZeroOneUi.dp(mActivity, value);
    }
}
