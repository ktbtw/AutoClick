package com.xy.autoclick;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xy.autoclick.service.OverlayService;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.chip.Chip;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.xy.autoclick.data.PointRepository;
import com.xy.autoclick.model.PointRecord;
import com.xy.autoclick.ui.PointAdapter;
import com.xy.autoclick.ui.SessionAdapter;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_OVERLAY = 1001;

    private TextView recordSummaryView;
    private TextView selectedInfoView;
    private RecyclerView recyclerView;
    private RecyclerView rvSessions;
    private PointAdapter adapter;
    private SessionAdapter sessionAdapter;
    private PointRepository repository;
    private com.xy.autoclick.model.RecordingSession selectedSession;
    private int selectedPointIndex = -1;
    private Chip chipAccessibility;
    private Chip chipOverlay;
    private ExtendedFloatingActionButton fabStart; // deprecated in layout; kept if referenced elsewhere
    private android.content.BroadcastReceiver sessionsUpdatedReceiver;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        recordSummaryView = findViewById(R.id.tv_record_summary);
        selectedInfoView = findViewById(R.id.tv_selected_info);
        recyclerView = findViewById(R.id.rv_points);
        rvSessions = findViewById(R.id.rv_sessions);
        chipAccessibility = findViewById(R.id.chip_accessibility_status);
        chipOverlay = findViewById(R.id.chip_overlay_status);
        // fabStart removed from layout
        repository = new PointRepository(this);
        adapter = new PointAdapter();
        recyclerView.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        recyclerView.setAdapter(adapter);
        // 监听选中点位变更并联动信息面板
        adapter.setOnPointSelectedListener(new PointAdapter.OnPointSelectedListener() {
            @Override
            public void onSelected(int index) {
                selectedPointIndex = index;
                repository.saveSelectedPointIndex(selectedPointIndex);
                updateSelectedInfo(index, selectedSession == null ? null : selectedSession.points);
            }
        });
        sessionAdapter = new SessionAdapter();
        rvSessions.setLayoutManager(new LinearLayoutManager(this));
        rvSessions.setAdapter(sessionAdapter);
        sessionAdapter.setOnSessionClickListener(new SessionAdapter.OnSessionClickListener() {
            @Override
            public void onClick(com.xy.autoclick.model.RecordingSession s) {
                // 高亮选中的记录项并持久化
                int pos = ((LinearLayoutManager) rvSessions.getLayoutManager()).findFirstVisibleItemPosition();
                // 这里不可靠地拿位置，改为从 adapter 中查找
                int index = findSessionIndex(s);
                if (index >= 0) {
                    sessionAdapter.setSelected(index);
                }
                selectedSession = s;
                repository.saveSelectedSessionId(s.id);
                java.util.List<PointRecord> pts = (s.points == null) ? new java.util.ArrayList<PointRecord>() : new java.util.ArrayList<>(s.points);
                adapter.submitList(pts);
                selectedPointIndex = pts.isEmpty() ? -1 : 0;
                repository.saveSelectedPointIndex(selectedPointIndex);
                adapter.setSelected(selectedPointIndex == -1 ? RecyclerView.NO_POSITION : selectedPointIndex);
                updateSelectedInfo(selectedPointIndex == -1 ? 0 : selectedPointIndex, pts);
                if (s.points == null || s.points.isEmpty()) {
                    recordSummaryView.setText(R.string.no_points);
                } else {
                    recordSummaryView.setText(getString(R.string.record_summary, s.points.size()));
                }
            }
            @Override
            public void onEdit(com.xy.autoclick.model.RecordingSession s) {
                selectedSession = s;
                repository.saveSelectedSessionId(s.id);
                // 进入悬浮层编辑模式
                Intent svc = new Intent(MainActivity.this, OverlayService.class);
                svc.setAction("ACTION_EDIT_SESSION");
                svc.putExtra("sessionId", s.id);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(MainActivity.this, svc);
                } else {
                    startService(svc);
                }
            }
            @Override
            public void onDelete(com.xy.autoclick.model.RecordingSession s) {
                View deleteView = getLayoutInflater().inflate(R.layout.dialog_confirm_delete, null, false);
                android.widget.TextView tvDeleteTitle = deleteView.findViewById(R.id.tv_title);
                android.widget.TextView tvDeleteDesc = deleteView.findViewById(R.id.tv_desc);
                if (tvDeleteTitle != null) tvDeleteTitle.setText("删除记录");
                int count = (s.points == null) ? 0 : s.points.size();
                if (tvDeleteDesc != null) tvDeleteDesc.setText("将永久删除包含 " + count + " 个点位的记录，且不可撤销。");
                com.google.android.material.dialog.MaterialAlertDialogBuilder builderDelete = new com.google.android.material.dialog.MaterialAlertDialogBuilder(MainActivity.this)
                        .setView(deleteView)
                        .setBackground(androidx.core.content.ContextCompat.getDrawable(MainActivity.this, R.drawable.bg_dialog_surface))
                        .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                repository.deleteSession(s.id);
                                if (selectedSession != null && selectedSession.id == s.id) {
                                    selectedSession = null;
                                    repository.saveSelectedSessionId(-1L);
                                    repository.saveSelectedPointIndex(-1);
                                }
                                refreshPointsAndSessions();
                            }
                        })
                        .setNegativeButton("取消", null)
                        ;
                builderDelete.show();
            }
            @Override
            public void onRename(com.xy.autoclick.model.RecordingSession s) {
                View renameView = getLayoutInflater().inflate(R.layout.dialog_rename, null, false);
                final com.google.android.material.textfield.TextInputEditText input = renameView.findViewById(R.id.et_name);
                if (s.title != null && !s.title.trim().isEmpty()) {
                    input.setText(s.title.trim());
                    if (input.getText() != null) {
                        input.setSelection(input.getText().length());
                    }
                }
                com.google.android.material.dialog.MaterialAlertDialogBuilder builderRename = new com.google.android.material.dialog.MaterialAlertDialogBuilder(MainActivity.this)
                        .setView(renameView)
                        .setBackground(androidx.core.content.ContextCompat.getDrawable(MainActivity.this, R.drawable.bg_dialog_surface))
                        .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                String t = input.getText().toString().trim();
                                if (!t.isEmpty()) {
                                    repository.updateSessionTitle(s.id, t);
                                    refreshPointsAndSessions();
                                }
                            }
                        })
                        .setNegativeButton("取消", null)
                        ;
                builderRename.show();
            }
        });

        // 移除单独的开启权限按钮，统一使用底部开始/停止控制

        findViewById(R.id.btn_start).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 改为仅显示悬浮国标图标
                if (!Settings.canDrawOverlays(MainActivity.this)) {
                    requestOverlayPermission();
                    return;
                }
                if (!isAccessibilityServiceEnabled()) {
                    openAccessibilitySettings();
                    return;
                }
                Intent svc = new Intent(MainActivity.this, OverlayService.class);
                svc.setAction("ACTION_SHOW_FLOAT");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ContextCompat.startForegroundService(MainActivity.this, svc);
                } else {
                    startService(svc);
                }
            }
        });

        findViewById(R.id.btn_stop).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopRecord();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatuses();
        refreshPointsAndSessions();
        // 注册广播：记录完成后刷新列表
        if (sessionsUpdatedReceiver == null) {
            sessionsUpdatedReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    if ("com.xy.autoclick.SESSIONS_UPDATED".equals(intent.getAction())) {
                        refreshPointsAndSessions();
                    }
                }
            };
            registerReceiver(
                    sessionsUpdatedReceiver,
                    new android.content.IntentFilter("com.xy.autoclick.SESSIONS_UPDATED"),
                    android.content.Context.RECEIVER_NOT_EXPORTED
            );
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sessionsUpdatedReceiver != null) {
            unregisterReceiver(sessionsUpdatedReceiver);
            sessionsUpdatedReceiver = null;
        }
    }

    private void refreshPointsAndSessions() {
        java.util.List<com.xy.autoclick.model.RecordingSession> sessions = repository.loadSessions();
        sessionAdapter.submitList(sessions);
        long savedSessionId = repository.loadSelectedSessionId();
        if (savedSessionId != -1L) {
            for (com.xy.autoclick.model.RecordingSession s : sessions) {
                if (s.id == savedSessionId) {
                    selectedSession = s;
                    break;
                }
            }
        }
        if (selectedSession == null && !sessions.isEmpty()) {
            // 未选择则不显示点位
            adapter.submitList(new java.util.ArrayList<PointRecord>());
            adapter.setSelected(RecyclerView.NO_POSITION);
            selectedInfoView.setText(getString(R.string.no_record_selected));
            recordSummaryView.setText(getString(R.string.no_record_selected));
            return;
        }
        java.util.List<PointRecord> list = selectedSession == null ? new java.util.ArrayList<PointRecord>() : selectedSession.points;
        adapter.submitList(list);
        int savedIndex = repository.loadSelectedPointIndex();
        selectedPointIndex = (savedIndex >= 0 && savedIndex < (list == null ? 0 : list.size())) ? savedIndex : (list == null || list.isEmpty() ? -1 : 0);
        adapter.setSelected(selectedPointIndex == -1 ? RecyclerView.NO_POSITION : selectedPointIndex);
        if (selectedPointIndex == -1) {
            selectedInfoView.setText(getString(R.string.no_points));
        } else {
            updateSelectedInfo(selectedPointIndex, list);
        }
        recordSummaryView.setText(list == null || list.isEmpty() ? getString(R.string.no_points) : getString(R.string.record_summary, list.size()));
    }

    private int findSessionIndex(com.xy.autoclick.model.RecordingSession s) {
        java.util.List<com.xy.autoclick.model.RecordingSession> sessions = repository.loadSessions();
        for (int i = 0; i < sessions.size(); i++) {
            if (sessions.get(i).id == s.id) return i;
        }
        return -1;
    }

    private void updateSelectedInfo(int index, java.util.List<PointRecord> list) {
        if (list == null || list.isEmpty() || index < 0 || index >= list.size()) {
            selectedInfoView.setText("");
            return;
        }
        PointRecord cur = list.get(index);
        long toNext = cur.delayMs;
        selectedInfoView.setText("坐标(" + cur.x + "," + cur.y + ") · 到下一个:" + toNext + "ms");
    }

    private void updateStatuses() {
        boolean accessibilityEnabled = isAccessibilityServiceEnabled();
        boolean overlayEnabled = Settings.canDrawOverlays(this);

        chipAccessibility.setText(getString(R.string.permission_accessibility) + " · " + getString(accessibilityEnabled ? R.string.status_granted : R.string.status_not_granted));
        chipOverlay.setText(getString(R.string.permission_overlay) + " · " + getString(overlayEnabled ? R.string.status_granted : R.string.status_not_granted));
    }

    private void openAccessibilitySettings() {
        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }

    private void requestOverlayPermission() {
        if (Settings.canDrawOverlays(this)) return;
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivityForResult(intent, REQ_OVERLAY);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            updateStatuses();
        }
    }

    private void maybeStartOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission();
            return;
        }
        if (!isAccessibilityServiceEnabled()) {
            openAccessibilitySettings();
            return;
        }
        Intent svc = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, svc);
        } else {
            startService(svc);
        }
    }

    private void startRecord() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission();
            return;
        }
        if (!isAccessibilityServiceEnabled()) {
            openAccessibilitySettings();
            return;
        }
        Intent svc = new Intent(this, OverlayService.class);
        svc.setAction("ACTION_START_RECORD");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, svc);
        } else {
            startService(svc);
        }
    }

    private void stopRecord() {
        Intent svc = new Intent(this, OverlayService.class);
        svc.setAction("ACTION_STOP_RECORD");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(this, svc);
        } else {
            startService(svc);
        }
    }

    private boolean isAccessibilityServiceEnabled() {
        String enabledServices = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabledServices)) return false;
        String target = getPackageName() + "/" + com.xy.autoclick.service.AutoClickService.class.getName();
        return enabledServices.contains(target);
    }
}


