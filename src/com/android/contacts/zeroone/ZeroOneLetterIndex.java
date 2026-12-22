/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ListView;
import android.widget.SectionIndexer;

import org.zeroone.support.appstyle.ZeroOnePalette;

import java.util.ArrayList;
import java.util.List;

/**
 * The letters beside the contacts. A finger that goes along them moves the list, and the letter it is
 * on is shown large beside the finger, where the hand does not cover it.
 */
public final class ZeroOneLetterIndex extends View {

    private static final float COLUMN_DP = 26f;

    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ListView mList;
    private SectionIndexer mIndexer;
    private List<String> mLetters = new ArrayList<>();
    private int mBottomRoom;
    private int mOn = -1;
    private float mFingerY;

    public ZeroOneLetterIndex(Context context) {
        super(context);
        mText.setTextAlign(Paint.Align.CENTER);
        // The list has the same for screen readers, by headings
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Takes the letters of the list again. They are hidden when there are too few to help. */
    public void bind(ListView list, SectionIndexer indexer, int bottomRoom) {
        mList = list;
        mIndexer = indexer;
        mBottomRoom = bottomRoom;
        List<String> letters = new ArrayList<>();
        Object[] sections = indexer == null ? null : indexer.getSections();
        if (sections != null) {
            for (Object section : sections) letters.add(section == null ? "" : section.toString());
        }
        mLetters = letters;
        setVisibility(letters.size() > 2 ? VISIBLE : GONE);
        invalidate();
    }

    private boolean isRtl() {
        return getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    }

    private float top() {
        float used = step() * mLetters.size();
        return Math.max(0f, (getHeight() - mBottomRoom - used) / 2f);
    }

    private float step() {
        return Math.min(ZeroOnePalette.dp(getContext(), 21f),
                (getHeight() - mBottomRoom) / (float) Math.max(1, mLetters.size()));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mLetters.isEmpty()) return;
        Context context = getContext();
        float column = ZeroOnePalette.dp(context, COLUMN_DP);
        float x = isRtl() ? column / 2f : getWidth() - column / 2f;
        float step = step();
        float size = Math.min(step * 0.62f, ZeroOnePalette.dp(context, 11.5f));
        mText.setTypeface(Typeface.create(Typeface.DEFAULT, 650, false));
        mText.setTextSize(size);
        // With many letters and little room only every second or third is written
        int each = Math.max(1, (int) Math.ceil(ZeroOnePalette.dp(context, 10f) / step));
        mText.setTextSize(Math.max(size, ZeroOnePalette.dp(context, 9f)));
        for (int i = 0; i < mLetters.size(); i++) {
            if (i % each != 0 && i != mOn) continue;
            mText.setColor(i == mOn ? ZeroOnePalette.primary(context)
                    : ZeroOnePalette.textSecondary(context));
            float middle = top() + step * (i + 0.5f);
            canvas.drawText(mLetters.get(i), x,
                    middle - (mText.ascent() + mText.descent()) / 2f, mText);
        }
        if (mOn < 0) return;
        float bubble = ZeroOnePalette.dp(context, 64f);
        float gap = ZeroOnePalette.dp(context, 22f);
        float left = isRtl() ? column + gap : getWidth() - column - gap - bubble;
        float topOfBubble = Math.max(0f,
                Math.min(getHeight() - bubble, mFingerY - bubble / 2f));
        mFill.setColor(ZeroOnePalette.primary(context));
        float r = ZeroOnePalette.dp(context, 22f);
        canvas.drawRoundRect(left, topOfBubble, left + bubble, topOfBubble + bubble, r, r, mFill);
        mText.setTextSize(ZeroOnePalette.dp(context, 32f));
        mText.setColor(ZeroOnePalette.onPrimary(context));
        canvas.drawText(mLetters.get(mOn), left + bubble / 2f,
                topOfBubble + bubble / 2f - (mText.ascent() + mText.descent()) / 2f, mText);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float column = ZeroOnePalette.dp(getContext(), COLUMN_DP);
                boolean on = isRtl() ? ev.getX() < column : ev.getX() > getWidth() - column;
                if (!on || mLetters.isEmpty() || ev.getY() < top() - step()
                        || ev.getY() > top() + step() * (mLetters.size() + 1)) {
                    return false;
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                go(ev.getY());
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                go(ev.getY());
                return true;
            default:
                mOn = -1;
                invalidate();
                return true;
        }
    }

    private void go(float y) {
        mFingerY = y;
        int letter = Math.max(0, Math.min(mLetters.size() - 1,
                (int) ((y - top()) / Math.max(1f, step()))));
        if (letter != mOn) {
            mOn = letter;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (mList != null && mIndexer != null) {
                mList.setSelectionFromTop(
                        mIndexer.getPositionForSection(letter) + mList.getHeaderViewsCount(), 0);
            }
        }
        invalidate();
    }
}
