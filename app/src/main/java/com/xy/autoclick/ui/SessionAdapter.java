package com.xy.autoclick.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.xy.autoclick.R;
import com.xy.autoclick.model.RecordingSession;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SessionAdapter extends RecyclerView.Adapter<SessionAdapter.VH> {

    private final List<RecordingSession> items = new ArrayList<>();
    public interface OnSessionClickListener {
        void onClick(RecordingSession s);
        void onEdit(RecordingSession s);
        void onDelete(RecordingSession s);
        void onRename(RecordingSession s);
        void onSettings(RecordingSession s);
    }
    private OnSessionClickListener onSessionClickListener;
    private int selected = RecyclerView.NO_POSITION;

    public void setOnSessionClickListener(OnSessionClickListener l) { this.onSessionClickListener = l; }
    private final SimpleDateFormat sdf = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault());

    public void submitList(@NonNull List<RecordingSession> list) {
        items.clear();
        items.addAll(list);
        selected = RecyclerView.NO_POSITION;
        notifyDataSetChanged();
    }

    public void setSelected(int position) {
        int old = selected;
        selected = position;
        if (old != RecyclerView.NO_POSITION) notifyItemChanged(old);
        if (selected != RecyclerView.NO_POSITION) notifyItemChanged(selected);
    }

    /** 供外部（滑动手势）按位置获取项 */
    public RecordingSession getItemAt(int position) {
        if (position < 0 || position >= items.size()) return null;
        return items.get(position);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_session, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        RecordingSession s = items.get(position);
        String title = (s.title == null || s.title.trim().isEmpty())
                ? ("记录 " + s.points.size() + " 个点位")
                : s.title.trim();
        holder.tvTitle.setText(title);
        holder.tvTime.setText("时间 " + sdf.format(new Date(s.createdAt)));
        boolean isSelected = position == selected;
        holder.itemView.setSelected(isSelected);
        holder.itemView.setAlpha(isSelected ? 1f : 0.9f);
        holder.itemView.setBackgroundResource(isSelected ? R.drawable.list_selector_background_selected : 0);
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setSelected(holder.getBindingAdapterPosition());
                if (onSessionClickListener != null) onSessionClickListener.onClick(s);
            }
        });
        holder.btnEdit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onSessionClickListener != null) onSessionClickListener.onEdit(s);
            }
        });
        holder.btnDelete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onSessionClickListener != null) onSessionClickListener.onDelete(s);
            }
        });
        holder.btnSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onSessionClickListener != null) onSessionClickListener.onSettings(s);
            }
        });
        holder.tvTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onSessionClickListener != null) onSessionClickListener.onRename(s);
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView tvTitle;
        TextView tvTime;
        View btnEdit;
        View btnDelete;
        View btnSettings;
        VH(@NonNull View itemView) {
            super(itemView);
            tvTitle = itemView.findViewById(R.id.tv_session_title);
            tvTime = itemView.findViewById(R.id.tv_session_time);
            btnEdit = itemView.findViewById(R.id.btn_edit);
            btnDelete = itemView.findViewById(R.id.btn_delete);
            btnSettings = itemView.findViewById(R.id.btn_settings);
        }
    }
}


