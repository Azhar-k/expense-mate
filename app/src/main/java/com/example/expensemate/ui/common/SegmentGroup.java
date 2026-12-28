package com.example.expensemate.ui.common;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.shape.ShapeAppearanceModel;

/** A toggle group whose chosen button is a whole pill; the library squares off the corners between buttons. */
public class SegmentGroup extends MaterialButtonToggleGroup {
    private static final int CORNER_DP = 20;

    public SegmentGroup(@NonNull Context context) {
        super(context);
    }

    public SegmentGroup(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    // The library reshapes the buttons each time it measures them, so this has to come after
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        ShapeAppearanceModel pill = ShapeAppearanceModel.builder()
                .setAllCornerSizes(CORNER_DP * getResources().getDisplayMetrics().density).build();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof MaterialButton) {
                ((MaterialButton) child).setShapeAppearanceModel(pill);
            }
        }
    }
}
