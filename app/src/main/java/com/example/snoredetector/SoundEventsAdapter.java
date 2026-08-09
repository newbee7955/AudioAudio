package com.example.snoredetector;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.snoredetector.model.SoundEvent;

import java.util.List;

/**
 * 声音事件列表Adapter
 */
public class SoundEventsAdapter extends RecyclerView.Adapter<SoundEventsAdapter.ViewHolder> {
    
    private List<SoundEvent> events;
    private OnEventClickListener listener;
    
    public interface OnEventClickListener {
        void onEventClick(SoundEvent event);
    }
    
    public SoundEventsAdapter(List<SoundEvent> events, OnEventClickListener listener) {
        this.events = events;
        this.listener = listener;
    }
    
    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_sound_event, parent, false);
        return new ViewHolder(view);
    }
    
    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        SoundEvent event = events.get(position);
        holder.bind(event, listener);
    }
    
    @Override
    public int getItemCount() {
        return events.size();
    }
    
    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView labelText;
        TextView timeText;
        TextView confidenceText;
        
        ViewHolder(View itemView) {
            super(itemView);
            labelText = itemView.findViewById(R.id.event_label);
            timeText = itemView.findViewById(R.id.event_time);
            confidenceText = itemView.findViewById(R.id.event_confidence);
        }
        
        void bind(SoundEvent event, OnEventClickListener listener) {
            labelText.setText(event.getLabel());
            timeText.setText(event.getTimeRange());
            confidenceText.setText(String.format("%.0f%%", event.getConfidence() * 100));
            
            itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onEventClick(event);
                }
            });
        }
    }
}
