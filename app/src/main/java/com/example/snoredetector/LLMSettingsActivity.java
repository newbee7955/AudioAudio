package com.example.snoredetector;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButton;

public class LLMSettingsActivity extends AppCompatActivity {

    private RadioGroup rgProvider;
    private RadioButton rbOpenAI, rbGemini, rbLocal;
    private EditText etBaseUrl, etApiKey, etModelName;
    private MaterialButton btnTest, btnSave;

    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_llm_settings);

        Toolbar toolbar = findViewById(R.id.toolbar_llm);
        if (toolbar != null) {
            setSupportActionBar(toolbar);
            if (getSupportActionBar() != null) {
                getSupportActionBar().setTitle("🤖 多模态大模型配置");
                getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            }
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        prefs = getSharedPreferences(MultimodalAnalysisManager.PREF_NAME, Context.MODE_PRIVATE);

        rgProvider = findViewById(R.id.rg_provider);
        rbOpenAI = findViewById(R.id.rb_openai);
        rbGemini = findViewById(R.id.rb_gemini);
        rbLocal = findViewById(R.id.rb_local);

        etBaseUrl = findViewById(R.id.et_base_url);
        etApiKey = findViewById(R.id.et_api_key);
        etModelName = findViewById(R.id.et_model_name);

        btnTest = findViewById(R.id.btn_test_connection);
        btnSave = findViewById(R.id.btn_save_config);

        loadSavedConfig();

        btnTest.setOnClickListener(v -> performConnectionTest());
        btnSave.setOnClickListener(v -> saveConfig());
    }

    private void loadSavedConfig() {
        String provider = prefs.getString(MultimodalAnalysisManager.PREF_PROVIDER, MultimodalAnalysisManager.DEFAULT_PROVIDER);
        String baseUrl = prefs.getString(MultimodalAnalysisManager.PREF_BASE_URL, MultimodalAnalysisManager.DEFAULT_BASE_URL);
        String apiKey = prefs.getString(MultimodalAnalysisManager.PREF_API_KEY, "");
        String modelName = prefs.getString(MultimodalAnalysisManager.PREF_MODEL_NAME, MultimodalAnalysisManager.DEFAULT_MODEL);

        if ("gemini".equalsIgnoreCase(provider)) {
            rbGemini.setChecked(true);
        } else if ("local".equalsIgnoreCase(provider)) {
            rbLocal.setChecked(true);
        } else {
            rbOpenAI.setChecked(true);
        }

        etBaseUrl.setText(baseUrl);
        etApiKey.setText(apiKey);
        etModelName.setText(modelName);
    }

    private String getSelectedProvider() {
        int checkedId = rgProvider.getCheckedRadioButtonId();
        if (checkedId == R.id.rb_gemini) return "gemini";
        if (checkedId == R.id.rb_local) return "local";
        return "openai";
    }

    private void performConnectionTest() {
        String provider = getSelectedProvider();
        String baseUrl = etBaseUrl.getText().toString().trim();
        String apiKey = etApiKey.getText().toString().trim();
        String modelName = etModelName.getText().toString().trim();

        if ("local".equalsIgnoreCase(provider)) {
            Toast.makeText(this, "内置本地引擎无需测试网络 API", Toast.LENGTH_SHORT).show();
            return;
        }

        if (apiKey.isEmpty()) {
            Toast.makeText(this, "请先输入 API Key", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, "正在测试 API 连通性...", Toast.LENGTH_SHORT).show();
        MultimodalAnalysisManager.getInstance(this).testConnection(provider, baseUrl, apiKey, modelName, new MultimodalAnalysisManager.AnalysisCallback() {
            @Override
            public void onSuccess(String resultMarkdown) {
                new AlertDialog.Builder(LLMSettingsActivity.this)
                        .setTitle("连接结果")
                        .setMessage(resultMarkdown)
                        .setPositiveButton("确定", null)
                        .show();
            }

            @Override
            public void onError(String errorMessage) {
                new AlertDialog.Builder(LLMSettingsActivity.this)
                        .setTitle("连接失败")
                        .setMessage(errorMessage)
                        .setPositiveButton("确定", null)
                        .show();
            }
        });
    }

    private void saveConfig() {
        String provider = getSelectedProvider();
        String baseUrl = etBaseUrl.getText().toString().trim();
        String apiKey = etApiKey.getText().toString().trim();
        String modelName = etModelName.getText().toString().trim();

        prefs.edit()
                .putString(MultimodalAnalysisManager.PREF_PROVIDER, provider)
                .putString(MultimodalAnalysisManager.PREF_BASE_URL, baseUrl)
                .putString(MultimodalAnalysisManager.PREF_API_KEY, apiKey)
                .putString(MultimodalAnalysisManager.PREF_MODEL_NAME, modelName)
                .apply();

        Toast.makeText(this, "✅ 大模型配置已成功保存！", Toast.LENGTH_SHORT).show();
        finish();
    }
}
