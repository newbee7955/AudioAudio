package com.example.snoredetector;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.snoredetector.model.ImportedAudioAnalysis;

import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;

/**
 * 导入音频历史记录Adapter
 */
public class ImportedAudioHistoryAdapter extends RecyclerView.Adapter<ImportedAudioHistoryAdapter.ViewHolder> {
    
    private List<ImportedAudioAnalysis> analysisList;
    private OnItemClickListener listener;
    
    public interface OnItemClickListener {
        void onItemClick(ImportedAudioAnalysis analysis);
        void onDeleteClick(ImportedAudioAnalysis analysis, int position);
    }
    
    public ImportedAudioHistoryAdapter(List<ImportedAudioAnalysis> analysisList, OnItemClickListener listener) {
        this.analysisList = analysisList;
        this.listener = listener;
    }
    
    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_imported_audio_history, parent, false);
        return new ViewHolder(view);
    }
    
    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ImportedAudioAnalysis analysis = analysisList.get(position);
        holder.bind(analysis, position, listener);
    }
    
    @Override
    public int getItemCount() {
        return analysisList.size();
    }
    
    public void removeItem(int position) {
        if (position >= 0 && position < analysisList.size()) {
            analysisList.remove(position);
            notifyItemRemoved(position);
            notifyItemRangeChanged(position, analysisList.size());
        }
    }
    
    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView fileNameText;
        TextView durationText;
        TextView eventsCountText;
        ImageButton deleteButton;
        
        ViewHolder(View itemView) {
            super(itemView);
            fileNameText = itemView.findViewById(R.id.file_name_text);
            durationText = itemView.findViewById(R.id.duration_text);
            eventsCountText = itemView.findViewById(R.id.events_count_text);
            deleteButton = itemView.findViewById(R.id.delete_button);
        }
        
        void bind(ImportedAudioAnalysis analysis, int position, OnItemClickListener listener) {
            fileNameText.setText(analysis.getAudioFileName());
            durationText.setText("时长: " + analysis.getFormattedDuration());
            eventsCountText.setText(analysis.getTotalEvents() + " 个事件");
            
            itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onItemClick(analysis);
                }
            });
            
            deleteButton.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onDeleteClick(analysis, position);
                }
            });
        }
    }
}
