package com.example.snoredetector;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class CategorySettingsActivity extends AppCompatActivity {
    
    private static final String TAG = "CategorySettings";
    
    private LinearLayout categoriesContainer;
    private Button saveButton;
    private Button selectAllButton;
    private Button deselectAllButton;
    private TextView selectedCountText;
    
    private List<CategoryItem> categoryItems = new ArrayList<>();
    private SharedPreferences sharedPreferences;
    
    // 类别分组定义
    private static class CategoryGroup {
        String name;
        List<String> categories;
        
        CategoryGroup(String name, String... categories) {
            this.name = name;
            this.categories = Arrays.asList(categories);
        }
    }
    
    private static final List<CategoryGroup> CATEGORY_GROUPS = Arrays.asList(
        new CategoryGroup("人声类", "Speech", "Singing", "Laughter", "Crying", "Baby cry", 
            "Infant cry", "Cough", "Sneeze", "Snoring", "Whispering"),
        new CategoryGroup("音乐类", "Music"),
        new CategoryGroup("动物类", "Dog", "Bark", "Cat", "Meow", "Bird", "Chicken"),
        new CategoryGroup("警报/通知类", "Alarm", "Siren", "Alarm clock", "Doorbell", 
            "Ringtone", "Telephone", "Beep", "Horn"),
        new CategoryGroup("危险/异常声音类", "Glass", "Breaking", "Explosion", "Bang", "Fire"),
        new CategoryGroup("家居/日常类", "Door", "Knock", "Tap", "Clicking", "Keys jangling",
            "Water", "Running water", "Drip"),
        new CategoryGroup("交通/车辆类", "Vehicle", "Car", "Engine", "Motorcycle", "Train", "Aircraft"),
        new CategoryGroup("天气/自然类", "Rain", "Thunder", "Wind")
    );
    
    private static class CategoryItem {
        String category;
        CheckBox checkBox;
        
        CategoryItem(String category, CheckBox checkBox) {
            this.category = category;
            this.checkBox = checkBox;
        }
    }
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_category_settings);
        
        sharedPreferences = getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE);
        
        initViews();
        loadSavedCategories();
        updateSelectedCount();
    }
    
    private void initViews() {
        categoriesContainer = findViewById(R.id.categories_container);
        saveButton = findViewById(R.id.save_button);
        selectAllButton = findViewById(R.id.select_all_button);
        deselectAllButton = findViewById(R.id.deselect_all_button);
        selectedCountText = findViewById(R.id.selected_count_text);
        
        // 创建分组和复选框
        createCategoryCheckboxes();
        
        // 设置按钮监听器
        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveCategories();
            }
        });
        
        selectAllButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectAll(true);
            }
        });
        
        deselectAllButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectAll(false);
            }
        });

        Button btnOpenLlm = findViewById(R.id.btn_open_llm_settings);
        if (btnOpenLlm != null) {
            btnOpenLlm.setOnClickListener(v -> {
                android.content.Intent intent = new android.content.Intent(CategorySettingsActivity.this, LLMSettingsActivity.class);
                startActivity(intent);
            });
        }
    }
    
    private void createCategoryCheckboxes() {
        for (CategoryGroup group : CATEGORY_GROUPS) {
            // 添加分组标题
            TextView groupTitle = new TextView(this);
            groupTitle.setText(group.name + " (" + group.categories.size() + "个)");
            groupTitle.setTextSize(16);
            groupTitle.setTextColor(getResources().getColor(android.R.color.holo_blue_dark));
            groupTitle.setPadding(0, 24, 0, 8);
            categoriesContainer.addView(groupTitle);
            
            // 添加该分组的所有类别
            for (String category : group.categories) {
                CheckBox checkBox = new CheckBox(this);
                checkBox.setText(category);
                checkBox.setTextSize(14);
                checkBox.setPadding(32, 8, 0, 8);
                
                // 添加监听器以更新计数
                checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> updateSelectedCount());
                
                categoriesContainer.addView(checkBox);
                categoryItems.add(new CategoryItem(category, checkBox));
            }
        }
    }
    
    private void loadSavedCategories() {
        String savedCategories = sharedPreferences.getString(
            MainActivity.PREF_TARGET_CATEGORIES, 
            MainActivity.DEFAULT_TARGET_CATEGORIES
        );
        
        Set<String> selectedSet = new HashSet<>();
        if (savedCategories != null && !savedCategories.isEmpty()) {
            String[] categories = savedCategories.split(",");
            for (String category : categories) {
                selectedSet.add(category.trim());
            }
        }
        
        // 根据保存的配置设置复选框状态
        for (CategoryItem item : categoryItems) {
            item.checkBox.setChecked(selectedSet.contains(item.category));
        }
    }
    
    private void saveCategories() {
        List<String> selectedCategories = new ArrayList<>();
        
        for (CategoryItem item : categoryItems) {
            if (item.checkBox.isChecked()) {
                selectedCategories.add(item.category);
            }
        }
        
        if (selectedCategories.isEmpty()) {
            Toast.makeText(this, "请至少选择一个类别", Toast.LENGTH_SHORT).show();
            return;
        }
        
        // 保存到 SharedPreferences
        String categoriesStr = android.text.TextUtils.join(",", selectedCategories);
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putString(MainActivity.PREF_TARGET_CATEGORIES, categoriesStr);
        editor.apply();
        
        // 只在服务正在运行时才通知重新加载（避免启动服务）
        if (isServiceRunning(AudioRecordingService.class)) {
            android.content.Intent reloadIntent = new android.content.Intent(this, AudioRecordingService.class);
            reloadIntent.setAction(AudioRecordingService.ACTION_RELOAD_CATEGORIES);
            startService(reloadIntent);
            
            Toast.makeText(this, 
                "已保存 " + selectedCategories.size() + " 个类别，已立即生效", 
                Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, 
                "已保存 " + selectedCategories.size() + " 个类别，下次录音时生效", 
                Toast.LENGTH_LONG).show();
        }
        
        // 返回主界面
        finish();
    }
    
    // 检查服务是否正在运行
    private boolean isServiceRunning(Class<?> serviceClass) {
        android.app.ActivityManager manager = (android.app.ActivityManager) getSystemService(android.content.Context.ACTIVITY_SERVICE);
        if (manager != null) {
            for (android.app.ActivityManager.RunningServiceInfo service : manager.getRunningServices(Integer.MAX_VALUE)) {
                if (serviceClass.getName().equals(service.service.getClassName())) {
                    return true;
                }
            }
        }
        return false;
    }
    
    private void selectAll(boolean select) {
        for (CategoryItem item : categoryItems) {
            item.checkBox.setChecked(select);
        }
        updateSelectedCount();
    }
    
    private void updateSelectedCount() {
        int count = 0;
        for (CategoryItem item : categoryItems) {
            if (item.checkBox.isChecked()) {
                count++;
            }
        }
        selectedCountText.setText("已选择: " + count + " / " + categoryItems.size());
    }
}
