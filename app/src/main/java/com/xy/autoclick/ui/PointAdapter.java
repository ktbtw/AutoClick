package com.xy.autoclick.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.xy.autoclick.R;
import com.xy.autoclick.model.PointRecord;

import java.util.ArrayList;
import java.util.List;

public class PointAdapter extends RecyclerView.Adapter<PointAdapter.VH> {

    private final List<PointRecord> items = new ArrayList<>();
    private int selected = RecyclerView.NO_POSITION;
    public interface OnPointSelectedListener { void onSelected(int index); }
    private OnPointSelectedListener onPointSelectedListener;

    public void setOnPointSelectedListener(OnPointSelectedListener l) { this.onPointSelectedListener = l; }

    public void submitList(@NonNull List<PointRecord> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    public void setSelected(int position) {
        int old = selected;
        selected = position;
        if (old != RecyclerView.NO_POSITION) notifyItemChanged(old);
        if (selected != RecyclerView.NO_POSITION) notifyItemChanged(selected);
        if (onPointSelectedListener != null && selected != RecyclerView.NO_POSITION) {
            onPointSelectedListener.onSelected(selected);
        }
    }

    public int getSelected() { return selected; }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_point, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        PointRecord p = items.get(position);
        holder.tvBadge.setText(String.valueOf(position + 1));
        boolean isSelected = position == selected;
        holder.itemView.setSelected(isSelected);
        holder.itemView.setAlpha(isSelected ? 1f : 0.7f);
        holder.tvBadge.setBackgroundResource(isSelected ? R.drawable.badge_point_selected : R.drawable.badge_point);
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setSelected(holder.getBindingAdapterPosition());
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView tvBadge;
        VH(@NonNull View itemView) {
            super(itemView);
            tvBadge = itemView.findViewById(R.id.tv_badge);
        }
    }
}


