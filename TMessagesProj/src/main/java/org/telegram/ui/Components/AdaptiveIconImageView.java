package org.telegram.ui.Components;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.AndroidUtilities;

public class AdaptiveIconImageView extends ImageView {
    public static final float ICONS_ROUND_RADIUS = 18;

    private Drawable foreground;
    private final Path path = new Path();
    private int outerPadding = AndroidUtilities.dp(5);
    private int backgroundOuterPadding = AndroidUtilities.dp(42);

    public AdaptiveIconImageView(Context context) {
        super(context);
    }

    public void setForeground(int res) {
        foreground = res == Resources.ID_NULL ? null : ContextCompat.getDrawable(getContext(), res);
        invalidate();
    }

    public void setForeground(Drawable drawable) {
        foreground = drawable;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updatePath();
    }

    public void setPadding(int padding) {
        setPadding(padding, padding, padding, padding);
    }

    public void setOuterPadding(int outerPadding) {
        this.outerPadding = outerPadding;
    }

    public void setBackgroundOuterPadding(int backgroundOuterPadding) {
        this.backgroundOuterPadding = backgroundOuterPadding;
    }

    @Override
    public void draw(Canvas canvas) {
        canvas.save();
        canvas.clipPath(path);
        // A single-layer icon is laid out like a foreground layer, so its glyph matches layered icons.
        int padding = foreground != null ? backgroundOuterPadding : outerPadding * 2;
        canvas.scale(1f + padding / (float) getWidth(), 1f + padding / (float) getHeight(), getWidth() / 2f, getHeight() / 2f);
        super.draw(canvas);
        canvas.restore();

        if (foreground != null) {
            foreground.setBounds(-outerPadding, -outerPadding, getWidth() + outerPadding, getHeight() + outerPadding);
            foreground.draw(canvas);
        }
    }

    private void updatePath() {
        path.rewind();
        path.addCircle(getWidth() / 2f, getHeight() / 2f, Math.min(getWidth() - getPaddingLeft() - getPaddingRight(), getHeight() - getPaddingTop() - getPaddingBottom()) / 2f, Path.Direction.CW);
    }
}
