package com.xy.autoclick;

import android.os.Bundle;
import android.view.View;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.materialswitch.MaterialSwitch;

public class SettingsActivity extends AppCompatActivity {
	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_settings);
		final android.content.SharedPreferences prefs = getSharedPreferences("settings", MODE_PRIVATE);
        MaterialSwitch swTapAnim = findViewById(R.id.sw_tap_animation);
        MaterialSwitch swRecordInject = findViewById(R.id.sw_record_inject);
        MaterialSwitch swRecordShadow = findViewById(R.id.sw_record_shadow);
        MaterialSwitch swNameAfterRecord = findViewById(R.id.sw_name_after_record);
        android.widget.SeekBar sbInjectDelay = findViewById(R.id.sb_inject_delay);
        android.widget.TextView tvInjectDelay = findViewById(R.id.tv_inject_delay_value);
        android.widget.TextView tvInjectDelayLabel = findViewById(R.id.tv_inject_delay_label);
        com.google.android.material.slider.Slider slIconSize = findViewById(R.id.sl_icon_size);
        android.widget.TextView tvIconSizeValue = findViewById(R.id.tv_icon_size_value);
        MaterialSwitch swIconRotate = findViewById(R.id.sw_icon_rotate);
        MaterialSwitch swIconBounce = findViewById(R.id.sw_icon_bounce);
        com.google.android.material.slider.Slider slIconRotateSpeed = findViewById(R.id.sl_icon_rotate_speed);
        android.widget.TextView tvIconRotateSpeedValue = findViewById(R.id.tv_icon_rotate_speed_value);
        com.google.android.material.slider.Slider slIconBounceHeight = findViewById(R.id.sl_icon_bounce_height);
        android.widget.TextView tvIconBounceHeightValue = findViewById(R.id.tv_icon_bounce_height_value);
		boolean tapAnim = prefs.getBoolean("tap_anim_enabled", true);
		boolean recordInject = prefs.getBoolean("record_inject_enabled", true);
        boolean recordShadow = prefs.getBoolean("record_shadow_enabled", true);
        boolean nameAfterRecord = prefs.getBoolean("name_after_record_enabled", true);
        int injectDelay = Math.min(100, Math.max(0, prefs.getInt("record_inject_delay_ms", 60)));
        int iconSize = Math.min(200, Math.max(50, prefs.getInt("overlay_icon_size_percent", 100)));
        boolean iconRotate = prefs.getBoolean("overlay_icon_rotate", false);
        boolean iconBounce = prefs.getBoolean("overlay_icon_bounce", false);
        int iconRotateSpeed = Math.min(300, Math.max(50, prefs.getInt("overlay_icon_rotate_speed_percent", 100)));
        int iconBounceHeight = Math.min(24, Math.max(0, prefs.getInt("overlay_icon_bounce_height_dp", 6)));
		if (swTapAnim != null) {
			swTapAnim.setChecked(tapAnim);
		}
		if (swRecordInject != null) {
			swRecordInject.setChecked(recordInject);
		}
		if (swRecordShadow != null) {
			swRecordShadow.setChecked(recordShadow);
		}
		if (swNameAfterRecord != null) {
			swNameAfterRecord.setChecked(nameAfterRecord);
		}
		if (sbInjectDelay != null) {
			sbInjectDelay.setProgress(injectDelay);
		}
		if (tvInjectDelay != null) {
			tvInjectDelay.setText(String.valueOf(injectDelay) + "ms");
		}
        if (slIconSize != null) slIconSize.setValue(iconSize);
        if (tvIconSizeValue != null) tvIconSizeValue.setText(iconSize + "%");
        if (swIconRotate != null) swIconRotate.setChecked(iconRotate);
        if (swIconBounce != null) swIconBounce.setChecked(iconBounce);
        if (slIconRotateSpeed != null) slIconRotateSpeed.setValue(iconRotateSpeed);
        if (tvIconRotateSpeedValue != null) tvIconRotateSpeedValue.setText(iconRotateSpeed + "%");
        if (slIconBounceHeight != null) slIconBounceHeight.setValue(iconBounceHeight);
        if (tvIconBounceHeightValue != null) tvIconBounceHeightValue.setText(iconBounceHeight + "dp");
		if (swTapAnim != null) {
			swTapAnim.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
				@Override
				public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
					prefs.edit().putBoolean("tap_anim_enabled", isChecked).apply();
				}
			});
		}
        if (swRecordInject != null) {
            swRecordInject.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    prefs.edit().putBoolean("record_inject_enabled", isChecked).apply();
                    // 同步显示/隐藏注入延时控件
                    if (sbInjectDelay != null) sbInjectDelay.setVisibility(isChecked ? View.VISIBLE : View.GONE);
                    if (tvInjectDelay != null) tvInjectDelay.setVisibility(isChecked ? View.VISIBLE : View.GONE);
                    if (tvInjectDelayLabel != null) tvInjectDelayLabel.setVisibility(isChecked ? View.VISIBLE : View.GONE);
                }
            });
            // 初始化可见性
            boolean cur = prefs.getBoolean("record_inject_enabled", true);
            if (sbInjectDelay != null) sbInjectDelay.setVisibility(cur ? View.VISIBLE : View.GONE);
            if (tvInjectDelay != null) tvInjectDelay.setVisibility(cur ? View.VISIBLE : View.GONE);
            if (tvInjectDelayLabel != null) tvInjectDelayLabel.setVisibility(cur ? View.VISIBLE : View.GONE);
        }
		if (swRecordShadow != null) {
			swRecordShadow.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
				@Override
				public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
					prefs.edit().putBoolean("record_shadow_enabled", isChecked).apply();
				}
			});
		}
        if (swNameAfterRecord != null) {
            swNameAfterRecord.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    prefs.edit().putBoolean("name_after_record_enabled", isChecked).apply();
                }
            });
        }
        if (sbInjectDelay != null) {
            sbInjectDelay.setMax(100);
            sbInjectDelay.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                    if (tvInjectDelay != null) tvInjectDelay.setText(progress + "ms");
                    prefs.edit().putInt("record_inject_delay_ms", progress).apply();
                }
                @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
            });
        }

        if (slIconSize != null) {
            slIconSize.addOnChangeListener(new com.google.android.material.slider.Slider.OnChangeListener() {
                @Override
                public void onValueChange(com.google.android.material.slider.Slider slider, float value, boolean fromUser) {
                    int v = Math.round(value);
                    if (tvIconSizeValue != null) tvIconSizeValue.setText(v + "%");
                    prefs.edit().putInt("overlay_icon_size_percent", v).apply();
                    // 通知 Overlay 刷新图标尺寸
                    try {
                        android.content.Intent i = new android.content.Intent("com.xy.autoclick.OVERLAY_ICON_SETTINGS_CHANGED");
                        i.setPackage(getPackageName());
                        sendBroadcast(i);
                    } catch (Throwable ignored) {}
                }
            });
        }

        if (swIconRotate != null) {
            swIconRotate.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    prefs.edit().putBoolean("overlay_icon_rotate", isChecked).apply();
                    try {
                        android.content.Intent i = new android.content.Intent("com.xy.autoclick.OVERLAY_ICON_SETTINGS_CHANGED");
                        i.setPackage(getPackageName());
                        sendBroadcast(i);
                    } catch (Throwable ignored) {}
                }
            });
        }

        if (swIconBounce != null) {
            swIconBounce.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    prefs.edit().putBoolean("overlay_icon_bounce", isChecked).apply();
                    try {
                        android.content.Intent i = new android.content.Intent("com.xy.autoclick.OVERLAY_ICON_SETTINGS_CHANGED");
                        i.setPackage(getPackageName());
                        sendBroadcast(i);
                    } catch (Throwable ignored) {}
                }
            });
        }

        if (slIconRotateSpeed != null) {
            slIconRotateSpeed.addOnChangeListener(new com.google.android.material.slider.Slider.OnChangeListener() {
                @Override
                public void onValueChange(com.google.android.material.slider.Slider slider, float value, boolean fromUser) {
                    int v = Math.round(value);
                    if (tvIconRotateSpeedValue != null) tvIconRotateSpeedValue.setText(v + "%");
                    prefs.edit().putInt("overlay_icon_rotate_speed_percent", v).apply();
                    try {
                        android.content.Intent i = new android.content.Intent("com.xy.autoclick.OVERLAY_ICON_SETTINGS_CHANGED");
                        i.setPackage(getPackageName());
                        sendBroadcast(i);
                    } catch (Throwable ignored) {}
                }
            });
        }

        if (slIconBounceHeight != null) {
            slIconBounceHeight.addOnChangeListener(new com.google.android.material.slider.Slider.OnChangeListener() {
                @Override
                public void onValueChange(com.google.android.material.slider.Slider slider, float value, boolean fromUser) {
                    int v = Math.round(value);
                    if (tvIconBounceHeightValue != null) tvIconBounceHeightValue.setText(v + "dp");
                    prefs.edit().putInt("overlay_icon_bounce_height_dp", v).apply();
                    try {
                        android.content.Intent i = new android.content.Intent("com.xy.autoclick.OVERLAY_ICON_SETTINGS_CHANGED");
                        i.setPackage(getPackageName());
                        sendBroadcast(i);
                    } catch (Throwable ignored) {}
                }
            });
        }
	}
}


