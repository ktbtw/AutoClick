package com.xy.autoclick.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

public class SimpleDrawingView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private Bitmap buffer;
    private Canvas bufferCanvas;

    public SimpleDrawingView(Context context) {
        super(context);
        init();
    }

    public SimpleDrawingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(Color.parseColor("#102A56"));
        paint.setStrokeWidth(12f);
        setBackgroundColor(Color.WHITE);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        buffer = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        bufferCanvas = new Canvas(buffer);
        buffer.eraseColor(Color.TRANSPARENT);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (buffer != null) canvas.drawBitmap(buffer, 0, 0, null);
        canvas.drawPath(path, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                path.moveTo(x, y);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                path.lineTo(x, y);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (bufferCanvas != null) bufferCanvas.drawPath(path, paint);
                path.reset();
                invalidate();
                return true;
        }
        return super.onTouchEvent(event);
    }

    public void clear() {
        if (buffer != null) buffer.eraseColor(Color.TRANSPARENT);
        path.reset();
        invalidate();
    }

    public Bitmap exportBitmap() {
        int size = Math.min(getWidth(), getHeight());
        size = Math.max(size, 128);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        out.eraseColor(Color.TRANSPARENT);
        if (buffer != null) {
            android.graphics.Rect src = new android.graphics.Rect(0, 0, getWidth(), getHeight());
            android.graphics.Rect dst = new android.graphics.Rect(0, 0, size, size);
            c.drawBitmap(buffer, src, dst, null);
        }
        return out;
    }
}
