package com.xy.autoclick.model;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

public class RecordingSession {
    public long id; // timestamp id
    public long createdAt;
    public String title;
    public List<PointRecord> points = new ArrayList<>();
    public boolean homeOnly = false;

    public RecordingSession(long id, long createdAt, @NonNull List<PointRecord> points) {
        this.id = id;
        this.createdAt = createdAt;
        this.points.addAll(points);
    }

    public RecordingSession(long id, long createdAt, String title, @NonNull List<PointRecord> points) {
        this.id = id;
        this.createdAt = createdAt;
        this.title = title;
        this.points.addAll(points);
    }
}


