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
import android.widget.LinearLayout;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.view.MotionEvent;
import android.view.ViewParent;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Canvas;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.xy.autoclick.R;
import com.xy.autoclick.data.PointRepository;
import com.xy.autoclick.model.PointRecord;
import com.xy.autoclick.model.RecordingSession;

public class OverlayService extends Service {

    private static final String CHANNEL_ID = "overlay_channel";
    private static final String TAG = "OverlayMenu";

    private WindowManager windowManager;
    private android.content.SharedPreferences overlayPrefs;
    private View overlayView;
    private View overlayIconView;
    private View overlayMenuView;
    private int lastIconX = 24;
    private int lastIconY = 200;
    private int lastMenuX = Integer.MIN_VALUE;
    private int lastMenuY = Integer.MIN_VALUE;
    private boolean isGlobalButtonsEditMode = false;
    private java.util.Map<Long, View> sessionIdToGlobalButton = new java.util.HashMap<>();
    private java.util.Map<Long, WindowManager.LayoutParams> sessionIdToLp = new java.util.HashMap<>();
    private java.util.Map<Long, View> sessionIdToRow = new java.util.HashMap<>();
    private PointRepository repository;
    private FrameLayout touchLayer;
    private android.content.BroadcastReceiver tapAnimReceiver;
    private android.content.BroadcastReceiver playbackStateReceiver;
    private android.content.BroadcastReceiver overlayIconSettingsReceiver;
    private boolean isPlaybackRunning = false;
    private long pendingSessionId = -1L;
    private View reusableTapRipple;
    private java.util.List<PointRecord> tempRecords = new java.util.ArrayList<>();
    private View finishButtonView;
    private View saveEditButtonView;
    private long lastPointTimestampMs = -1L;
    private boolean isEditMode = false;
    private long editSessionId = -1L;
    private int draggingIndex = -1;
    private android.widget.ImageView editModeOutlineView;
    // 录制期为避免注入点击回流导致自触发，短时间内忽略接近注入点的触摸
    private long ignoreTouchUntilMs = 0L;
    private int ignoreTouchCenterX = Integer.MIN_VALUE;
    private int ignoreTouchCenterY = Integer.MIN_VALUE;
    private int ignoreTouchRadiusPx = 0;
    // 主线程定时器：用于在注入结束后恢复触摸层可触摸
    private android.os.Handler mainHandler;
    // 记录本次注入使用的按下坐标（在 ACTION_UP 时发起注入）
    private int lastDownXForInject = Integer.MIN_VALUE;
    private int lastDownYForInject = Integer.MIN_VALUE;
    // 设置项：注入前等待毫秒（0-100）
    private int injectDelayMs = 60;
    // TAP 完成广播接收器
    private android.content.BroadcastReceiver tapCompletedReceiver;

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        repository = new PointRepository(this);
        overlayPrefs = getSharedPreferences("overlay_prefs", MODE_PRIVATE);
        mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        // 默认忽略半径
        try { ignoreTouchRadiusPx = dp(36); } catch (Throwable ignored) {}
        // 读取可调延时
        try {
            android.content.SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
            injectDelayMs = Math.min(100, Math.max(0, sp.getInt("record_inject_delay_ms", 60)));
        } catch (Throwable ignored) {}
        // 注册 TAP_COMPLETED，收到后立即恢复触摸层
        if (tapCompletedReceiver == null) {
            tapCompletedReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    if (intent != null && "com.xy.autoclick.TAP_COMPLETED".equals(intent.getAction())) {
                        setTouchLayerTouchable(true);
                    }
                }
            };
            try {
                registerReceiver(tapCompletedReceiver, new android.content.IntentFilter("com.xy.autoclick.TAP_COMPLETED"), android.content.Context.RECEIVER_NOT_EXPORTED);
            } catch (Throwable ignored) {}
        }

        // 监听悬浮国标图标设置变更，实时应用到图标
        if (overlayIconSettingsReceiver == null) {
            overlayIconSettingsReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    if (intent != null && "com.xy.autoclick.OVERLAY_ICON_SETTINGS_CHANGED".equals(intent.getAction())) {
                        try { applyIconSettingsToFloater(); } catch (Throwable ignored) {}
                    }
                }
            };
            try {
                registerReceiver(overlayIconSettingsReceiver, new android.content.IntentFilter("com.xy.autoclick.OVERLAY_ICON_SETTINGS_CHANGED"), android.content.Context.RECEIVER_NOT_EXPORTED);
            } catch (Throwable ignored) {}
        }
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
        if (tapAnimReceiver != null) {
            try { unregisterReceiver(tapAnimReceiver); } catch (Throwable ignored) {}
            tapAnimReceiver = null;
        }
        if (playbackStateReceiver != null) {
            try { unregisterReceiver(playbackStateReceiver); } catch (Throwable ignored) {}
            playbackStateReceiver = null;
        }
        if (tapCompletedReceiver != null) {
            try { unregisterReceiver(tapCompletedReceiver); } catch (Throwable ignored) {}
            tapCompletedReceiver = null;
        }
        if (overlayIconSettingsReceiver != null) {
            try { unregisterReceiver(overlayIconSettingsReceiver); } catch (Throwable ignored) {}
            overlayIconSettingsReceiver = null;
        }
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
                // 将屏幕绝对坐标转换为本视图坐标：减去当前视图在屏幕上的偏移
                int[] loc = new int[2];
                try { getLocationOnScreen(loc); } catch (Throwable ignored) {}
                final int offX = loc[0];
                final int offY = loc[1];
                for (int i = 0; i < size; i++) {
                    PointRecord p = tempRecords.get(i);
                    int drawX = p.x - offX;
                    int drawY = p.y - offY;
                    canvas.drawCircle(drawX, drawY, 24f, fillPaint);
                    canvas.drawCircle(drawX, drawY, 24f, borderPaint);
                    String num = String.valueOf(i + 1);
                    float y = drawY - (textPaint.descent() + textPaint.ascent()) / 2f;
                    canvas.drawText(num, drawX, y, textPaint);
                }
            }
        };
        // TouchLayer 全屏覆盖，坐标原点位于状态栏下方，因此绘制时需减去状态栏高度
        // 提供安全方法获取状态栏高度
        
        // 根据设置决定是否显示阴影
        try {
            android.content.SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
            boolean shadow = p.getBoolean("record_shadow_enabled", true);
            touchLayer.setBackgroundColor(shadow ? Color.parseColor("#22000000") : Color.TRANSPARENT);
        } catch (Throwable ignored) {
            touchLayer.setBackgroundColor(Color.parseColor("#22000000"));
        }
        touchLayer.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                // 使用原始屏幕坐标，确保录制与回放坐标空间一致（尤其横屏）
                int x = (int) event.getRawX();
                int y = (int) event.getRawY();
                // 若处于注入保护窗口内且接近最近一次注入点，则直接吞掉，避免回流
                long nowCheck = android.os.SystemClock.uptimeMillis();
                if (nowCheck < ignoreTouchUntilMs && ignoreTouchRadiusPx > 0 &&
                        ignoreTouchCenterX != Integer.MIN_VALUE && ignoreTouchCenterY != Integer.MIN_VALUE) {
                    int dx_ = x - ignoreTouchCenterX;
                    int dy_ = y - ignoreTouchCenterY;
                    if ((long) dx_ * dx_ + (long) dy_ * dy_ <= (long) ignoreTouchRadiusPx * ignoreTouchRadiusPx) {
                        return true;
                    }
                }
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
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN: {
                            long now = SystemClock.uptimeMillis();
                            int size = tempRecords.size();
                            if (size > 0 && lastPointTimestampMs > 0) {
                                PointRecord prev = tempRecords.get(size - 1);
                                prev.delayMs = Math.max(0, now - lastPointTimestampMs);
                            }
                            tempRecords.add(new PointRecord(System.currentTimeMillis(), x, y, 0));
                            lastPointTimestampMs = now;
                            touchLayer.invalidate();
                            // 记录本次按下坐标，等到 ACTION_UP 再注入
                            lastDownXForInject = x;
                            lastDownYForInject = y;
                            return true;
                        }
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL: {
                            try {
                                android.content.SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
                                boolean enabled = p.getBoolean("record_inject_enabled", true);
                                if (enabled && lastDownXForInject != Integer.MIN_VALUE && lastDownYForInject != Integer.MIN_VALUE) {
                                    // 先让触摸层暂时不可触摸，再稍作延时注入，确保系统完成抬手与窗口标志更新
                                    setTouchLayerTouchable(false);
                                    final int tx = lastDownXForInject;
                                    final int ty = lastDownYForInject;
                                    ignoreTouchCenterX = tx;
                                    ignoreTouchCenterY = ty;
                                    long nowUp = android.os.SystemClock.uptimeMillis();
                                    // 50ms 注入 + 额外缓冲 => 250ms 忽略窗口
                                    ignoreTouchUntilMs = nowUp + 250;
                                    if (mainHandler != null) {
                                        // 等待窗口 flag 生效，按设置延时后注入
                                        final int delay = Math.min(100, Math.max(0, injectDelayMs));
                                        mainHandler.postDelayed(new java.lang.Runnable() {
                                            @Override
                                            public void run() {
                                                try {
                                                    android.content.Intent tap = new android.content.Intent(OverlayService.this, AutoClickService.class);
                                                    tap.setAction("ACTION_TAP_AT");
                                                    tap.putExtra("x", tx);
                                                    tap.putExtra("y", ty);
                                                    startService(tap);
                                                } catch (Throwable ignored) {}
                                            }
                                        }, delay);
                                        // 兜底：若未收到完成广播，定时恢复
                                        mainHandler.postDelayed(new java.lang.Runnable() {
                                            @Override
                                            public void run() {
                                                setTouchLayerTouchable(true);
                                            }
                                        }, 220);
                                    }
                                }
                            } catch (Throwable ignored) {}
                            // 清理
                            lastDownXForInject = Integer.MIN_VALUE;
                            lastDownYForInject = Integer.MIN_VALUE;
                            return true;
                        }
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

    // 切换触摸层是否可触摸，避免录制时注入事件被回流捕获
    private void setTouchLayerTouchable(boolean touchable) {
        if (touchLayer == null || windowManager == null) return;
        try {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) touchLayer.getLayoutParams();
            if (lp == null) return;
            int before = lp.flags;
            if (touchable) {
                lp.flags = (before & ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            } else {
                lp.flags = (before | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            }
            windowManager.updateViewLayout(touchLayer, lp);
        } catch (Throwable ignored) {}
    }

    private void showFloatingIcon() {
        if (overlayIconView != null) return;
        overlayIconView = LayoutInflater.from(this).inflate(R.layout.overlay_icon, null, false);
        try {
            if (overlayIconView instanceof ViewGroup) {
                ((ViewGroup) overlayIconView).setClipChildren(false);
                ((ViewGroup) overlayIconView).setClipToPadding(false);
            }
        } catch (Throwable ignored) {}
        View btn = overlayIconView.findViewById(R.id.btn_floater);
        // 直接拖动：按下即进入拖动；抬起若未移动则视为点击展开
        btn.setOnTouchListener(new View.OnTouchListener() {
            int downRawX, downRawY, startX, startY;
            long downTime;
            boolean dragging;
            final int touchSlop = 10;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                WindowManager.LayoutParams lp = (WindowManager.LayoutParams) overlayIconView.getLayoutParams();
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = (int) event.getRawX();
                        downRawY = (int) event.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        downTime = SystemClock.uptimeMillis();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        int dx = (int) event.getRawX() - downRawX;
                        int dy = (int) event.getRawY() - downRawY;
                        if (!dragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) dragging = true;
                        if (dragging) {
                            lp.x = startX + dx;
                            lp.y = startY + dy;
                            windowManager.updateViewLayout(overlayIconView, lp);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        int totalDx = (int) event.getRawX() - downRawX;
                        int totalDy = (int) event.getRawY() - downRawY;
                        long dt = SystemClock.uptimeMillis() - downTime;
                        // 记录最终位置
                        lastIconX = lp.x;
                        lastIconY = lp.y;
                        try { overlayPrefs.edit().putInt("floater_x", lastIconX).putInt("floater_y", lastIconY).apply(); } catch (Throwable ignored) {}
                        if (!dragging && Math.abs(totalDx) < touchSlop && Math.abs(totalDy) < touchSlop && dt < 250) {
                            expandMenu();
                        }
                        return true;
                    }
                }
                return false;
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
        lp.x = lastIconX;
        lp.y = lastIconY;
        windowManager.addView(overlayIconView, lp);
        // 添加到窗口后再应用一次设置，确保布局参数生效
        try { applyIconSettingsToFloater(); } catch (Throwable ignored) {}
    }

    private void removeFloatingIcon() {
        if (overlayIconView != null && windowManager != null) {
            windowManager.removeView(overlayIconView);
            overlayIconView = null;
        }
    }

    // 应用悬浮图标尺寸与动画设置
    private void applyIconSettingsToFloater() {
        try {
            if (overlayIconView == null) return;
            View btn = overlayIconView.findViewById(R.id.btn_floater);
            if (btn == null) return;
            android.content.SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
            int sizePercent = Math.min(200, Math.max(50, sp.getInt("overlay_icon_size_percent", 100)));
            boolean rotate = sp.getBoolean("overlay_icon_rotate", false);
            boolean bounce = sp.getBoolean("overlay_icon_bounce", false);
            int rotateSpeedPercent = Math.min(300, Math.max(50, sp.getInt("overlay_icon_rotate_speed_percent", 100)));
            int bounceHeightDp = Math.min(24, Math.max(0, sp.getInt("overlay_icon_bounce_height_dp", 6)));

            int base = dp(48);
            int w = Math.max(dp(24), Math.round(base * (sizePercent / 100f)));
            int h = w;
            android.view.ViewGroup.LayoutParams blp = btn.getLayoutParams();
            if (blp != null) {
                blp.width = w;
                blp.height = h;
                btn.setLayoutParams(blp);
            }

            // 取消裁切，保留上跳空间
            try {
                if (overlayIconView instanceof ViewGroup) {
                    ((ViewGroup) overlayIconView).setClipChildren(false);
                    ((ViewGroup) overlayIconView).setClipToPadding(false);
                }
            } catch (Throwable ignored) {}

            btn.clearAnimation();
            if (bounce) {
                int padTop = dp(bounceHeightDp);
                overlayIconView.setPadding(overlayIconView.getPaddingLeft(), padTop, overlayIconView.getPaddingRight(), overlayIconView.getPaddingBottom());
            } else {
                overlayIconView.setPadding(overlayIconView.getPaddingLeft(), 0, overlayIconView.getPaddingRight(), overlayIconView.getPaddingBottom());
            }

            if (rotate || bounce) {
                android.view.animation.AnimationSet set = new android.view.animation.AnimationSet(true);
                if (rotate) {
                    android.view.animation.RotateAnimation ra = new android.view.animation.RotateAnimation(
                            0f, 360f,
                            android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f,
                            android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f
                    );
                    long baseDur = 2000L;
                    long dur = Math.max(200L, Math.min(6000L, Math.round(baseDur * (100f / Math.max(1, rotateSpeedPercent)))));
                    ra.setDuration(dur);
                    ra.setRepeatCount(android.view.animation.Animation.INFINITE);
                    ra.setInterpolator(new android.view.animation.LinearInterpolator());
                    set.addAnimation(ra);
                }
                if (bounce) {
                    int by = dp(bounceHeightDp);
                    android.view.animation.TranslateAnimation ta = new android.view.animation.TranslateAnimation(0, 0, 0, -by);
                    ta.setDuration(600);
                    ta.setRepeatMode(android.view.animation.Animation.REVERSE);
                    ta.setRepeatCount(android.view.animation.Animation.INFINITE);
                    ta.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
                    set.addAnimation(ta);
                }
                btn.startAnimation(set);
            }
            // 确保窗口立即应用尺寸/内边距调整
            try {
                if (windowManager != null && overlayIconView.getWindowToken() != null) {
                    windowManager.updateViewLayout(overlayIconView, overlayIconView.getLayoutParams());
                }
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    private void expandMenu() {
        if (overlayMenuView != null) return;
        // 记录图标当前位置作为锚点
        if (overlayIconView != null) {
            WindowManager.LayoutParams iconLp = (WindowManager.LayoutParams) overlayIconView.getLayoutParams();
            lastIconX = iconLp.x; lastIconY = iconLp.y;
        }
        removeFloatingIcon();
        overlayMenuView = LayoutInflater.from(this).inflate(R.layout.overlay_menu2, null, false);
        android.util.Log.d(TAG, "expandMenu: inflated overlay_menu2");
        View btnRecordHeader = overlayMenuView.findViewById(R.id.btn_record_header);
        View btnEditMode = overlayMenuView.findViewById(R.id.btn_edit_mode);
        View btnMin = overlayMenuView.findViewById(R.id.btn_minimize);
        if (overlayMenuView.findViewById(R.id.menu_header) == null || btnRecordHeader == null || btnMin == null) {
            android.util.Log.e(TAG, "expandMenu: required views missing, fallback");
            collapseMenu();
            return;
        }
        // 包裹编辑按钮以实现流动外边框（旋转扫光环）
        if (btnEditMode != null) {
            ViewParent p = btnEditMode.getParent();
            if (p instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) p;
                int idx = parent.indexOfChild(btnEditMode);
                parent.removeView(btnEditMode);
                android.widget.FrameLayout wrap = new android.widget.FrameLayout(this);
                int ringSize = dp(36);
                ViewGroup.LayoutParams wlp = new ViewGroup.LayoutParams(ringSize, ringSize);
                wrap.setLayoutParams(wlp);
                // 旋转环
                android.widget.ImageView ring = new android.widget.ImageView(this);
                ring.setImageResource(R.drawable.anim_edit_outline_rotate);
                android.widget.FrameLayout.LayoutParams rlp = new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                rlp.gravity = Gravity.CENTER;
                wrap.addView(ring, rlp);
                // 原编辑按钮置于上层居中
                android.widget.FrameLayout.LayoutParams blp = new android.widget.FrameLayout.LayoutParams(dp(32), dp(32));
                blp.gravity = Gravity.CENTER;
                wrap.addView(btnEditMode, blp);
                // 初始隐藏外边框
                ring.setVisibility(View.GONE);
                editModeOutlineView = ring;
                parent.addView(wrap, idx);
            }
        }
        if (btnRecordHeader != null) btnRecordHeader.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handleStartRecord();
            }
        });
        if (btnEditMode != null) btnEditMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 先根据列表中已开启的开关，确保对应的回放按钮已创建
                showButtonsForCheckedSessionsInMenu();
                // 再切换编辑模式，使按钮可拖拽或退出拖拽
                toggleGlobalButtonsEditMode();
            }
        });
        btnMin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                collapseMenu();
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
        // 以图标当前位置为基点展开（完全对齐图标左上角）
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = lastIconX;
        lp.y = lastIconY;
        lastMenuX = lp.x;
        lastMenuY = lp.y;
        windowManager.addView(overlayMenuView, lp);
        android.util.Log.d(TAG, "expandMenu: addView x=" + lp.x + " y=" + lp.y);
        overlayMenuView.post(new Runnable() {
            @Override
            public void run() {
                android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                int w = overlayMenuView.getWidth();
                int h = overlayMenuView.getHeight();
                WindowManager.LayoutParams mlp = (WindowManager.LayoutParams) overlayMenuView.getLayoutParams();
                int newX = Math.max(0, Math.min(dm.widthPixels - w, mlp.x));
                int newY = Math.max(0, Math.min(dm.heightPixels - h, mlp.y));
                if (newX != mlp.x || newY != mlp.y) {
                    mlp.x = newX; mlp.y = newY;
                    windowManager.updateViewLayout(overlayMenuView, mlp);
                }
                lastMenuX = mlp.x; lastMenuY = mlp.y;
            }
        });

        // 菜单拖动：标题栏拖动
        final View header = overlayMenuView.findViewById(R.id.menu_header);
        if (header != null) {
            header.setOnTouchListener(new View.OnTouchListener() {
                int downRawX, downRawY, startX, startY;
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    WindowManager.LayoutParams mlp = (WindowManager.LayoutParams) overlayMenuView.getLayoutParams();
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            downRawX = (int) event.getRawX();
                            downRawY = (int) event.getRawY();
                            startX = mlp.x; startY = mlp.y;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            int dx = (int) event.getRawX() - downRawX;
                            int dy = (int) event.getRawY() - downRawY;
                            mlp.x = startX + dx;
                            mlp.y = startY + dy;
                            windowManager.updateViewLayout(overlayMenuView, mlp);
                            lastMenuX = mlp.x; lastMenuY = mlp.y;
                            return true;
                    }
                    return false;
                }
            });
        }

        // 填充记录列表 + 开关
        LinearLayout container = overlayMenuView.findViewById(R.id.container_session_list);
        if (container != null) {
            container.removeAllViews();
            sessionIdToRow.clear();
            java.util.List<RecordingSession> sessions = repository.loadSessions();
            android.util.Log.d(TAG, "expandMenu: sessions size=" + (sessions == null ? -1 : sessions.size()));
            LayoutInflater inflater = LayoutInflater.from(this);
            for (RecordingSession s : sessions) {
                // 读取可见性设置，默认 true
                boolean visible = true;
                try {
                    android.content.SharedPreferences sp = getSharedPreferences("session_style", MODE_PRIVATE);
                    visible = sp.getBoolean(String.valueOf(s.id) + "_visible", true);
                } catch (Throwable ignored) {}
                if (!visible) continue;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                android.widget.TextView tv = new android.widget.TextView(this);
                String title = (s.title == null || s.title.trim().isEmpty()) ? ("记录 " + (s.points == null ? 0 : s.points.size()) + " 个点位") : s.title.trim();
                tv.setText(title);
                tv.setPadding(dp(4), dp(6), dp(8), dp(6));
                LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tv.setLayoutParams(tvLp);
                android.widget.Switch sw = new android.widget.Switch(this);
                sw.setChecked(sessionIdToGlobalButton.containsKey(s.id));
                // 绑定会话到开关，便于稍后批量创建回放按钮
                sw.setTag(s);
                sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                        if (isChecked) {
                            showGlobalButtonForSession(s);
                        } else {
                            removeGlobalButtonForSession(s.id);
                        }
                    }
                });
                row.addView(tv);
                row.addView(sw);
                container.addView(row);
                sessionIdToRow.put(s.id, row);
            }
            android.util.Log.d(TAG, "expandMenu: container children=" + container.getChildCount());
        }
        debugDumpViewTree(overlayMenuView, 0);

        // 注册点击动画广播（如果尚未注册）
        if (tapAnimReceiver == null) {
            tapAnimReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    if ("com.xy.autoclick.SHOW_TAP_ANIM".equals(intent.getAction())) {
                        int x = intent.getIntExtra("x", -1);
                        int y = intent.getIntExtra("y", -1);
                        if (x >= 0 && y >= 0) showTapRipple(x, y);
                    }
                }
            };
            registerReceiver(tapAnimReceiver, new android.content.IntentFilter("com.xy.autoclick.SHOW_TAP_ANIM"), android.content.Context.RECEIVER_NOT_EXPORTED);
        }

        // 注册回放状态广播，禁用/启用回放按钮
        if (playbackStateReceiver == null) {
            playbackStateReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    String act = intent.getAction();
                    android.util.Log.d(TAG, "playbackStateReceiver onReceive act=" + act);
                    if ("com.xy.autoclick.PLAYBACK_STARTED".equals(act)) {
                        isPlaybackRunning = true;
                        updateGlobalButtonsEnabled(false);
                    } else if ("com.xy.autoclick.PLAYBACK_FINISHED".equals(act)) {
                        isPlaybackRunning = false;
                        updateGlobalButtonsEnabled(true);
                        if (pendingSessionId > 0) {
                            long sid = pendingSessionId;
                            pendingSessionId = -1L;
                            android.util.Log.d(TAG, "auto play pending session sid=" + sid);
                            // 查找会话并触发
                            java.util.List<RecordingSession> sessions = repository.loadSessions();
                            for (RecordingSession s : sessions) {
                                if (s.id == sid) { playSession(s); break; }
                            }
                        }
                    } else if ("com.xy.autoclick.SESSION_STYLE_UPDATED".equals(act)) {
                        long sid = intent.getLongExtra("sessionId", -1L);
                        if (sid > 0) {
                            // 重新应用样式到该会话的全局按钮
                            View container = sessionIdToGlobalButton.get(sid);
                            if (container instanceof android.widget.FrameLayout) {
                                applyButtonStyle((android.widget.FrameLayout) container, sid);
                            }
                        }
                    } else if ("com.xy.autoclick.SESSIONS_UPDATED".equals(act)) {
                        // 标题有更新时，同步全局按钮文字
                        java.util.List<RecordingSession> sessions = repository.loadSessions();
                        for (RecordingSession s : sessions) {
                            View container = sessionIdToGlobalButton.get(s.id);
                            if (container instanceof android.widget.FrameLayout) {
                                android.widget.TextView btn = null;
                                for (int i = 0; i < ((android.widget.FrameLayout) container).getChildCount(); i++) {
                                    View child = ((android.widget.FrameLayout) container).getChildAt(i);
                                    if (child instanceof android.widget.TextView) { btn = (android.widget.TextView) child; break; }
                                }
                                if (btn != null) {
                                    String title = (s.title == null || s.title.trim().isEmpty()) ? ("记录" + s.id) : s.title.trim();
                                    btn.setText(title);
                                }
                            }
                        }
                    } else if ("com.xy.autoclick.SESSION_VISIBILITY_UPDATED".equals(act)) {
                        long sid = intent.getLongExtra("sessionId", -1L);
                        boolean visible = intent.getBooleanExtra("visible", true);
                        android.util.Log.d(TAG, "SESSION_VISIBILITY_UPDATED sid=" + sid + ", visible=" + visible + ", menuOpen=" + (overlayMenuView != null));
                        if (sid > 0 && overlayMenuView != null) {
                            if (visible) {
                                if (!sessionIdToRow.containsKey(sid)) {
                                    java.util.List<RecordingSession> sessions = repository.loadSessions();
                                    for (RecordingSession s : sessions) {
                                        if (s.id == sid) { addSessionRowToMenu(s); break; }
                                    }
                                }
                            } else {
                                removeSessionRowFromMenu(sid);
                                removeGlobalButtonForSession(sid);
                            }
                        }
                    }
                }
            };
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction("com.xy.autoclick.PLAYBACK_STARTED");
            f.addAction("com.xy.autoclick.PLAYBACK_FINISHED");
            f.addAction("com.xy.autoclick.SESSION_STYLE_UPDATED");
            f.addAction("com.xy.autoclick.SESSIONS_UPDATED");
            f.addAction("com.xy.autoclick.SESSION_VISIBILITY_UPDATED");
            registerReceiver(playbackStateReceiver, f, android.content.Context.RECEIVER_NOT_EXPORTED);
        }
    }

    // 在屏幕坐标 (x,y) 位置绘制一次涟漪动画
    private void showTapRipple(int x, int y) {
        try {
            final View ripple;
            if (reusableTapRipple == null) {
                reusableTapRipple = new View(this);
                reusableTapRipple.setBackgroundResource(R.drawable.anim_tap_ripple);
            }
            ripple = reusableTapRipple;
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) ripple.getLayoutParams();
            if (lp == null) {
                lp = new WindowManager.LayoutParams(
                        dp(64), dp(64),
                        type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT
                );
                lp.gravity = Gravity.TOP | Gravity.START;
                windowManager.addView(ripple, lp);
            }
            lp.x = x - dp(32);
            lp.y = y - dp(32);
            windowManager.updateViewLayout(ripple, lp);
            android.graphics.drawable.Drawable d = ripple.getBackground();
            if (d instanceof android.graphics.drawable.Animatable) {
                // 重启动画，确保每次点击都有可见效果
                try { ((android.graphics.drawable.Animatable) d).stop(); } catch (Throwable ignored) {}
                ((android.graphics.drawable.Animatable) d).start();
            }
        } catch (Throwable ignored) {}
    }

    // 根据列表中已勾选的会话开关，创建对应的全局回放按钮
    private void showButtonsForCheckedSessionsInMenu() {
        if (overlayMenuView == null) return;
        LinearLayout container = overlayMenuView.findViewById(R.id.container_session_list);
        if (container == null) return;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child instanceof ViewGroup) {
                ViewGroup row = (ViewGroup) child;
                for (int j = 0; j < row.getChildCount(); j++) {
                    View inner = row.getChildAt(j);
                    if (inner instanceof android.widget.Switch) {
                        android.widget.Switch sw = (android.widget.Switch) inner;
                        Object tag = sw.getTag();
                        if (sw.isChecked() && tag instanceof RecordingSession) {
                            RecordingSession s = (RecordingSession) tag;
                            showGlobalButtonForSession(s);
                        }
                    }
                }
            }
        }
    }

    private void addSessionRowToMenu(RecordingSession s) {
        if (overlayMenuView == null) return;
        LinearLayout container = overlayMenuView.findViewById(R.id.container_session_list);
        if (container == null) return;
        // 避免重复
        if (sessionIdToRow.containsKey(s.id)) return;
        boolean visible = true;
        try {
            android.content.SharedPreferences sp = getSharedPreferences("session_style", MODE_PRIVATE);
            visible = sp.getBoolean(String.valueOf(s.id) + "_visible", true);
        } catch (Throwable ignored) {}
        if (!visible) return;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        android.widget.TextView tv = new android.widget.TextView(this);
        String title = (s.title == null || s.title.trim().isEmpty()) ? ("记录 " + (s.points == null ? 0 : s.points.size()) + " 个点位") : s.title.trim();
        tv.setText(title);
        tv.setPadding(dp(4), dp(6), dp(8), dp(6));
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tv.setLayoutParams(tvLp);
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(sessionIdToGlobalButton.containsKey(s.id));
        sw.setTag(s);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    showGlobalButtonForSession(s);
                } else {
                    removeGlobalButtonForSession(s.id);
                }
            }
        });
        row.addView(tv);
        row.addView(sw);
        container.addView(row);
        sessionIdToRow.put(s.id, row);
    }

    private void removeSessionRowFromMenu(long sessionId) {
        if (overlayMenuView == null) return;
        LinearLayout container = overlayMenuView.findViewById(R.id.container_session_list);
        if (container == null) return;
        View row = sessionIdToRow.remove(sessionId);
        if (row != null) {
            container.removeView(row);
            return;
        }
        // 兜底：遍历查找
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) child;
                for (int j = 0; j < vg.getChildCount(); j++) {
                    View inner = vg.getChildAt(j);
                    if (inner instanceof android.widget.Switch) {
                        Object tag = inner.getTag();
                        if (tag instanceof RecordingSession && ((RecordingSession) tag).id == sessionId) {
                            container.removeView(child);
                            return;
                        }
                    }
                }
            }
        }
    }

    private void debugDumpViewTree(View v, int depth) {
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < depth; i++) sb.append(' ');
            sb.append(v.getClass().getSimpleName())
              .append(" w=").append(v.getWidth())
              .append(" h=").append(v.getHeight());
            android.util.Log.d(TAG, sb.toString());
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    debugDumpViewTree(vg.getChildAt(i), depth + 2);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void showGlobalButtonForSession(RecordingSession session) {
        if (sessionIdToGlobalButton.containsKey(session.id)) return;
        android.widget.FrameLayout container = new android.widget.FrameLayout(this);
        android.widget.TextView btn = new android.widget.TextView(this);
        btn.setText(session.title == null ? ("记录" + session.id) : session.title);
        btn.setTextColor(android.graphics.Color.parseColor("#102A56"));
        btn.setPadding(dp(12), dp(8), dp(12), dp(8));
        // 避免与样式应用的描边重复，这里不设置默认描边背景
        btn.setBackground(null);
        android.widget.FrameLayout.LayoutParams blp2 = new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp2.gravity = Gravity.CENTER;
        container.addView(btn, blp2);

        // 不再添加旋转进度条，避免点击后出现转圈动画
        // 点击播放；长按切换“仅桌面执行”开关
        container.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                android.util.Log.d(TAG, "GlobalButton clicked id=" + session.id + ", isPlaybackRunning=" + isPlaybackRunning);
                if (isPlaybackRunning) {
                    pendingSessionId = session.id;
                    android.util.Log.d(TAG, "Queue pending session id=" + pendingSessionId);
                    return;
                }
                playSession(session);
            }
        });
        container.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                session.homeOnly = !session.homeOnly;
                repository.updateSessionHomeOnly(session.id, session.homeOnly);
                Toast.makeText(OverlayService.this, session.homeOnly ? "已设为仅在桌面执行" : "已设为任意界面执行", Toast.LENGTH_SHORT).show();
                android.util.Log.d(TAG, "Toggle homeOnly id=" + session.id + " => " + session.homeOnly);
                return true;
            }
        });
        // 初始使能状态跟随播放状态
        btn.setEnabled(!isPlaybackRunning);
        btn.setAlpha(isPlaybackRunning ? 0.6f : 1f);
        if (isGlobalButtonsEditMode) {
            container.setOnTouchListener(new View.OnTouchListener() {
                int downRawX, downRawY, startX, startY;
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    WindowManager.LayoutParams lp = sessionIdToLp.get(session.id);
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            downRawX = (int) event.getRawX();
                            downRawY = (int) event.getRawY();
                            startX = lp.x; startY = lp.y;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            int dx = (int) event.getRawX() - downRawX;
                            int dy = (int) event.getRawY() - downRawY;
                            lp.x = startX + dx; lp.y = startY + dy;
                            windowManager.updateViewLayout(container, lp);
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            saveGlobalButtonPosition(session.id, lp.x, lp.y);
                            return true;
                    }
                    return false;
                }
            });
        } else {
            container.setOnTouchListener(null);
        }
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
        int[] pos = loadGlobalButtonPosition(session.id);
        if (pos[0] != Integer.MIN_VALUE && pos[1] != Integer.MIN_VALUE) {
            lp.x = pos[0]; lp.y = pos[1];
        } else {
            lp.x = lastIconX + dp(80);
            lp.y = lastIconY + dp(80);
        }
        android.util.Log.d(TAG, "showGlobalButtonForSession id=" + session.id + ", x=" + lp.x + ", y=" + lp.y);
        windowManager.addView(container, lp);
        applyButtonStyle(container, session.id);
        container.setEnabled(!isPlaybackRunning);
        container.setAlpha(isPlaybackRunning ? 0.6f : 1f);
        sessionIdToGlobalButton.put(session.id, container);
        sessionIdToLp.put(session.id, lp);
    }

    private void applyButtonStyle(android.widget.FrameLayout container, long sessionId) {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("session_style", MODE_PRIVATE);
            String key = String.valueOf(sessionId);
            float alpha = sp.getFloat(key + "_alpha", 1f);
            float size = sp.getFloat(key + "_size", 1f);
            int shape = sp.getInt(key + "_shape", 0);
            String stroke = sp.getString(key + "_stroke", "#2E7DFF");
            float textSp = sp.getFloat(key + "_textsp", 14f);
            String textColor = sp.getString(key + "_textcolor", "#102A56");
            float strokeW = sp.getFloat(key + "_strokew", 2f);
            String customIcon = sp.getString(key + "_custom_icon", "");
            // 找到按钮文本视图
            android.widget.TextView btn = null;
            for (int i = 0; i < container.getChildCount(); i++) {
                if (container.getChildAt(i) instanceof android.widget.TextView) {
                    btn = (android.widget.TextView) container.getChildAt(i);
                    break;
                }
            }
            if (btn != null) {
                btn.setAlpha(alpha);
                btn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, textSp);
                btn.setSingleLine(true);
                btn.setEllipsize(android.text.TextUtils.TruncateAt.END);
                btn.setGravity(Gravity.CENTER);
                try { btn.setTextColor(android.graphics.Color.parseColor(textColor)); } catch (Throwable ignored) {}

                int baseSquare = (int) (dp(48) * size);
                int basePillHeight = (int) (dp(36) * size);
                int padH = (int) (dp(8) * size);
                int padV = (int) (dp(6) * size);

                int strokeColor;
                try { strokeColor = android.graphics.Color.parseColor(stroke); } catch (Throwable t) { strokeColor = android.graphics.Color.parseColor("#2E7DFF"); }
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                int fillColor = android.graphics.Color.TRANSPARENT;
                bg.setColor(fillColor);
            int strokePx = (int) (strokeW * getResources().getDisplayMetrics().density + 0.5f);
            if (shape == 3) {
                // 自定义形状：去掉外边框
                strokePx = 0;
            }
                // 透明度同时作用于描边
                int alpha255 = (int) Math.round(255 * Math.max(0f, Math.min(1f, alpha)));
                int strokeColorWithAlpha = (strokeColor & 0x00FFFFFF) | (alpha255 << 24);
                bg.setStroke(Math.max(0, strokePx), strokeColorWithAlpha);

                // 调整窗口大小，保证正圆/正方
                WindowManager.LayoutParams wlp = sessionIdToLp.get(sessionId);
                if (wlp == null) wlp = (WindowManager.LayoutParams) container.getLayoutParams();

                if (shape == 0) {
                    // 圆形：容器为正方，圆角为一半
                    bg.setCornerRadius(baseSquare / 2f);
                    container.setBackground(bg);
                    android.widget.FrameLayout.LayoutParams blp = new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT);
                    blp.gravity = Gravity.CENTER;
                    btn.setLayoutParams(blp);
                    btn.setPadding(padH, padV, padH, padV);
                    // 自定义图标（圆形）
                    if (shape == 3 && customIcon != null && !customIcon.isEmpty()) {
                        try {
                            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(customIcon);
                            bmp = cropTransparentSafe(bmp, dp(2));
                            if (bmp != null) {
                                int max = baseSquare - padV * 2;
                                int target = Math.min(max, (int) (baseSquare * 1.0f));
                                int bw = bmp.getWidth();
                                int bh = bmp.getHeight();
                                if (bw > 0 && bh > 0) {
                                    float scale = Math.min((float) target / bw, (float) target / bh); // 允许放大到 90% 尺寸
                                    int dw = Math.max(1, Math.round(bw * scale));
                                    int dh = Math.max(1, Math.round(bh * scale));
                                    android.graphics.Bitmap scaled = (bw == dw && bh == dh) ? bmp : android.graphics.Bitmap.createScaledBitmap(bmp, dw, dh, true);
                                    android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(), scaled);
                                    d.setBounds(0, 0, dw, dh);
                                    btn.setCompoundDrawables(null, d, null, null);
                                    btn.setText("");
                                }
                            }
                        } catch (Throwable ignored) {}
                    } else {
                        // 恢复默认文字
                        if (btn.getText() == null || btn.getText().length() == 0) {
                            btn.setText("记录" + sessionId);
                        }
                        btn.setCompoundDrawables(null, null, null, null);
                    }
                    if (wlp != null) {
                        wlp.width = baseSquare;
                        wlp.height = baseSquare;
                        windowManager.updateViewLayout(container, wlp);
                        sessionIdToLp.put(sessionId, wlp);
                    }
                } else if (shape == 1) {
                    // 方形：容器为正方，圆角为0
                    bg.setCornerRadius(0f);
                    container.setBackground(bg);
                    android.widget.FrameLayout.LayoutParams blp = new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT);
                    blp.gravity = Gravity.CENTER;
                    btn.setLayoutParams(blp);
                    btn.setPadding(padH, padV, padH, padV);
                    // 自定义图标（方形）
                    if (shape == 3 && customIcon != null && !customIcon.isEmpty()) {
                        try {
                            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(customIcon);
                            bmp = cropTransparentSafe(bmp, dp(2));
                            if (bmp != null) {
                                int max = baseSquare - padV * 2;
                                int target = Math.min(max, (int) (baseSquare * 1.0f));
                                int bw = bmp.getWidth();
                                int bh = bmp.getHeight();
                                if (bw > 0 && bh > 0) {
                                    float scale = Math.min((float) target / bw, (float) target / bh);
                                    int dw = Math.max(1, Math.round(bw * scale));
                                    int dh = Math.max(1, Math.round(bh * scale));
                                    android.graphics.Bitmap scaled = (bw == dw && bh == dh) ? bmp : android.graphics.Bitmap.createScaledBitmap(bmp, dw, dh, true);
                                    android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(), scaled);
                                    d.setBounds(0, 0, dw, dh);
                                    btn.setCompoundDrawables(null, d, null, null);
                                    btn.setText("");
                                }
                            }
                        } catch (Throwable ignored) {}
                    } else {
                        btn.setCompoundDrawables(null, null, null, null);
                    }
                    if (wlp != null) {
                        wlp.width = baseSquare;
                        wlp.height = baseSquare;
                        windowManager.updateViewLayout(container, wlp);
                        sessionIdToLp.put(sessionId, wlp);
                    }
                } else {
                    // 胶囊：固定高度，自适应宽度
                    float radius = basePillHeight / 2f;
                    bg.setCornerRadius(radius);
                    container.setBackground(bg);
                    android.widget.FrameLayout.LayoutParams blp = new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, basePillHeight);
                    blp.gravity = Gravity.CENTER;
                    btn.setLayoutParams(blp);
                    btn.setPadding(padH * 2, padV, padH * 2, padV);
                    // 自定义图标（胶囊）：使用复合图标置于文字左侧，并限制最大高度避免横向占满
                    if (shape == 3 && customIcon != null && !customIcon.isEmpty()) {
                        try {
                            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(customIcon);
                            bmp = cropTransparentSafe(bmp, dp(2));
                            if (bmp != null) {
                                int maxH = basePillHeight - padV * 2;
                                int targetH = Math.min(maxH, (int) (basePillHeight * 1.0f));
                                int bw = bmp.getWidth();
                                int bh = bmp.getHeight();
                                if (bw > 0 && bh > 0) {
                                    float scale = (float) targetH / (float) bh; // 允许放大到 90% 高度
                                    int dw = Math.max(1, Math.round(bw * scale));
                                    int dh = Math.max(1, Math.round(bh * scale));
                                    android.graphics.Bitmap scaled = (bw == dw && bh == dh) ? bmp : android.graphics.Bitmap.createScaledBitmap(bmp, dw, dh, true);
                                    android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(), scaled);
                                    d.setBounds(0, 0, dw, dh);
                                    btn.setCompoundDrawables(d, null, null, null);
                                    btn.setCompoundDrawablePadding(dp(6));
                                    // 自定义图标时隐藏标题文字
                                    btn.setText("");
                                }
                            }
                        } catch (Throwable ignored) {}
                    } else {
                        // 非自定义形状，清除复合图标
                        btn.setCompoundDrawables(null, null, null, null);
                    }
                    if (wlp != null) {
                        wlp.width = WindowManager.LayoutParams.WRAP_CONTENT;
                        wlp.height = basePillHeight;
                        windowManager.updateViewLayout(container, wlp);
                        sessionIdToLp.put(sessionId, wlp);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private android.graphics.Bitmap cropTransparentSafe(android.graphics.Bitmap src, int paddingPx) {
        try {
            if (src == null) return null;
            final int w = src.getWidth();
            final int h = src.getHeight();
            if (w <= 0 || h <= 0) return src;
            int[] pixels = new int[w * h];
            src.getPixels(pixels, 0, w, 0, 0, w, h);
            int top = h, left = w, right = -1, bottom = -1;
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    int a = (pixels[row + x] >>> 24) & 0xFF;
                    if (a > 5) {
                        if (x < left) left = x;
                        if (x > right) right = x;
                        if (y < top) top = y;
                        if (y > bottom) bottom = y;
                    }
                }
            }
            if (right < left || bottom < top) return src;
            left = Math.max(0, left - paddingPx);
            top = Math.max(0, top - paddingPx);
            right = Math.min(w - 1, right + paddingPx);
            bottom = Math.min(h - 1, bottom + paddingPx);
            int cw = Math.max(1, right - left + 1);
            int ch = Math.max(1, bottom - top + 1);
            return android.graphics.Bitmap.createBitmap(src, left, top, cw, ch);
        } catch (Throwable t) {
            return src;
        }
    }

    private void updateGlobalButtonsEnabled(boolean enabled) {
        for (java.util.Map.Entry<Long, View> e : sessionIdToGlobalButton.entrySet()) {
            View container = e.getValue();
            if (container != null) {
                container.setEnabled(enabled);
                container.setAlpha(enabled ? 1f : 0.6f);
            }
        }
    }

    private void removeGlobalButtonForSession(long sessionId) {
        View v = sessionIdToGlobalButton.remove(sessionId);
        WindowManager.LayoutParams lp = sessionIdToLp.remove(sessionId);
        if (v != null && windowManager != null) {
            windowManager.removeView(v);
        }
    }

    private void toggleGlobalButtonsEditMode() {
        isGlobalButtonsEditMode = !isGlobalButtonsEditMode;
        for (java.util.Map.Entry<Long, View> e : sessionIdToGlobalButton.entrySet()) {
            View btn = e.getValue();
            if (isGlobalButtonsEditMode) {
                btn.setOnTouchListener(new View.OnTouchListener() {
                    int downRawX, downRawY, startX, startY;
                    @Override
                    public boolean onTouch(View v, MotionEvent event) {
                        WindowManager.LayoutParams lp = sessionIdToLp.get(e.getKey());
                        switch (event.getAction()) {
                            case MotionEvent.ACTION_DOWN:
                                downRawX = (int) event.getRawX();
                                downRawY = (int) event.getRawY();
                                startX = lp.x; startY = lp.y;
                                return true;
                            case MotionEvent.ACTION_MOVE:
                                int dx = (int) event.getRawX() - downRawX;
                                int dy = (int) event.getRawY() - downRawY;
                                lp.x = startX + dx; lp.y = startY + dy;
                                windowManager.updateViewLayout(v, lp);
                                return true;
                            case MotionEvent.ACTION_UP:
                            case MotionEvent.ACTION_CANCEL:
                                saveGlobalButtonPosition(e.getKey(), lp.x, lp.y);
                                return true;
                        }
                        return false;
                    }
                });
            } else {
                btn.setOnTouchListener(null);
            }
        }
        // 同步编辑按钮外边框动画可见性
        updateEditOutline();
    }

    private void updateEditOutline() {
        if (editModeOutlineView == null) return;
        if (isGlobalButtonsEditMode) {
            editModeOutlineView.setVisibility(View.VISIBLE);
            android.graphics.drawable.Drawable d = editModeOutlineView.getDrawable();
            if (d instanceof android.graphics.drawable.Animatable) {
                ((android.graphics.drawable.Animatable) d).start();
            }
        } else {
            android.graphics.drawable.Drawable d = editModeOutlineView.getDrawable();
            if (d instanceof android.graphics.drawable.Animatable) {
                ((android.graphics.drawable.Animatable) d).stop();
            }
            editModeOutlineView.setVisibility(View.GONE);
        }
    }

    private void saveGlobalButtonPosition(long id, int x, int y) {
        overlayPrefs.edit().putInt("gb_x_" + id, x).putInt("gb_y_" + id, y).apply();
    }

    private int[] loadGlobalButtonPosition(long id) {
        int x = overlayPrefs.getInt("gb_x_" + id, Integer.MIN_VALUE);
        int y = overlayPrefs.getInt("gb_y_" + id, Integer.MIN_VALUE);
        return new int[]{x, y};
    }

    private void playSession(RecordingSession s) {
        if (s == null || s.points == null || s.points.isEmpty()) return;
        android.util.Log.d(TAG, "playSession id=" + s.id + ", points=" + s.points.size());
        android.content.Intent i = new android.content.Intent(OverlayService.this, AutoClickService.class);
        i.setAction("ACTION_PLAY_SESSION");
        i.putExtra("sessionId", s.id);
        try {
            // AccessibilityService 不需要（也不应该）以前台服务方式启动
            startService(i);
        } catch (Throwable ignored) {}
    }

    private void collapseMenu() {
        if (overlayMenuView != null && windowManager != null) {
            // 先记录菜单当前位置，并据此计算图标位置，实现绑定
            WindowManager.LayoutParams mlp = (WindowManager.LayoutParams) overlayMenuView.getLayoutParams();
            lastMenuX = mlp.x; lastMenuY = mlp.y;
            // 图标位置直接同步为菜单位置，实现严格绑定
            lastIconX = lastMenuX;
            lastIconY = lastMenuY;
            windowManager.removeView(overlayMenuView);
            overlayMenuView = null;
        }
        if (overlayIconView == null) {
            showFloatingIcon();
        }
    }

    private int dp(int dp) {
        float density = getResources().getDisplayMetrics().density;
        return (int) (dp * density + 0.5f);
    }

    private int getStatusBarHeightSafe() {
        int result = 0;
        try {
            int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (resId > 0) result = getResources().getDimensionPixelSize(resId);
        } catch (Throwable ignored) {}
        return result;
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
            java.util.ArrayList<PointRecord> copy = new java.util.ArrayList<>(tempRecords);
            long newId = repository.saveSessionReturnId(copy);
            android.util.Log.d(TAG, "handleStopRecord saved session id=" + newId + ", points=" + copy.size());
            // 是否在记录后弹出命名对话框
            boolean showName = true;
            try {
                android.content.SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
                showName = p.getBoolean("name_after_record_enabled", true);
            } catch (Throwable ignored) {}
            if (showName) {
                // 在悬浮层弹出命名对话框，可在任意界面显示
                showNamePrompt(newId);
            }
            tempRecords.clear();
            Toast.makeText(this, R.string.recorded_points_title, Toast.LENGTH_SHORT).show();
            // 通知界面刷新记录列表
            android.util.Log.d(TAG, "handleStopRecord broadcast SESSIONS_UPDATED");
            Intent updated = new Intent("com.xy.autoclick.SESSIONS_UPDATED");
            updated.setPackage(getPackageName());
            sendBroadcast(updated);
        }
        detachTouchLayer();
        lastPointTimestampMs = -1L;
        detachFinishButton();
        detachSaveEditButton();
    }

    // 显示记录命名浮层（复用重命名样式）
    private void showNamePrompt(final long sessionId) {
        try {
            // 若缺少悬浮窗权限，则直接回退到 Activity 里弹系统对话框
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                try {
                    boolean canOverlay = android.provider.Settings.canDrawOverlays(this);
                    android.util.Log.d(TAG, "showNamePrompt canDrawOverlays=" + canOverlay + ", sessionId=" + sessionId);
                    if (!canOverlay) {
                        android.util.Log.w(TAG, "showNamePrompt fallback: no overlay permission -> broadcast REQUEST_RENAME");
                        android.content.Intent req = new android.content.Intent("com.xy.autoclick.REQUEST_RENAME");
                        req.setPackage(getPackageName());
                        req.putExtra("sessionId", sessionId);
                        sendBroadcast(req);
                        return;
                    }
                } catch (Throwable ignored) {}
            }
            // 使用应用主题 + MaterialAlertDialog 覆盖，外观与主界面重命名对话框一致
            final android.content.Context themedCtx = new android.view.ContextThemeWrapper(this, R.style.Theme_AutoClick);
            final android.content.Context dialogCtx = new android.view.ContextThemeWrapper(themedCtx, com.google.android.material.R.style.ThemeOverlay_Material3_MaterialAlertDialog);
            final android.view.LayoutInflater inflater = android.view.LayoutInflater.from(dialogCtx);
            final android.view.View content = inflater.inflate(R.layout.dialog_name_overlay, null, false);
            android.widget.TextView tvTitle = content.findViewById(R.id.tv_title);
            com.google.android.material.textfield.TextInputEditText etName = content.findViewById(R.id.et_name);
            android.widget.TextView tvHint = content.findViewById(R.id.tv_hint);
            if (tvTitle != null) tvTitle.setText("请命名");
            if (tvHint != null) tvHint.setText("用于区分记录，便于查找");

            // 容器
            android.widget.LinearLayout container = new android.widget.LinearLayout(dialogCtx);
            container.setOrientation(android.widget.LinearLayout.VERTICAL);
            // 外层容器不再设置背景与额外内边距，避免出现双层边框
            container.setClickable(true);
            container.setFocusable(true);
            container.setFocusableInTouchMode(true);
            // 与 MaterialAlertDialog 一致：不强制容器宽度；为内容设置最小宽度 320dp
            try { content.setMinimumWidth(dp(320)); } catch (Throwable ignored) {}
            container.addView(content, new android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ));
            final android.view.View actions = content.findViewById(R.id.actions);
            final com.google.android.material.button.MaterialButton btnCancel = content.findViewById(R.id.btn_cancel);
            final com.google.android.material.button.MaterialButton btnOk = content.findViewById(R.id.btn_ok);

            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            android.util.Log.d(TAG, "showNamePrompt window type=" + type);
            final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    // 可输入可聚焦（不设置 NOT_FOCUSABLE/NOT_TOUCH_MODAL），更易唤醒输入法
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );
            lp.gravity = Gravity.CENTER;
            lp.softInputMode = android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;
            lp.dimAmount = 0.25f;
            lp.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;

            try {
                android.util.Log.d(TAG, "showNamePrompt addView start");
                windowManager.addView(container, lp);
                android.util.Log.d(TAG, "showNamePrompt addView success");
            } catch (Throwable addErr) {
                // 回退：无法添加悬浮窗时，通知主界面弹系统对话框
                android.util.Log.e(TAG, "showNamePrompt addView failed, fallback to REQUEST_RENAME", addErr);
                try {
                    android.content.Intent req = new android.content.Intent("com.xy.autoclick.REQUEST_RENAME");
                    req.setPackage(getPackageName());
                    req.putExtra("sessionId", sessionId);
                    sendBroadcast(req);
                } catch (Throwable ignored2) {}
                return;
            }

            if (etName != null) {
                etName.setFocusable(true);
                etName.setFocusableInTouchMode(true);
                etName.post(new Runnable() {
                    @Override
                    public void run() {
                        android.util.Log.d(TAG, "showNamePrompt request focus and show IME");
                        etName.requestFocus();
                        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showSoftInput(etName, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                    }
                });
                // 兜底：部分 ROM 上需要延时强制显示
                etName.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                            if (imm != null) imm.toggleSoftInput(android.view.inputmethod.InputMethodManager.SHOW_FORCED, 0);
                        } catch (Throwable ignored) {}
                    }
                }, 200);
            }

            View.OnClickListener doDismiss = new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        android.util.Log.d(TAG, "showNamePrompt dismiss clicked");
                        windowManager.removeView(container);
                    } catch (Throwable ignored) {}
                }
            };
            btnCancel.setOnClickListener(doDismiss);
            btnOk.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        String t = (etName == null || etName.getText() == null) ? "" : etName.getText().toString().trim();
                        android.util.Log.d(TAG, "showNamePrompt save clicked, title='" + t + "'");
                        if (!t.isEmpty()) {
                            repository.updateSessionTitle(sessionId, t);
                            Intent updated = new Intent("com.xy.autoclick.SESSIONS_UPDATED");
                            updated.setPackage(getPackageName());
                            sendBroadcast(updated);
                        }
                    } catch (Throwable ignored) {}
                    try { windowManager.removeView(container); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {
            // 兜底回退：出现异常时广播到 Activity 弹出对话框
            android.util.Log.e(TAG, "showNamePrompt exception, fallback to REQUEST_RENAME", ignored);
            try {
                android.content.Intent req = new android.content.Intent("com.xy.autoclick.REQUEST_RENAME");
                req.setPackage(getPackageName());
                req.putExtra("sessionId", sessionId);
                sendBroadcast(req);
            } catch (Throwable ignored3) {}
        }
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


