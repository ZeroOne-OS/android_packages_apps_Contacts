/*
 * SPDX-FileCopyrightText: 2026 ZeroOne OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.contacts.zeroone;

import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ListView;

import com.android.contacts.R;
import com.android.contacts.list.ContactListItemView;

import org.zeroone.support.appstyle.ZeroOnePalette;

/**
 * Swiping a contact in a list: to the right calls, to the left writes a message. The row slides back
 * on its own, for the contact stays where it is.
 *
 * <p>The owner passes every touch of its window through {@link #onDispatchTouchEvent}.
 */
public final class ZeroOneRowSwipe {

    public interface Callback {
        /** The list that is in sight, or null when rows cannot be swiped now. */
        ListView getSwipeList();

        /** @param right whether the row was swiped to the right */
        void onRowSwiped(ListView list, int position, boolean right);
    }

    private static final float FAR_DP = 96f;
    private static final float FAST_DP = 900f;

    private final Activity mActivity;
    private final Callback mCallback;
    private final int mSlop;
    private final Beside mBeside;

    private ListView mList;
    private ContactListItemView mRow;
    private int mPosition;
    private float mDownX;
    private float mDownY;
    private boolean mWatching;
    private boolean mSwiping;
    private boolean mFar;
    private VelocityTracker mVelocity;

    public ZeroOneRowSwipe(Activity activity, Callback callback) {
        mActivity = activity;
        mCallback = callback;
        mSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        mBeside = new Beside(activity);
    }

    /** Returns true when the touch belongs to a swipe and must not reach the window. */
    @SuppressLint("Recycle") // Kept until the finger is lifted
    public boolean onDispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mSwiping = false;
                mWatching = find(ev);
                mDownX = ev.getRawX();
                mDownY = ev.getRawY();
                if (mWatching) {
                    if (mVelocity != null) mVelocity.recycle();
                    mVelocity = VelocityTracker.obtain();
                    mVelocity.addMovement(ev);
                }
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (!mSwiping) mWatching = false;
                return mSwiping;
            case MotionEvent.ACTION_MOVE: {
                if (!mWatching) return false;
                mVelocity.addMovement(ev);
                float dx = ev.getRawX() - mDownX;
                float dy = ev.getRawY() - mDownY;
                if (!mSwiping) {
                    if (Math.abs(dy) > mSlop && Math.abs(dy) > Math.abs(dx)) {
                        mWatching = false;
                        return false;
                    }
                    if (Math.abs(dx) < mSlop * 1.5f || Math.abs(dx) < Math.abs(dy) * 1.6f) {
                        return false;
                    }
                    start(ev);
                }
                move(dx - Math.signum(dx) * mSlop);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean swiping = mSwiping;
                if (swiping) end(ev.getActionMasked() == MotionEvent.ACTION_UP);
                mWatching = false;
                mSwiping = false;
                return swiping;
            }
            default:
                return mSwiping;
        }
    }

    private boolean find(MotionEvent ev) {
        mList = mCallback.getSwipeList();
        if (mList == null || !mList.isShown()) return false;
        int[] at = new int[2];
        mList.getLocationOnScreen(at);
        int x = Math.round(ev.getRawX()) - at[0];
        int y = Math.round(ev.getRawY()) - at[1];
        int position = mList.pointToPosition(x, y);
        View child = position < 0 ? null
                : mList.getChildAt(position - mList.getFirstVisiblePosition());
        if (!(child instanceof ContactListItemView) || child.getTranslationX() != 0f) return false;
        mRow = (ContactListItemView) child;
        mPosition = position;
        Rect card = mRow.getZeroOneCardBounds();
        // Not on the letters beside the cards, nor where the back gesture starts
        return card.contains(x - child.getLeft(), y - child.getTop())
                && x > mSlop * 2 && x < mList.getWidth() - mSlop * 2;
    }

    private void start(MotionEvent ev) {
        mSwiping = true;
        mFar = false;
        // Whatever was pressed is let go
        MotionEvent cancel = MotionEvent.obtain(ev);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        mActivity.getWindow().superDispatchTouchEvent(cancel);
        cancel.recycle();
        ViewGroup host = (ViewGroup) mList.getParent();
        mBeside.follow(mRow, host);
        host.getOverlay().add(mBeside);
    }

    private void move(float dx) {
        float far = ZeroOnePalette.dp(mActivity, FAR_DP);
        // Beyond the point where it counts the row follows less and less
        float shown = Math.abs(dx) <= far ? dx
                : Math.signum(dx) * (far + (Math.abs(dx) - far) * 0.35f);
        boolean isFar = Math.abs(dx) > far;
        if (isFar != mFar) {
            mFar = isFar;
            mRow.performHapticFeedback(isFar
                    ? HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
                    : HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE);
        }
        mRow.setTranslationX(shown);
        mBeside.setActive(isFar);
    }

    private void end(boolean lifted) {
        mVelocity.computeCurrentVelocity(1000);
        float speed = mVelocity.getXVelocity();
        mVelocity.recycle();
        mVelocity = null;
        float dx = mRow.getTranslationX();
        boolean fast = Math.abs(speed) > ZeroOnePalette.dp(mActivity, FAST_DP)
                && Math.signum(speed) == Math.signum(dx)
                && Math.abs(dx) > ZeroOnePalette.dp(mActivity, 36f);
        ContactListItemView row = mRow;
        ViewGroup host = (ViewGroup) mList.getParent();
        ObjectAnimator back = ObjectAnimator.ofFloat(row, View.TRANSLATION_X, 0f);
        back.setDuration(220);
        back.setInterpolator(new DecelerateInterpolator());
        back.addUpdateListener(a -> mBeside.invalidateSelf());
        back.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                row.setTranslationX(0f);
                host.getOverlay().remove(mBeside);
            }
        });
        back.start();
        if (lifted && dx != 0f && (mFar || fast)) {
            mCallback.onRowSwiped(mList, mPosition, dx > 0f);
        }
    }

    /** What is seen beside the row while it is away: the color, the icon and the word. */
    private static final class Beside extends Drawable {
        private final Context mContext;
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Drawable mCall;
        private final Drawable mMessage;
        private ContactListItemView mRow;
        private ViewGroup mHost;
        private boolean mActive;

        Beside(Context context) {
            mContext = context;
            mCall = context.getDrawable(R.drawable.ic_zo_call).mutate();
            mMessage = context.getDrawable(R.drawable.ic_zo_message).mutate();
            mText.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f,
                    context.getResources().getDisplayMetrics()));
            mText.setTypeface(Typeface.create(Typeface.DEFAULT, 650, false));
        }

        void follow(ContactListItemView row, ViewGroup host) {
            mRow = row;
            mHost = host;
            mActive = false;
            setBounds(0, 0, host.getWidth(), host.getHeight());
        }

        void setActive(boolean active) {
            mActive = active;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            float dx = mRow == null ? 0f : mRow.getTranslationX();
            if (dx == 0f || mRow.getParent() == null) return;
            Rect card = mRow.getZeroOneCardBounds();
            Rect place = new Rect(0, 0, mRow.getWidth(), mRow.getHeight());
            mHost.offsetDescendantRectToMyCoords(mRow, place);
            float left = place.left + card.left;
            float top = place.top + card.top;
            RectF whole = new RectF(left, top, left + card.width(), top + card.height());
            boolean right = dx > 0f;
            int fill = right ? ZeroOnePalette.success(mContext)
                    : ZeroOnePalette.primaryContainer(mContext);
            int ink = right ? ZeroOnePalette.onSuccess(mContext)
                    : ZeroOnePalette.onPrimaryContainer(mContext);
            canvas.save();
            float gap = ZeroOnePalette.dp(mContext, 6f);
            if (right) {
                canvas.clipRect(whole.left, whole.top, whole.left + dx - gap, whole.bottom);
            } else {
                canvas.clipRect(whole.right + dx + gap, whole.top, whole.right, whole.bottom);
            }
            mFill.setColor(fill);
            float r = ZeroOnePalette.dp(mContext, 22f);
            canvas.drawRoundRect(whole, r, r, mFill);

            Drawable icon = right ? mCall : mMessage;
            String word = mContext.getString(
                    right ? R.string.zo_action_call : R.string.zo_action_sms);
            int size = Math.round(ZeroOnePalette.dp(mContext, mActive ? 28f : 24f));
            float inset = ZeroOnePalette.dp(mContext, 22f);
            float middle = whole.centerY();
            float iconLeft = right ? whole.left + inset : whole.right - inset - size;
            icon.setBounds(Math.round(iconLeft), Math.round(middle - size / 2f),
                    Math.round(iconLeft) + size, Math.round(middle - size / 2f) + size);
            icon.setTint(ink);
            icon.draw(canvas);
            mText.setColor(ink);
            float textLeft = right ? iconLeft + size + inset / 2f
                    : iconLeft - inset / 2f - mText.measureText(word);
            canvas.drawText(word, textLeft,
                    middle - (mText.ascent() + mText.descent()) / 2f, mText);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(ColorFilter filter) {}

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
