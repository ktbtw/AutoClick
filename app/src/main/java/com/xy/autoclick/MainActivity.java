package com.xy.autoclick;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.util.TypedValue;
import android.view.Gravity;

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
    private android.content.BroadcastReceiver renameRequestReceiver;
	private android.widget.EditText delayEditView;
	private ViewGroup delayEditParent;
	private int delayEditIndex = -1;
	private View delayInlineContainer;
    private boolean isModalDialogVisible = false;
    private boolean isInlineEditingDelay = false;
    private boolean pendingRefreshAfterEdit = false;
    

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

        View btnSettings = findViewById(R.id.btn_settings);
        if (btnSettings != null) {
            btnSettings.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                }
            });
        }

        // 监听选中点位变更并联动信息面板
        adapter.setOnPointSelectedListener(new PointAdapter.OnPointSelectedListener() {
            @Override
            public void onSelected(int index) {
                selectedPointIndex = index;
                repository.saveSelectedPointIndex(selectedPointIndex);
                updateSelectedInfo(index, selectedSession == null ? null : selectedSession.points);
            }
        });

		// 点击“到下一个:xxxms”进入内联编辑
		selectedInfoView.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
                android.util.Log.d("MainActivity", "selectedInfoView clicked, index=" + selectedPointIndex
                        + ", session=" + (selectedSession == null ? -1 : selectedSession.id));
				startEditDelayInline();
            }
        });
        sessionAdapter = new SessionAdapter();
        rvSessions.setLayoutManager(new LinearLayoutManager(this));
        rvSessions.setAdapter(sessionAdapter);
        // 左滑删除，右滑重命名
        new androidx.recyclerview.widget.ItemTouchHelper(new androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(0,
                androidx.recyclerview.widget.ItemTouchHelper.LEFT | androidx.recyclerview.widget.ItemTouchHelper.RIGHT) {
            @Override
            public boolean onMove(androidx.recyclerview.widget.RecyclerView recyclerView, androidx.recyclerview.widget.RecyclerView.ViewHolder viewHolder, androidx.recyclerview.widget.RecyclerView.ViewHolder target) {
                return false;
            }
            @Override
            public void onSwiped(androidx.recyclerview.widget.RecyclerView.ViewHolder viewHolder, int direction) {
                int pos = viewHolder.getBindingAdapterPosition();
                com.xy.autoclick.model.RecordingSession s = sessionAdapter.getItemAt(pos);
                if (s == null) return;
                if (direction == androidx.recyclerview.widget.ItemTouchHelper.LEFT) {
                    // 直接删除
                    repository.deleteSession(s.id);
                    if (selectedSession != null && selectedSession.id == s.id) {
                        selectedSession = null;
                        repository.saveSelectedSessionId(-1L);
                        repository.saveSelectedPointIndex(-1);
                    }
                    refreshPointsAndSessions();
                } else if (direction == androidx.recyclerview.widget.ItemTouchHelper.RIGHT) {
                    // 触发重命名
                    showRenameDialogForSessionId(s.id);
                    // 复位已滑动项
                    sessionAdapter.notifyItemChanged(pos);
                }
            }
            @Override
            public void onChildDraw(android.graphics.Canvas c, androidx.recyclerview.widget.RecyclerView recyclerView, androidx.recyclerview.widget.RecyclerView.ViewHolder viewHolder, float dX, float dY, int actionState, boolean isCurrentlyActive) {
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive);
                if (actionState != androidx.recyclerview.widget.ItemTouchHelper.ACTION_STATE_SWIPE) return;
                android.view.View itemView = viewHolder.itemView;
                int iconSize = (int) (itemView.getResources().getDisplayMetrics().density * 24 + 0.5f);
                int iconPad = (int) (itemView.getResources().getDisplayMetrics().density * 16 + 0.5f);
                android.graphics.Paint paint = new android.graphics.Paint();
                paint.setStyle(android.graphics.Paint.Style.FILL);
                android.graphics.drawable.Drawable icon = null;
                if (dX > 0) {
                    // 右滑：重命名（编辑）
                    paint.setColor(androidx.core.content.ContextCompat.getColor(MainActivity.this, R.color.colorPrimaryContainer));
                    c.drawRect(itemView.getLeft(), itemView.getTop(), itemView.getLeft() + dX, itemView.getBottom(), paint);
                    icon = androidx.core.content.ContextCompat.getDrawable(MainActivity.this, R.drawable.ic_edit_24);
                    if (icon != null) {
                        int left = itemView.getLeft() + iconPad;
                        int top = itemView.getTop() + (itemView.getHeight() - iconSize) / 2;
                        icon.setBounds(left, top, left + iconSize, top + iconSize);
                        icon.setTint(androidx.core.content.ContextCompat.getColor(MainActivity.this, R.color.colorOnPrimaryContainer));
                        icon.draw(c);
                    }
                } else if (dX < 0) {
                    // 左滑：删除
                    paint.setColor(android.graphics.Color.parseColor("#FFF2E7"));
                    c.drawRect(itemView.getRight() + dX, itemView.getTop(), itemView.getRight(), itemView.getBottom(), paint);
                    icon = androidx.core.content.ContextCompat.getDrawable(MainActivity.this, R.drawable.ic_delete_24);
                    if (icon != null) {
                        int right = itemView.getRight() - iconPad;
                        int top = itemView.getTop() + (itemView.getHeight() - iconSize) / 2;
                        icon.setBounds(right - iconSize, top, right, top + iconSize);
                        icon.setTint(android.graphics.Color.parseColor("#C62828"));
                        icon.draw(c);
                    }
                }
            }
        }).attachToRecyclerView(rvSessions);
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
                                isModalDialogVisible = false;
                            }
                        })
                        .setNegativeButton("取消", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                isModalDialogVisible = false;
                            }
                        })
                        ;
                android.app.Dialog dlg = builderDelete.show();
                isModalDialogVisible = true;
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
                                    try {
                                        android.content.Intent updated = new android.content.Intent("com.xy.autoclick.SESSIONS_UPDATED");
                                        updated.setPackage(getPackageName());
                                        sendBroadcast(updated);
                                    } catch (Throwable ignored) {}
                                }
                            }
                        })
                        .setNegativeButton("取消", null)
                        ;
                builderRename.show();
            }
            @Override
            public void onSettings(com.xy.autoclick.model.RecordingSession s) {
                showSessionStyleDialog(s);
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

    private void showSessionStyleDialog(final com.xy.autoclick.model.RecordingSession s) {
        View v = getLayoutInflater().inflate(R.layout.dialog_session_style, null, false);
        // 将设置视图放入可滚动容器，避免内容显示不全
        final androidx.core.widget.NestedScrollView scroll = new androidx.core.widget.NestedScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(v, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        final android.widget.TextView tvTitle = v.findViewById(R.id.tv_title);
        final com.google.android.material.slider.Slider slAlpha = v.findViewById(R.id.sl_alpha);
        final com.google.android.material.slider.Slider slSize = v.findViewById(R.id.sl_size);
        final com.google.android.material.chip.ChipGroup cgShape = v.findViewById(R.id.cg_shape);
        final com.google.android.material.textfield.TextInputEditText etStroke = v.findViewById(R.id.et_stroke_color);
        final com.google.android.material.slider.Slider slTextSize = v.findViewById(R.id.sl_text_size);
        final com.google.android.material.textfield.TextInputEditText etTextColor = v.findViewById(R.id.et_text_color);
        final com.google.android.material.slider.Slider slStrokeWidth = v.findViewById(R.id.sl_stroke_width);
        final com.google.android.material.materialswitch.MaterialSwitch swVisible = v.findViewById(R.id.sw_visible);
        final android.widget.ImageButton btnIconList = v.findViewById(R.id.btn_icon_list);

        final android.content.SharedPreferences sp = getSharedPreferences("session_style", MODE_PRIVATE);
        String key = String.valueOf(s.id);
        float alpha = sp.getFloat(key + "_alpha", 1f);
        float size = sp.getFloat(key + "_size", 1f);
        int shape = sp.getInt(key + "_shape", 0);
        String stroke = sp.getString(key + "_stroke", "#2E7DFF");
        float textSp = sp.getFloat(key + "_textsp", 14f);
        String textColor = sp.getString(key + "_textcolor", "#102A56");
        float strokeWidth = sp.getFloat(key + "_strokew", 2f);
        boolean visible = sp.getBoolean(key + "_visible", true);
        if (tvTitle != null) tvTitle.setText(s.title == null || s.title.trim().isEmpty() ? ("自定义启动图标 · " + s.id) : s.title.trim());
        if (slAlpha != null) slAlpha.setValue(alpha * 100f);
        if (slSize != null) slSize.setValue(size * 100f);
        if (cgShape != null) {
            int idx = Math.max(0, Math.min(cgShape.getChildCount() - 1, shape));
            ((com.google.android.material.chip.Chip) cgShape.getChildAt(idx)).setChecked(true);
        }
        if (etStroke != null) etStroke.setText(stroke);
        if (slTextSize != null) slTextSize.setValue(textSp);
        if (etTextColor != null) etTextColor.setText(textColor);
        if (slStrokeWidth != null) slStrokeWidth.setValue(strokeWidth);
        if (swVisible != null) swVisible.setChecked(visible);
        // 预览自定义图标
        try {
            String iconPath = sp.getString(key + "_custom_icon", "");
            if (btnIconList != null && iconPath != null && !iconPath.isEmpty()) {
                android.graphics.Bitmap bmp = com.xy.autoclick.data.IconStore.loadBitmap(iconPath);
                if (bmp != null) btnIconList.setImageBitmap(bmp);
            }
        } catch (Throwable ignored) {}

        // 自定义图标行显示控制：仅自定义形状时可见
        final android.view.View customIconRow = (btnIconList == null) ? null : (android.view.View) btnIconList.getParent();
        if (customIconRow != null) {
            customIconRow.setVisibility(shape == 3 ? android.view.View.VISIBLE : android.view.View.GONE);
        }

        if (cgShape != null) {
            cgShape.setOnCheckedStateChangeListener(new com.google.android.material.chip.ChipGroup.OnCheckedStateChangeListener() {
                @Override
                public void onCheckedChanged(com.google.android.material.chip.ChipGroup group, java.util.List<Integer> checkedIds) {
                    int checkedId = group.getCheckedChipId();
                    boolean isCustom = (checkedId == R.id.ch_shape_custom);
                    if (customIconRow != null) customIconRow.setVisibility(isCustom ? android.view.View.VISIBLE : android.view.View.GONE);
                }
            });
        }

        if (btnIconList != null) {
            btnIconList.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showIconPickerDialog(s.id, btnIconList);
                }
            });
            // 若已有自定义图标，切换为纯预览（centerInside）
            try {
                String iconPath = sp.getString(key + "_custom_icon", "");
                if (iconPath != null && !iconPath.isEmpty()) {
                    if (btnIconList.getScaleType() != android.widget.ImageView.ScaleType.CENTER_INSIDE) {
                        btnIconList.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
                    }
                }
            } catch (Throwable ignored) {}
        }

        if (swVisible != null) {
            swVisible.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    // 即时保存可见性并广播给悬浮菜单同步更新
                    try {
                        sp.edit().putBoolean(key + "_visible", isChecked).apply();
                        android.content.Intent i = new android.content.Intent("com.xy.autoclick.SESSION_VISIBILITY_UPDATED");
                        i.setPackage(getPackageName());
                        i.putExtra("sessionId", s.id);
                        i.putExtra("visible", isChecked);
                        sendBroadcast(i);
                    } catch (Throwable ignored) {}
                }
            });
        }

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setView(scroll)
                .setBackground(androidx.core.content.ContextCompat.getDrawable(this, R.drawable.bg_dialog_surface))
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dialog, int which) {
                        float a = (slAlpha == null) ? 100f : slAlpha.getValue();
                        float sz = (slSize == null) ? 100f : slSize.getValue();
                        int sh = 0;
                        if (cgShape != null) {
                            int checkedId = cgShape.getCheckedChipId();
                            for (int i = 0; i < cgShape.getChildCount(); i++) {
                                if (cgShape.getChildAt(i).getId() == checkedId) { sh = i; break; }
                            }
                        }
                        String col = (etStroke == null || etStroke.getText() == null) ? "#2E7DFF" : etStroke.getText().toString().trim();
                        float tSp = (slTextSize == null) ? 14f : slTextSize.getValue();
                        String tCol = (etTextColor == null || etTextColor.getText() == null) ? "#102A56" : etTextColor.getText().toString().trim();
                        sp.edit()
                                .putFloat(key + "_alpha", Math.max(0f, Math.min(1f, a / 100f)))
                                .putFloat(key + "_size", Math.max(0.5f, Math.min(2f, sz / 100f)))
                                .putInt(key + "_shape", sh)
                                .putString(key + "_stroke", col)
                                .putFloat(key + "_textsp", Math.max(10f, Math.min(28f, tSp)))
                                .putString(key + "_textcolor", tCol)
                                .putFloat(key + "_strokew", slStrokeWidth == null ? 2f : Math.max(0f, Math.min(8f, slStrokeWidth.getValue())))
                                .putBoolean(key + "_visible", swVisible != null && swVisible.isChecked())
                                .apply();
                        // 通知覆盖层刷新样式
                        android.content.Intent i = new android.content.Intent("com.xy.autoclick.SESSION_STYLE_UPDATED");
                        i.setPackage(getPackageName());
                        i.putExtra("sessionId", s.id);
                        sendBroadcast(i);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showDrawDialog(final long sessionId, final android.widget.ImageButton previewTarget) {
        final int size = (int) (getResources().getDisplayMetrics().density * 280 + 0.5f);
        final android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        final android.view.View divider = new android.view.View(this);
        divider.setBackgroundColor(0x1F000000);
        final com.xy.autoclick.ui.SimpleDrawingView dv = new com.xy.autoclick.ui.SimpleDrawingView(this);
        root.addView(dv, new android.widget.FrameLayout.LayoutParams(size, size, android.view.Gravity.CENTER));
        root.addView(divider, new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, 1, android.view.Gravity.BOTTOM));
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("绘制自定义图标")
                .setView(root)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dialog, int which) {
                        android.graphics.Bitmap bmp = dv.exportBitmap();
                        bmp = com.xy.autoclick.data.IconStore.cropTransparent(bmp, (int) (getResources().getDisplayMetrics().density * 2 + 0.5f));
                        String path = com.xy.autoclick.data.IconStore.saveBitmap(MainActivity.this, bmp);
                        if (path != null && !path.isEmpty()) {
                            android.content.SharedPreferences sp = getSharedPreferences("session_style", MODE_PRIVATE);
                            String key = String.valueOf(sessionId);
                            sp.edit().putString(key + "_custom_icon", path).apply();
                            if (previewTarget != null) {
                                android.graphics.Bitmap b = com.xy.autoclick.data.IconStore.loadBitmap(path);
                                if (b != null) previewTarget.setImageBitmap(b);
                            }
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showIconPickerDialog(final long sessionId, final android.widget.ImageButton previewTarget) {
        final java.util.List<java.io.File> icons = com.xy.autoclick.data.IconStore.listIcons(this);
        android.widget.GridView gv = new android.widget.GridView(this);
        gv.setNumColumns(4);
        int pad = (int) (getResources().getDisplayMetrics().density * 8 + 0.5f);
        gv.setPadding(pad, pad, pad, pad);
        gv.setHorizontalSpacing(pad);
        gv.setVerticalSpacing(pad);
        gv.setAdapter(new android.widget.BaseAdapter() {
            @Override public int getCount() { return icons.size(); }
            @Override public Object getItem(int position) { return icons.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public android.view.View getView(int position, android.view.View convertView, android.view.ViewGroup parent) {
                android.widget.FrameLayout tile;
                android.widget.ImageView iv;
                if (convertView instanceof android.widget.FrameLayout) {
                    tile = (android.widget.FrameLayout) convertView;
                    iv = (android.widget.ImageView) tile.getChildAt(0);
                } else {
                    tile = new android.widget.FrameLayout(parent.getContext());
                    tile.setForeground(null);
                    tile.setBackgroundColor(android.graphics.Color.WHITE);
                    int stroke = (int) (parent.getResources().getDisplayMetrics().density * 1 + 0.5f);
                    tile.setPadding(stroke, stroke, stroke, stroke);
                    // 外边框
                    android.graphics.drawable.GradientDrawable border = new android.graphics.drawable.GradientDrawable();
                    border.setColor(android.graphics.Color.WHITE);
                    border.setStroke(stroke, android.graphics.Color.parseColor("#DDDDDD"));
                    tile.setBackground(border);
                    iv = new android.widget.ImageView(parent.getContext());
                    iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                    tile.addView(iv, new android.widget.FrameLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    ));
                }
                int size = (int) (parent.getResources().getDisplayMetrics().density * 72 + 0.5f);
                tile.setLayoutParams(new android.widget.AbsListView.LayoutParams(size, size));
                java.io.File f = icons.get(position);
                android.graphics.Bitmap bmp = com.xy.autoclick.data.IconStore.loadBitmap(f.getAbsolutePath());
                iv.setImageBitmap(bmp);
                return tile;
            }
        });
        com.google.android.material.dialog.MaterialAlertDialogBuilder b = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("选择自定义图标")
                .setView(gv)
                .setNegativeButton("取消", null)
                .setPositiveButton("创建", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dialog, int which) {
                        showDrawDialog(sessionId, previewTarget);
                    }
                });
        final androidx.appcompat.app.AlertDialog dlg = b.create();
        gv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> parent, android.view.View view, int position, long id) {
                java.io.File f = icons.get(position);
                android.content.SharedPreferences sp = getSharedPreferences("session_style", MODE_PRIVATE);
                String key = String.valueOf(sessionId);
                sp.edit().putString(key + "_custom_icon", f.getAbsolutePath()).apply();
                if (previewTarget != null) {
                    android.graphics.Bitmap b = com.xy.autoclick.data.IconStore.loadBitmap(f.getAbsolutePath());
                    if (b != null) previewTarget.setImageBitmap(b);
                }
                dlg.dismiss();
            }
        });
        gv.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(android.widget.AdapterView<?> parent, android.view.View view, int position, long id) {
                java.io.File f = icons.get(position);
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(MainActivity.this)
                        .setMessage("删除该自定义图标？")
                        .setPositiveButton("删除", new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface dialog, int which) {
                                // 删除文件
                                try { f.delete(); } catch (Throwable ignored) {}
                                // 刷新列表
                                icons.remove(position);
                                ((android.widget.BaseAdapter) gv.getAdapter()).notifyDataSetChanged();
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
                return true;
            }
        });
        dlg.show();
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
        // 注册：录制结束后请求重命名
        if (renameRequestReceiver == null) {
            renameRequestReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, android.content.Intent intent) {
                    if (intent != null && "com.xy.autoclick.REQUEST_RENAME".equals(intent.getAction())) {
                        android.util.Log.d("MainActivity", "REQUEST_RENAME received in Activity");
                        long sid = intent.getLongExtra("sessionId", -1L);
                        if (sid > 0) showRenameDialogForSessionId(sid);
                    }
                }
            };
            registerReceiver(
                    renameRequestReceiver,
                    new android.content.IntentFilter("com.xy.autoclick.REQUEST_RENAME"),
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
        if (renameRequestReceiver != null) {
            unregisterReceiver(renameRequestReceiver);
            renameRequestReceiver = null;
        }
    }

    private void showRenameDialogForSessionId(long sessionId) {
        java.util.List<com.xy.autoclick.model.RecordingSession> sessions = repository.loadSessions();
        com.xy.autoclick.model.RecordingSession target = null;
        for (com.xy.autoclick.model.RecordingSession s : sessions) {
            if (s.id == sessionId) { target = s; break; }
        }
        final com.xy.autoclick.model.RecordingSession s = target;
        if (s == null) return;
        View renameView = getLayoutInflater().inflate(R.layout.dialog_rename, null, false);
        final com.google.android.material.textfield.TextInputEditText input = renameView.findViewById(R.id.et_name);
        if (s.title != null && !s.title.trim().isEmpty()) {
            input.setText(s.title.trim());
            if (input.getText() != null) {
                input.getText().length();
                input.setSelection(input.getText().length());
            }
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder builderRename = new com.google.android.material.dialog.MaterialAlertDialogBuilder(MainActivity.this)
                .setView(renameView)
                .setBackground(androidx.core.content.ContextCompat.getDrawable(MainActivity.this, R.drawable.bg_dialog_surface))
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        String t = input.getText() == null ? "" : input.getText().toString().trim();
                        if (!t.isEmpty()) {
                            repository.updateSessionTitle(s.id, t);
                            refreshPointsAndSessions();
                        }
                    }
                })
                .setNegativeButton("取消", null);
        builderRename.show();
    }

    private void refreshPointsAndSessions() {
        // 编辑态下不立即刷新，标记刷新待办。避免清空到最后一个时强制退出编辑
        if (isInlineEditingDelay) {
            pendingRefreshAfterEdit = true;
            android.util.Log.d("MainActivity", "defer refresh due to inline editing");
            return;
        }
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
            // 默认选中第一个，并持久化
            selectedSession = sessions.get(0);
            repository.saveSelectedSessionId(selectedSession.id);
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

        // 同步高亮事件项
        if (selectedSession != null) {
            int idx = findSessionIndex(selectedSession);
            if (idx >= 0) sessionAdapter.setSelected(idx);
        }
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
        selectedInfoView.setText("坐标(" + cur.x + "," + cur.y + ") · 时间:" + toNext + "ms");
    }

    private void startEditDelayInline() {
        if (selectedSession == null || selectedSession.points == null) return;
        int index = selectedPointIndex;
        if (index < 0 || index >= selectedSession.points.size()) return;
        if (delayInlineContainer != null || delayEditView != null) {
            android.util.Log.w("MainActivity", "startEditDelayInline ignored: already editing");
            return;
        }
        isInlineEditingDelay = true;

        PointRecord cur = selectedSession.points.get(index);
        String prefix = "坐标(" + cur.x + "," + cur.y + ") · 时间:";

        // 构造内联容器: 前缀 + 数字输入框 + 后缀"ms"
        android.widget.LinearLayout container = new android.widget.LinearLayout(this);
        container.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.view.ViewGroup.LayoutParams oldLp = selectedInfoView.getLayoutParams();
        container.setLayoutParams(oldLp);
        // 基线对齐在子视图添加后再设置，避免越界
        // 继承 selectedInfoView 的内边距
        container.setPadding(selectedInfoView.getPaddingLeft(), selectedInfoView.getPaddingTop(), selectedInfoView.getPaddingRight(), selectedInfoView.getPaddingBottom());
        android.util.Log.d("MainActivity", "create inline container done");

        android.widget.TextView tvPrefix = new android.widget.TextView(this);
        tvPrefix.setText(prefix);
        // 继承文本样式
        tvPrefix.setTextColor(selectedInfoView.getCurrentTextColor());
        tvPrefix.setTextSize(TypedValue.COMPLEX_UNIT_PX, selectedInfoView.getTextSize());
        tvPrefix.setTypeface(selectedInfoView.getTypeface());
        tvPrefix.setIncludeFontPadding(false);

        delayEditView = new android.widget.EditText(this);
        delayEditView.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        delayEditView.setSingleLine(true);
        delayEditView.setImeOptions(EditorInfo.IME_ACTION_DONE);
        delayEditView.setBackground(null);
        delayEditView.setIncludeFontPadding(false);
        delayEditView.setPadding(0, 0, 0, 0);
        delayEditView.setMinHeight(0);
        delayEditView.setMinimumHeight(0);
        // 保证清空为""时仍有可点击/可见宽度，避免视图收缩导致无法继续输入
        try {
            delayEditView.setMinEms(1);
        } catch (Throwable ignored) {}
        int minPx = (int) (getResources().getDisplayMetrics().density * 24 + 0.5f);
        delayEditView.setMinWidth(minPx);
        delayEditView.setText(String.valueOf(cur.delayMs));
        delayEditView.setSelection(delayEditView.getText().length());
        // 继承文本样式
        delayEditView.setTextColor(selectedInfoView.getCurrentTextColor());
        delayEditView.setTextSize(TypedValue.COMPLEX_UNIT_PX, selectedInfoView.getTextSize());
        delayEditView.setTypeface(selectedInfoView.getTypeface());

        android.widget.TextView tvSuffix = new android.widget.TextView(this);
        tvSuffix.setText("ms");
        // 继承文本样式
        tvSuffix.setTextColor(selectedInfoView.getCurrentTextColor());
        tvSuffix.setTextSize(TypedValue.COMPLEX_UNIT_PX, selectedInfoView.getTextSize());
        tvSuffix.setTypeface(selectedInfoView.getTypeface());
        tvSuffix.setIncludeFontPadding(false);

        container.addView(tvPrefix);
        container.addView(delayEditView);
        container.addView(tvSuffix);
        // 现在子视图已经添加，安全设置基线对齐
        try {
            container.setBaselineAligned(true);
            container.setBaselineAlignedChildIndex(1);
        } catch (Throwable t) {
            android.util.Log.w("MainActivity", "setBaselineAlignedChildIndex failed", t);
        }

        ViewGroup parent = (ViewGroup) selectedInfoView.getParent();
        delayEditParent = parent;
        delayEditIndex = parent.indexOfChild(selectedInfoView);
        parent.removeView(selectedInfoView);
        parent.addView(container, delayEditIndex);
        delayInlineContainer = container;

        delayEditView.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(delayEditView, InputMethodManager.SHOW_IMPLICIT);
        delayEditView.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    if (isModalDialogVisible) {
                        android.util.Log.d("MainActivity", "lost focus due to dialog, cancel without save");
                        cancelEditDelayInlineNoSave();
                        return;
                    }
                    android.util.Log.d("MainActivity", "delayEditView lost focus, finish editing");
                    finishEditDelayInline();
                }
            }
        });
        delayEditView.setOnEditorActionListener(new android.widget.TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(android.widget.TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    android.util.Log.d("MainActivity", "IME_ACTION_DONE, finish editing");
                    finishEditDelayInline();
                    return true;
                }
                return false;
            }
        });
    }

    private void finishEditDelayInline() {
        if (delayEditView == null || selectedSession == null || selectedSession.points == null) return;
        try {
            String s = delayEditView.getText().toString().trim();
            long v;
            if (s.isEmpty()) {
                // 空输入按 0 处理，避免还原到旧值
                v = 0L;
            } else {
                v = Math.max(0, Long.parseLong(s));
            }
            int index = selectedPointIndex;
            if (index >= 0 && index < selectedSession.points.size()) {
                selectedSession.points.get(index).delayMs = v;
                repository.updateSessionPoints(selectedSession.id, selectedSession.points);
                android.util.Log.d("MainActivity", "Saved delayMs=" + v + " for index=" + index + ", session=" + selectedSession.id);
                updateSelectedInfo(index, selectedSession.points);
            }
        } catch (Throwable t) {
            android.util.Log.e("MainActivity", "finishEditDelayInline error", t);
        }
        // 恢复视图
        ViewGroup parent = delayEditParent;
        int idx = delayEditIndex;
        if (parent != null && idx >= 0) {
            if (delayInlineContainer != null) parent.removeView(delayInlineContainer);
            else if (delayEditView != null) parent.removeView(delayEditView);
            parent.addView(selectedInfoView, idx);
        }
        delayInlineContainer = null;
        delayEditView = null; delayEditParent = null; delayEditIndex = -1;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(selectedInfoView.getWindowToken(), 0);
        boolean shouldRefresh = pendingRefreshAfterEdit;
        isInlineEditingDelay = false;
        pendingRefreshAfterEdit = false;
        if (shouldRefresh) {
            android.util.Log.d("MainActivity", "apply pending refresh after edit");
            refreshPointsAndSessions();
        }
    }

    // 数据刷新时若仍在编辑，取消编辑但不保存，避免空文本导致异常
    private void cancelEditDelayInlineNoSave() {
        if (delayEditView == null && delayInlineContainer == null) return;
        ViewGroup parent = delayEditParent;
        int idx = delayEditIndex;
        if (parent != null && idx >= 0) {
            if (delayInlineContainer != null) parent.removeView(delayInlineContainer);
            else if (delayEditView != null) parent.removeView(delayEditView);
            parent.addView(selectedInfoView, idx);
        }
        delayInlineContainer = null;
        delayEditView = null; delayEditParent = null; delayEditIndex = -1;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(selectedInfoView.getWindowToken(), 0);
        isInlineEditingDelay = false;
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


