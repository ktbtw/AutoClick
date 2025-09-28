package com.xy.autoclick;

import android.os.Bundle;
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
        boolean tapAnim = prefs.getBoolean("tap_anim_enabled", true);
        boolean recordInject = prefs.getBoolean("record_inject_enabled", true);
        if (swTapAnim != null) swTapAnim.setChecked(tapAnim);
        if (swRecordInject != null) swRecordInject.setChecked(recordInject);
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
                }
            });
        }
    }
}


