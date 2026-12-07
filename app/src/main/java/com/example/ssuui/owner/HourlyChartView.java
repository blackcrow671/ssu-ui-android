package com.example.ssuui.owner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.example.ssuui.R;
import com.google.android.material.color.MaterialColors;

/**
 * 운영 통계(O6)의 시간대별 대기 팀 막대 그래프.
 * 기본으로 11시~21시를 보여 주고, 그 밖의 시간에 기록이 있으면 범위를 넓힌다.
 * 가장 붐빈 시간 막대만 진하게 칠하고, 막대 아래에 시각을 적는다.
 */
public class HourlyChartView extends View {

    private static final int DEFAULT_FIRST_HOUR = 11;
    private static final int DEFAULT_LAST_HOUR = 21;
    private static final String[] HOUR_LABELS = new String[24];

    static {
        for (int h = 0; h < 24; h++) HOUR_LABELS[h] = String.valueOf(h);
    }

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint baselinePaint = new Paint();
    private final Path barPath = new Path();
    private final RectF barRect = new RectF();
    private final float[] barRadii;

    private final int peakColor;
    private final int barColor;
    private final float baselineHeight;
    private final float labelGap;

    private final int[] hourly = new int[24];
    private int peakHour = -1;
    private int firstHour = DEFAULT_FIRST_HOUR;
    private int lastHour = DEFAULT_LAST_HOUR;
    private int maxCount;

    public HourlyChartView(@NonNull Context context) {
        this(context, null);
    }

    public HourlyChartView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        float radius = 4 * density;
        // 위쪽 두 모서리만 둥글게
        barRadii = new float[]{radius, radius, radius, radius, 0, 0, 0, 0};
        baselineHeight = 2 * density;
        labelGap = 6 * density;

        peakColor = ContextCompat.getColor(context, R.color.primary);
        barColor = ContextCompat.getColor(context, R.color.primary_container);
        int labelColor = MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                ContextCompat.getColor(context, R.color.on_surface));
        baselinePaint.setColor(MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorOutlineVariant, labelColor));

        // 앱 글자 크기 설정을 따르도록 sp 로 계산
        labelPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12,
                getResources().getDisplayMetrics()));
        labelPaint.setColor(labelColor);
        labelPaint.setTextAlign(Paint.Align.CENTER);

        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        updateDescription();
    }

    /** 0시~23시 팀 수와 가장 붐빈 시간(없으면 -1) */
    public void setData(@NonNull int[] hourly24, int peakHour) {
        System.arraycopy(hourly24, 0, hourly, 0, hourly.length);
        this.peakHour = peakHour;

        int first = DEFAULT_FIRST_HOUR;
        int last = DEFAULT_LAST_HOUR;
        for (int h = 0; h < 24; h++) {
            if (hourly[h] > 0) {
                first = Math.min(first, h);
                last = Math.max(last, h);
            }
        }
        firstHour = first;
        lastHour = last;

        maxCount = 0;
        for (int h = firstHour; h <= lastHour; h++) maxCount = Math.max(maxCount, hourly[h]);

        updateDescription();
        invalidate();
    }

    /** TalkBack 이 읽을 요약 */
    private void updateDescription() {
        Context context = getContext();
        if (peakHour >= 0 && hourly[peakHour] > 0) {
            setContentDescription(context.getString(R.string.stats_chart_description,
                    peakHour, peakHour + 1, hourly[peakHour]));
        } else {
            setContentDescription(context.getString(R.string.stats_chart_description_empty));
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int count = lastHour - firstHour + 1;
        float left = getPaddingLeft();
        float width = getWidth() - getPaddingLeft() - getPaddingRight();
        float slot = width / count;
        float barWidth = slot * 0.62f;

        Paint.FontMetrics fm = labelPaint.getFontMetrics();
        float labelBaseline = getHeight() - getPaddingBottom() - fm.descent;
        float barBottom = labelBaseline + fm.ascent - labelGap;
        float barAreaHeight = barBottom - getPaddingTop();
        if (barAreaHeight <= 0) return;

        // 시간이 많으면 2시간(18시간 넘으면 3시간)마다 시각을 적는다
        int labelStep = count > 18 ? 3 : count > 13 ? 2 : 1;

        for (int i = 0; i < count; i++) {
            int hour = firstHour + i;
            float centerX = left + slot * i + slot / 2;
            float barLeft = centerX - barWidth / 2;
            float barRight = centerX + barWidth / 2;

            int value = hourly[hour];
            if (value > 0 && maxCount > 0) {
                float barHeight = Math.max(baselineHeight, barAreaHeight * value / maxCount);
                barRect.set(barLeft, barBottom - barHeight, barRight, barBottom);
                barPath.reset();
                barPath.addRoundRect(barRect, barRadii, Path.Direction.CW);
                barPaint.setColor(hour == peakHour ? peakColor : barColor);
                canvas.drawPath(barPath, barPaint);
            } else {
                canvas.drawRect(barLeft, barBottom - baselineHeight, barRight, barBottom, baselinePaint);
            }

            if (i % labelStep == 0) {
                canvas.drawText(HOUR_LABELS[hour], centerX, labelBaseline, labelPaint);
            }
        }
    }
}
