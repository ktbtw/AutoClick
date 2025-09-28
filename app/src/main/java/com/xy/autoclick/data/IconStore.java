package com.xy.autoclick.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class IconStore {

    private static final String DIR_NAME = "icons";

    @NonNull
    public static File getIconsDir(@NonNull Context context) {
        File dir = new File(context.getFilesDir(), DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    @Nullable
    public static String saveBitmap(@NonNull Context context, @NonNull Bitmap bmp) {
        File dir = getIconsDir(context);
        String name = "icon_" + System.currentTimeMillis() + ".png";
        File out = new File(dir, name);
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(out);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
            return out.getAbsolutePath();
        } catch (IOException e) {
            return null;
        } finally {
            if (fos != null) try { fos.close(); } catch (IOException ignored) {}
        }
    }

    @NonNull
    public static List<File> listIcons(@NonNull Context context) {
        File dir = getIconsDir(context);
        File[] files = dir.listFiles();
        List<File> list = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".png")) list.add(f);
            }
        }
        // 按时间倒序（新在前）
        list.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return list;
    }

    @Nullable
    public static Bitmap loadBitmap(@NonNull String path) {
        try {
            return BitmapFactory.decodeFile(path);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    public static Bitmap cropTransparent(@Nullable Bitmap src, int paddingPx) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= 0 || h <= 0) return src;
        int[] pixels = new int[w * h];
        try {
            src.getPixels(pixels, 0, w, 0, 0, w, h);
        } catch (Throwable t) {
            return src;
        }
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
        try {
            return Bitmap.createBitmap(src, left, top, cw, ch);
        } catch (Throwable t) {
            return src;
        }
    }
}


