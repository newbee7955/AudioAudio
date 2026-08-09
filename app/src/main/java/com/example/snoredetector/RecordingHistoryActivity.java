package com.example.snoredetector;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.snoredetector.model.RecordingTask;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import java.util.Comparator;

public class RecordingHistoryActivity extends AppCompatActivity {
    private TaskManager taskManager;
    private RecyclerView rvHistory;
    private TaskAdapter adapter;
    private Button btnBatchDelete;
    private LinearLayout batchDeleteBar;
    private Button btnCancelBatch;
    private Button btnDeleteSelected;
    private boolean isBatchMode = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setContentView(R.layout.activity_recording_history);

            Toolbar toolbar = findViewById(R.id.toolbar);
            if (toolbar != null) {
                setSupportActionBar(toolbar);
                if (getSupportActionBar() != null) {
                    getSupportActionBar().setTitle("监测历史");
                    getSupportActionBar().setDisplayHomeAsUpEnabled(true);
                }
                toolbar.setNavigationOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        finish();
                    }
                });
            }

            taskManager = TaskManager.getInstance(this);
            rvHistory = findViewById(R.id.rvHistory);
            if (rvHistory != null) {
                rvHistory.setLayoutManager(new LinearLayoutManager(this));
                loadHistory();
            }
            
            // 批量删除按钮
            btnBatchDelete = findViewById(R.id.btnBatchDelete);
            batchDeleteBar = findViewById(R.id.batchDeleteBar);
            btnCancelBatch = findViewById(R.id.btnCancelBatch);
            btnDeleteSelected = findViewById(R.id.btnDeleteSelected);
            
            btnBatchDelete.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    enterBatchMode();
                }
            });
            
            btnCancelBatch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    exitBatchMode();
                }
            });
            
            btnDeleteSelected.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    deleteSelectedTasks();
                }
            });
        } catch (Exception e) {
            android.util.Log.e("RecordingHistory", "Error in onCreate", e);
            Toast.makeText(this, "加载失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void loadHistory() {
        List<RecordingTask> tasks = new ArrayList<>(taskManager.getAllTasks());
        // 按时间倒序排列（最新的在最上面）
        Collections.sort(tasks, new Comparator<RecordingTask>() {
            @Override
            public int compare(RecordingTask t1, RecordingTask t2) {
                if (t1.getStartTime() == null || t2.getStartTime() == null) return 0;
                return t2.getStartTime().compareTo(t1.getStartTime());
            }
        });
        
        adapter = new TaskAdapter(tasks);
        rvHistory.setAdapter(adapter);
    }

    private class TaskAdapter extends RecyclerView.Adapter<TaskAdapter.ViewHolder> {
        private List<RecordingTask> tasks;
        private SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        private Set<Integer> selectedTaskIds = new HashSet<>();

        TaskAdapter(List<RecordingTask> tasks) {
            this.tasks = tasks;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_recording_task, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            final RecordingTask task = tasks.get(position);
            holder.tvTaskId.setText("监测任务 #" + task.getTaskId());
            holder.tvTaskTime.setText(task.getStartTime() != null ? sdf.format(task.getStartTime()) : "未知时间");
            
            int count = taskManager.getRecordingsForTask(task.getTaskId()).size();
            holder.tvRecordingCount.setText("录音数量: " + count);
            
            // 批量模式
            if (isBatchMode) {
                holder.checkboxTask.setVisibility(View.VISIBLE);
                holder.btnDelete.setVisibility(View.GONE);
                holder.checkboxTask.setChecked(selectedTaskIds.contains(task.getTaskId()));
                
                holder.checkboxTask.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (holder.checkboxTask.isChecked()) {
                            selectedTaskIds.add(task.getTaskId());
                        } else {
                            selectedTaskIds.remove(task.getTaskId());
                        }
                        updateDeleteButtonText();
                    }
                });
                
                holder.itemView.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        holder.checkboxTask.setChecked(!holder.checkboxTask.isChecked());
                        if (holder.checkboxTask.isChecked()) {
                            selectedTaskIds.add(task.getTaskId());
                        } else {
                            selectedTaskIds.remove(task.getTaskId());
                        }
                        updateDeleteButtonText();
                    }
                });
            } else {
                holder.checkboxTask.setVisibility(View.GONE);
                holder.btnDelete.setVisibility(View.VISIBLE);
                
                holder.itemView.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent intent = new Intent(RecordingHistoryActivity.this, TaskDetailActivity.class);
                        intent.putExtra("task_id", task.getTaskId());
                        startActivity(intent);
                    }
                });
                
                // 单个删除按钮
                holder.btnDelete.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showDeleteTaskDialog(task, position);
                    }
                });
            }
        }

        @Override
        public int getItemCount() {
            return tasks.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvTaskId, tvTaskTime, tvRecordingCount;
            CheckBox checkboxTask;
            Button btnDelete;

            ViewHolder(View itemView) {
                super(itemView);
                tvTaskId = itemView.findViewById(R.id.tvTaskId);
                tvTaskTime = itemView.findViewById(R.id.tvTaskTime);
                tvRecordingCount = itemView.findViewById(R.id.tvRecordingCount);
                checkboxTask = itemView.findViewById(R.id.checkboxTask);
                btnDelete = itemView.findViewById(R.id.btnDeleteTask);
            }
        }
    }
    
    /**
     * 显示删除任务确认对话框
     */
    private void showDeleteTaskDialog(final RecordingTask task, final int position) {
        int recordingCount = taskManager.getRecordingsForTask(task.getTaskId()).size();
        
        new AlertDialog.Builder(this)
            .setTitle("删除任务")
            .setMessage("确定要删除任务 #" + task.getTaskId() + " 及其所有 " + recordingCount + " 条录音吗？\n\n此操作不可恢复！")
            .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    deleteTask(task, position);
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }
    
    /**
     * 执行删除任务
     */
    private void deleteTask(RecordingTask task, int position) {
        boolean success = taskManager.deleteTask(task.getTaskId());
        if (success) {
            adapter.tasks.remove(position);
            adapter.notifyItemRemoved(position);
            adapter.notifyItemRangeChanged(position, adapter.tasks.size());
            Toast.makeText(this, "任务已删除", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "删除失败", Toast.LENGTH_SHORT).show();
        }
    }
    
    /**
     * 进入批量删除模式
     */
    private void enterBatchMode() {
        isBatchMode = true;
        btnBatchDelete.setVisibility(View.GONE);
        batchDeleteBar.setVisibility(View.VISIBLE);
        adapter.selectedTaskIds.clear();
        adapter.notifyDataSetChanged();
        updateDeleteButtonText();
    }
    
    /**
     * 退出批量删除模式
     */
    private void exitBatchMode() {
        isBatchMode = false;
        btnBatchDelete.setVisibility(View.VISIBLE);
        batchDeleteBar.setVisibility(View.GONE);
        adapter.selectedTaskIds.clear();
        adapter.notifyDataSetChanged();
    }
    
    /**
     * 更新删除按钮文字
     */
    private void updateDeleteButtonText() {
        int count = adapter.selectedTaskIds.size();
        if (count > 0) {
            btnDeleteSelected.setText("删除选中 (" + count + ")");
            btnDeleteSelected.setEnabled(true);
        } else {
            btnDeleteSelected.setText("删除选中");
            btnDeleteSelected.setEnabled(false);
        }
    }
    
    /**
     * 删除选中的任务
     */
    private void deleteSelectedTasks() {
        final Set<Integer> taskIds = new HashSet<>(adapter.selectedTaskIds);
        if (taskIds.isEmpty()) {
            Toast.makeText(this, "请选择要删除的任务", Toast.LENGTH_SHORT).show();
            return;
        }
        
        // 计算总录音数
        int totalRecordings = 0;
        for (int taskId : taskIds) {
            totalRecordings += taskManager.getRecordingsForTask(taskId).size();
        }
        
        final int finalTotalRecordings = totalRecordings;
        new AlertDialog.Builder(this)
            .setTitle("批量删除")
            .setMessage("确定要删除 " + taskIds.size() + " 个任务及其所有 " + finalTotalRecordings + " 条录音吗？\n\n此操作不可恢复！")
            .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    performBatchDelete(taskIds);
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }
    
    /**
     * 执行批量删除
     */
    private void performBatchDelete(Set<Integer> taskIds) {
        int successCount = 0;
        int failCount = 0;
        
        // 删除每个任务
        for (int taskId : taskIds) {
            if (taskManager.deleteTask(taskId)) {
                successCount++;
            } else {
                failCount++;
            }
        }
        
        // 从列表中移除已删除的任务
        List<RecordingTask> toRemove = new ArrayList<>();
        for (RecordingTask task : adapter.tasks) {
            if (taskIds.contains(task.getTaskId())) {
                toRemove.add(task);
            }
        }
        adapter.tasks.removeAll(toRemove);
        
        // 退出批量模式
        exitBatchMode();
        
        // 显示结果
        String message = "成功删除 " + successCount + " 个任务";
        if (failCount > 0) {
            message += ", " + failCount + " 个失败";
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}