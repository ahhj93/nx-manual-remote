package com.samsungimaging.connectionmanager.look;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/** A cell of the photo grid: as high as it is wide. */
public class Square extends FrameLayout {

    public Square(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int width, int height) {
        super.onMeasure(width, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(width), MeasureSpec.EXACTLY));
    }
}
