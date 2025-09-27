package com.xy.autoclick.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.RequiresApi;

import com.xy.autoclick.data.PointRepository;
import com.xy.autoclick.model.PointRecord;

import java.util.List;

public class AutoClickService extends AccessibilityService {

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // no-op
    }

    @Override
    public void onInterrupt() {
        // no-op
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
    }

    @Override
    public int onStartCommand(android.content.Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if ("ACTION_TRIGGER_CLICK".equals(action)) {
                performSingleTap(540, 1200, 50);
            } else if ("ACTION_PLAY_SEQUENCE".equals(action)) {
                playSequence();
            } else if ("ACTION_PLAY_SESSION".equals(action)) {
                long sid = intent.getLongExtra("sessionId", -1L);
                if (sid > 0) playSessionById(sid);
            } else if ("ACTION_TAP_AT".equals(action)) {
                int x = intent.getIntExtra("x", -1);
                int y = intent.getIntExtra("y", -1);
                if (x >= 0 && y >= 0) performSingleTap(x, y, 50);
            }
        }
        return super.onStartCommand(intent, flags, startId);
    }

    private void performSingleTap(int x, int y, long durationMs) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        // 将记录时的本地坐标转换为屏幕绝对坐标（补偿状态栏高度）
        int adjustedX = x;
        int adjustedY = y + getStatusBarHeight();
        Path path = new Path();
        path.moveTo(adjustedX, adjustedY);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0, durationMs);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                super.onCompleted(gestureDescription);
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                super.onCancelled(gestureDescription);
            }
        }, null);
        // 通知 OverlayService 渲染点击动画
        try {
            android.content.Intent anim = new android.content.Intent("com.xy.autoclick.SHOW_TAP_ANIM");
            anim.setPackage(getPackageName());
            anim.putExtra("x", adjustedX);
            anim.putExtra("y", adjustedY);
            sendBroadcast(anim);
        } catch (Throwable ignored) {}
    }

    private int getStatusBarHeight() {
        int result = 0;
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) {
            result = getResources().getDimensionPixelSize(resId);
        }
        return result;
    }

    private void playSequence() {
        PointRepository repo = new PointRepository(this);
        final List<PointRecord> list = repo.load();
        if (list.isEmpty()) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        Handler handler = new Handler(Looper.getMainLooper());
        long acc = 0;
        for (final PointRecord p : list) {
            final long delay = acc; // 首帧立即执行，其后累加自身延时
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    performSingleTap(p.x, p.y, 50);
                }
            }, delay);
            acc += p.delayMs;
        }
    }

    private void playSessionById(long sessionId) {
        PointRepository repo = new PointRepository(this);
        java.util.List<com.xy.autoclick.model.RecordingSession> sessions = repo.loadSessions();
        com.xy.autoclick.model.RecordingSession target = null;
        for (com.xy.autoclick.model.RecordingSession s : sessions) {
            if (s.id == sessionId) { target = s; break; }
        }
        if (target == null || target.points == null || target.points.isEmpty()) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        Handler handler = new Handler(Looper.getMainLooper());
        long acc = 0;
        for (final PointRecord p : target.points) {
            final long delay = acc; // 第一笔立即点击
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    performSingleTap(p.x, p.y, 50);
                }
            }, delay);
            acc += p.delayMs;
        }
    }
}


