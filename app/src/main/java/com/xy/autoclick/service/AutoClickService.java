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

    private android.os.Handler playHandler;
    private volatile boolean isPlaying = false;
    private static final String ACTION_PLAYBACK_STARTED = "com.xy.autoclick.PLAYBACK_STARTED";
    private static final String ACTION_PLAYBACK_FINISHED = "com.xy.autoclick.PLAYBACK_FINISHED";
    private static final String TAG = "AutoClickPlay";
    private static final String ACTION_TAP_COMPLETED = "com.xy.autoclick.TAP_COMPLETED";
    // 串行回放所需的临时状态
    private java.util.List<PointRecord> playingPoints;
    private int playingIndex = 0;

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
        playHandler = new Handler(Looper.getMainLooper());
        android.util.Log.d(TAG, "onServiceConnected");
    }

    @Override
    public int onStartCommand(android.content.Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            android.util.Log.d(TAG, "onStartCommand action=" + action);
            if ("ACTION_TRIGGER_CLICK".equals(action)) {
                performSingleTap(540, 1200, 50);
            } else if ("ACTION_PLAY_SEQUENCE".equals(action)) {
                playSequence();
            } else if ("ACTION_PLAY_SESSION".equals(action)) {
                long sid = intent.getLongExtra("sessionId", -1L);
                android.util.Log.d(TAG, "ACTION_PLAY_SESSION sid=" + sid);
                if (sid > 0) playSessionById(sid);
            } else if ("ACTION_TAP_AT".equals(action)) {
                int x = intent.getIntExtra("x", -1);
                int y = intent.getIntExtra("y", -1);
                android.util.Log.d(TAG, "ACTION_TAP_AT x=" + x + " y=" + y);
                if (x >= 0 && y >= 0) performSingleTap(x, y, 50);
            }
        }
        // 无需前台保活，避免系统要求 startForeground
        return START_NOT_STICKY;
    }

    private void cancelPlaybackIfRunning() {
        android.util.Log.d(TAG, "cancelPlaybackIfRunning isPlaying=" + isPlaying);
        if (playHandler != null) {
            playHandler.removeCallbacksAndMessages(null);
        }
        if (isPlaying) {
            isPlaying = false;
            sendPlaybackBroadcast(ACTION_PLAYBACK_FINISHED);
        }
        playingPoints = null;
        playingIndex = 0;
    }

    private void sendPlaybackBroadcast(String action) {
        try {
            android.util.Log.d(TAG, "sendPlaybackBroadcast action=" + action);
            android.content.Intent i = new android.content.Intent(action);
            i.setPackage(getPackageName());
            sendBroadcast(i);
        } catch (Throwable ignored) {}
    }

    private void sendTapCompletedBroadcast(int x, int y) {
        try {
            android.util.Log.d(TAG, "sendTapCompleted x=" + x + ", y=" + y);
            android.content.Intent i = new android.content.Intent(ACTION_TAP_COMPLETED);
            i.setPackage(getPackageName());
            i.putExtra("x", x);
            i.putExtra("y", y);
            sendBroadcast(i);
        } catch (Throwable ignored) {}
    }

    private void performSingleTap(int x, int y, long durationMs) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        // 将记录时的本地坐标转换为屏幕绝对坐标（补偿状态栏高度）
        int adjustedX = x;
        int adjustedY = y + getStatusBarHeight();
        android.util.Log.d(TAG, "performSingleTap immediate x=" + x + ", y=" + y + ", adjusted=(" + adjustedX + "," + adjustedY + ") dur=" + durationMs);
        // 先广播动画，降低感知延迟
        try {
            android.content.SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
            boolean tapAnim = p.getBoolean("tap_anim_enabled", true);
            if (tapAnim) {
                android.content.Intent anim = new android.content.Intent("com.xy.autoclick.SHOW_TAP_ANIM");
                anim.setPackage(getPackageName());
                anim.putExtra("x", adjustedX);
                anim.putExtra("y", adjustedY);
                sendBroadcast(anim);
            }
        } catch (Throwable ignored) {}

        Path path = new Path();
        path.moveTo(adjustedX, adjustedY);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0, durationMs);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        android.util.Log.d(TAG, "dispatchGesture (immediate) start");
        dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                super.onCompleted(gestureDescription);
                android.util.Log.d(TAG, "dispatchGesture (immediate) onCompleted");
                sendTapCompletedBroadcast(adjustedX, adjustedY);
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                super.onCancelled(gestureDescription);
                android.util.Log.d(TAG, "dispatchGesture (immediate) onCancelled");
                sendTapCompletedBroadcast(adjustedX, adjustedY);
            }
        }, null);
    }

    // 带完成回调的点击（用于串行队列）
    private void performSingleTap(int x, int y, long durationMs, final java.lang.Runnable onDone) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            if (onDone != null) onDone.run();
            return;
        }
        int adjustedX = x;
        int adjustedY = y + getStatusBarHeight();
        android.util.Log.d(TAG, "performSingleTap queued x=" + x + ", y=" + y + ", adjusted=(" + adjustedX + "," + adjustedY + ") dur=" + durationMs + ", idx=" + playingIndex);
        try {
            android.content.SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
            boolean tapAnim = p.getBoolean("tap_anim_enabled", true);
            if (tapAnim) {
                android.content.Intent anim = new android.content.Intent("com.xy.autoclick.SHOW_TAP_ANIM");
                anim.setPackage(getPackageName());
                anim.putExtra("x", adjustedX);
                anim.putExtra("y", adjustedY);
                sendBroadcast(anim);
            }
        } catch (Throwable ignored) {}

        Path path = new Path();
        path.moveTo(adjustedX, adjustedY);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0, durationMs);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        android.util.Log.d(TAG, "dispatchGesture (queued) start idx=" + playingIndex);
        dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription gestureDescription) {
                super.onCompleted(gestureDescription);
                android.util.Log.d(TAG, "dispatchGesture (queued) onCompleted idx=" + playingIndex);
                sendTapCompletedBroadcast(adjustedX, adjustedY);
                if (onDone != null) onDone.run();
            }

            @Override
            public void onCancelled(GestureDescription gestureDescription) {
                super.onCancelled(gestureDescription);
                android.util.Log.d(TAG, "dispatchGesture (queued) onCancelled idx=" + playingIndex);
                sendTapCompletedBroadcast(adjustedX, adjustedY);
                if (onDone != null) onDone.run();
            }
        }, null);
    }

    private int getStatusBarHeight() {
        int result = 0;
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) {
            result = getResources().getDimensionPixelSize(resId);
        }
        android.util.Log.d(TAG, "getStatusBarHeight=" + result);
        return result;
    }

    private void playSequence() {
        PointRepository repo = new PointRepository(this);
        final List<PointRecord> list = repo.load();
        if (list.isEmpty()) return;
        android.util.Log.d(TAG, "playSequence size=" + list.size());
        startPlayback(list);
    }

    private void playSessionById(long sessionId) {
        PointRepository repo = new PointRepository(this);
        java.util.List<com.xy.autoclick.model.RecordingSession> sessions = repo.loadSessions();
        com.xy.autoclick.model.RecordingSession target = null;
        for (com.xy.autoclick.model.RecordingSession s : sessions) {
            if (s.id == sessionId) { target = s; break; }
        }
        if (target == null || target.points == null || target.points.isEmpty()) return;
        android.util.Log.d(TAG, "playSessionById id=" + sessionId + ", points=" + target.points.size());
        // 若设置为仅桌面执行且当前不在桌面，先回到桌面再执行
        if (target.homeOnly && !isOnHomeScreen()) {
            android.util.Log.d(TAG, "homeOnly session, not on home -> perform HOME then delay");
            try { performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME); } catch (Throwable ignored) {}
            if (playHandler == null) playHandler = new Handler(Looper.getMainLooper());
            final java.util.List<com.xy.autoclick.model.PointRecord> pointsToPlay = new java.util.ArrayList<>(target.points);
            playHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    startPlayback(pointsToPlay);
                }
            }, 700);
        } else {
            startPlayback(target.points);
        }
    }

    // 串行开始回放，确保一个手势完成后再注入下一个
    private void startPlayback(java.util.List<PointRecord> points) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        android.util.Log.d(TAG, "startPlayback size=" + (points == null ? -1 : points.size()) + ", activeWindow=" + getActiveWindowPackage());
        cancelPlaybackIfRunning();
        if (playHandler == null) playHandler = new Handler(Looper.getMainLooper());
        isPlaying = true;
        sendPlaybackBroadcast(ACTION_PLAYBACK_STARTED);
        playingPoints = new java.util.ArrayList<>(points);
        playingIndex = 0;
        // 立即播放第一个点
        playNextInQueue(/*delayBefore=*/0);
    }

    private void playNextInQueue(long delayBeforeMs) {
        if (!isPlaying || playingPoints == null) {
            finishPlayback();
            return;
        }
        if (playingIndex >= playingPoints.size()) {
            finishPlayback();
            return;
        }
        final PointRecord current = playingPoints.get(playingIndex);
        android.util.Log.d(TAG, "playNextInQueue idx=" + playingIndex + ", delayBeforeMs=" + delayBeforeMs + ", x=" + current.x + ", y=" + current.y + ", prevDelayMs=" + (playingIndex > 0 ? playingPoints.get(playingIndex - 1).delayMs : 0));
        // 在指定延迟后注入点击，完成后推进到下一个
        playHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                performSingleTap(current.x, current.y, 50, new Runnable() {
                    @Override
                    public void run() {
                        // 当前完成，推进索引，并用当前点记录的 delay 作为到下一点的间隔
                        playingIndex++;
                        long nextDelay = (playingIndex - 1 >= 0 && playingIndex - 1 < playingPoints.size())
                                ? Math.max(0, playingPoints.get(playingIndex - 1).delayMs)
                                : 0;
                        android.util.Log.d(TAG, "gestureDone, next idx=" + playingIndex + ", nextDelay=" + nextDelay);
                        playNextInQueue(nextDelay);
                    }
                });
            }
        }, Math.max(0, delayBeforeMs));
    }

    private void finishPlayback() {
        android.util.Log.d(TAG, "finishPlayback isPlaying=" + isPlaying + ", idx=" + playingIndex + "/" + (playingPoints == null ? -1 : playingPoints.size()));
        isPlaying = false;
        playingPoints = null;
        playingIndex = 0;
        sendPlaybackBroadcast(ACTION_PLAYBACK_FINISHED);
    }

    private String getActiveWindowPackage() {
        try {
            android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && root.getPackageName() != null) {
                return String.valueOf(root.getPackageName());
            }
        } catch (Throwable ignored) {}
        return "null";
    }

    private boolean isOnHomeScreen() {
        String pkg = getActiveWindowPackage();
        boolean onHome = pkg != null && (pkg.contains("launcher") || pkg.contains("home"));
        android.util.Log.d(TAG, "isOnHomeScreen pkg=" + pkg + " => " + onHome);
        return onHome;
    }
}


