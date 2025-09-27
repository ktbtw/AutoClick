package com.xy.autoclick.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;
import android.widget.TextView;
import android.widget.FrameLayout;
import android.view.MotionEvent;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Canvas;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.xy.autoclick.R;
import com.xy.autoclick.data.PointRepository;
import com.xy.autoclick.model.PointRecord;

public class OverlayService extends Service {

    private static final String CHANNEL_ID = "overlay_channel";

    private WindowManager windowManager;
    private View overlayView;
    private View overlayIconView;
    private View overlayMenuView;
    private PointRepository repository;
    private FrameLayout touchLayer;
    private java.util.List<PointRecord> tempRecords = new java.util.ArrayList<>();
    private View finishButtonView;
    private View saveEditButtonView;
    private long lastPointTimestampMs = -1L;
    private boolean isEditMode = false;
    private long editSessionId = -1L;
    private int draggingIndex = -1;

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        repository = new PointRepository(this);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                case "ACTION_SHOW_FLOAT":
                    showFloatingIcon();
                    break;
                case "ACTION_EXPAND_MENU":
                    expandMenu();
                    break;
                case "ACTION_START_RECORD":
                    handleStartRecord();
                    break;
                case "ACTION_STOP_RECORD":
                    handleStopRecord();
                    break;
                case "ACTION_EDIT_SESSION":
                    long sid = intent.getLongExtra("sessionId", -1L);
                    handleStartEdit(sid);
                    break;
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        detachTouchLayer();
    }

    private Notification buildNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.overlay_notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(channel);
        }
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(getString(R.string.overlay_notification_title))
                .setContentText(getString(R.string.overlay_notification_content))
                .setOngoing(true);
        return builder.build();
    }

    private void attachTouchLayer() {
        if (touchLayer != null) return;
        touchLayer = new FrameLayout(this) {
            Paint borderPaint = new Paint();
            Paint fillPaint = new Paint();
            Paint textPaint = new Paint();
            {
                borderPaint.setColor(Color.parseColor("#2E7DFF"));
                borderPaint.setStyle(Paint.Style.STROKE);
                borderPaint.setStrokeWidth(4f);

                fillPaint.setColor(Color.parseColor("#CCFFFFFF"));
                fillPaint.setStyle(Paint.Style.FILL);

                textPaint.setColor(Color.parseColor("#102A56"));
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(32f);
                textPaint.setAntiAlias(true);
            }
            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                final int size = tempRecords.size();
                for (int i = 0; i < size; i++) {
                    PointRecord p = tempRecords.get(i);
                    // icon: filled circle + border + order number
                    canvas.drawCircle(p.x, p.y, 24f, fillPaint);
                    canvas.drawCircle(p.x, p.y, 24f, borderPaint);
                    String num = String.valueOf(i + 1);
                    float y = p.y - (textPaint.descent() + textPaint.ascent()) / 2f;
                    canvas.drawText(num, p.x, y, textPaint);
                }
            }
        };
        touchLayer.setBackgroundColor(Color.parseColor("#22000000"));
        touchLayer.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int x = (int) event.getX();
                int y = (int) event.getY();
                if (isEditMode) {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN: {
                            draggingIndex = findNearestPointIndex(x, y, 60);
                            return draggingIndex != -1;
                        }
                        case MotionEvent.ACTION_MOVE: {
                            if (draggingIndex != -1) {
                                PointRecord p = tempRecords.get(draggingIndex);
                                p.x = x; p.y = y;
                                touchLayer.invalidate();
                                return true;
                            }
                            return false;
                        }
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL: {
                            draggingIndex = -1;
                            return true;
                        }
                    }
                    return false;
                } else {
                    if (event.getAction() == MotionEvent.ACTION_DOWN) {
                        long now = SystemClock.uptimeMillis();
                        int size = tempRecords.size();
                        if (size > 0 && lastPointTimestampMs > 0) {
                            PointRecord prev = tempRecords.get(size - 1);
                            prev.delayMs = Math.max(0, now - lastPointTimestampMs);
                        }
                        tempRecords.add(new PointRecord(System.currentTimeMillis(), x, y, 0));
                        lastPointTimestampMs = now;
                        touchLayer.invalidate();
                        return true;
                    }
                    return false;
                }
            }
        });
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.START;
        windowManager.addView(touchLayer, lp);
    }

    private void detachTouchLayer() {
        if (touchLayer != null && windowManager != null) {
            windowManager.removeView(touchLayer);
            touchLayer = null;
            tempRecords.clear();
        }
    }

    private void showFloatingIcon() {
        if (overlayIconView != null) return;
        overlayIconView = LayoutInflater.from(this).inflate(R.layout.overlay_icon, null, false);
        View btn = overlayIconView.findViewById(R.id.btn_floater);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                expandMenu();
            }
        });
        overlayIconView.setOnTouchListener(new View.OnTouchListener() {
            private int lastX;
            private int lastY;
            private int initialX;
            private int initialY;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                WindowManager.LayoutParams lp = (WindowManager.LayoutParams) overlayIconView.getLayoutParams();
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        lastX = (int) event.getRawX();
                        lastY = (int) event.getRawY();
                        initialX = lp.x;
                        initialY = lp.y;
                        return false; // 允许点击事件继续处理
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) event.getRawX() - lastX;
                        int dy = (int) event.getRawY() - lastY;
                        lp.x = initialX + dx;
                        lp.y = initialY + dy;
                        windowManager.updateViewLayout(overlayIconView, lp);
                        return true;
                    default:
                        return false;
                }
            }
        });
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 24;
        lp.y = 200;
        windowManager.addView(overlayIconView, lp);
    }

    private void removeFloatingIcon() {
        if (overlayIconView != null && windowManager != null) {
            windowManager.removeView(overlayIconView);
            overlayIconView = null;
        }
    }

    private void expandMenu() {
        if (overlayMenuView != null) return;
        removeFloatingIcon();
        overlayMenuView = LayoutInflater.from(this).inflate(R.layout.overlay_menu, null, false);
        View btnRecord = overlayMenuView.findViewById(R.id.btn_record);
        View btnFinish = overlayMenuView.findViewById(R.id.btn_finish);
        btnRecord.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handleStartRecord();
            }
        });
        btnFinish.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handleStopRecord();
            }
        });
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = 24;
        lp.y = 180;
        windowManager.addView(overlayMenuView, lp);
    }

    private void collapseMenu() {
        if (overlayMenuView != null && windowManager != null) {
            windowManager.removeView(overlayMenuView);
            overlayMenuView = null;
        }
        if (overlayIconView == null) {
            showFloatingIcon();
        }
    }

    private void attachFinishButton() {
        if (finishButtonView != null) return;
        TextView tv = new TextView(this);
        tv.setText(R.string.overlay_finish);
        tv.setTextColor(Color.WHITE);
        tv.setPadding(24, 12, 24, 12);
        tv.setBackgroundColor(Color.parseColor("#802E7DFF"));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handleStopRecord();
            }
        });
        finishButtonView = tv;

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = 24;
        lp.y = 48;
        windowManager.addView(finishButtonView, lp);
    }

    private void detachFinishButton() {
        if (finishButtonView != null && windowManager != null) {
            windowManager.removeView(finishButtonView);
            finishButtonView = null;
        }
    }

    private void handleStartRecord() {
        isEditMode = false;
        editSessionId = -1L;
        collapseMenu();
        attachTouchLayer();
        attachFinishButton();
        lastPointTimestampMs = -1L;
        Toast.makeText(this, R.string.overlay_menu_record, Toast.LENGTH_SHORT).show();
    }

    private void handleStopRecord() {
        if (!tempRecords.isEmpty()) {
            // 为最后一个点补充到结束的时间
            long now = SystemClock.uptimeMillis();
            if (lastPointTimestampMs > 0) {
                PointRecord last = tempRecords.get(tempRecords.size() - 1);
                last.delayMs = Math.max(0, now - lastPointTimestampMs);
            }
            repository.saveSession(new java.util.ArrayList<>(tempRecords));
            tempRecords.clear();
            Toast.makeText(this, R.string.recorded_points_title, Toast.LENGTH_SHORT).show();
            // 通知界面刷新记录列表
            Intent updated = new Intent("com.xy.autoclick.SESSIONS_UPDATED");
            updated.setPackage(getPackageName());
            sendBroadcast(updated);
        }
        detachTouchLayer();
        lastPointTimestampMs = -1L;
        detachFinishButton();
        detachSaveEditButton();
    }

    private void handleStartEdit(long sessionId) {
        if (sessionId <= 0) return;
        java.util.List<com.xy.autoclick.model.RecordingSession> sessions = repository.loadSessions();
        for (com.xy.autoclick.model.RecordingSession s : sessions) {
            if (s.id == sessionId) {
                isEditMode = true;
                editSessionId = sessionId;
                tempRecords.clear();
                tempRecords.addAll(s.points);
                attachTouchLayer();
                attachSaveEditButton();
                touchLayer.invalidate();
                Toast.makeText(this, "编辑模式", Toast.LENGTH_SHORT).show();
                break;
            }
        }
    }

    private int findNearestPointIndex(int x, int y, int thresholdPx) {
        int idx = -1;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < tempRecords.size(); i++) {
            PointRecord p = tempRecords.get(i);
            double dx = p.x - x; double dy = p.y - y;
            double d = Math.hypot(dx, dy);
            if (d < best && d <= thresholdPx) { best = d; idx = i; }
        }
        return idx;
    }

    // 编辑模式入口（载入一组点位到触摸层并允许拖动，保存后写回）
    private void enterEditMode(java.util.List<PointRecord> points) {
        tempRecords.clear();
        tempRecords.addAll(points);
        attachTouchLayer();
        attachSaveEditButton();
        touchLayer.invalidate();
    }

    private void attachSaveEditButton() {
        if (saveEditButtonView != null) return;
        TextView tv = new TextView(this);
        tv.setText("保存");
        tv.setTextColor(Color.WHITE);
        tv.setPadding(24, 12, 24, 12);
        tv.setBackgroundColor(Color.parseColor("#802596A9"));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isEditMode && editSessionId > 0) {
                    repository.updateSessionPoints(editSessionId, new java.util.ArrayList<>(tempRecords));
                } else {
                    repository.saveSession(new java.util.ArrayList<>(tempRecords));
                }
                Intent updated = new Intent("com.xy.autoclick.SESSIONS_UPDATED");
                updated.setPackage(getPackageName());
                sendBroadcast(updated);
                detachTouchLayer();
                detachSaveEditButton();
            }
        });
        saveEditButtonView = tv;

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = 24;
        lp.y = 120;
        windowManager.addView(saveEditButtonView, lp);
    }

    private void detachSaveEditButton() {
        if (saveEditButtonView != null && windowManager != null) {
            windowManager.removeView(saveEditButtonView);
            saveEditButtonView = null;
        }
    }
}


