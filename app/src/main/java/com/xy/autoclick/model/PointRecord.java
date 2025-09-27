package com.xy.autoclick.model;

import androidx.annotation.NonNull;

public class PointRecord {
    public long id;
    public int x;
    public int y;
    public long delayMs; // 执行前等待间隔

    public PointRecord(long id, int x, int y, long delayMs) {
        this.id = id;
        this.x = x;
        this.y = y;
        this.delayMs = delayMs;
    }

    @NonNull
    @Override
    public String toString() {
        return "PointRecord{" +
                "id=" + id +
                ", x=" + x +
                ", y=" + y +
                ", delayMs=" + delayMs +
                '}';
    }
}



