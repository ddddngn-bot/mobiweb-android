package com.mobiweb.addon;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ProcessTextActivity extends Activity {

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        CharSequence selected = getIntent().getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        boolean readOnly = getIntent().getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false);

        if (selected == null || selected.toString().trim().isEmpty()) {
            finish();
            return;
        }

        final String query = selected.toString().trim();
        final SettingsStore settings = new SettingsStore(this);
        Toast.makeText(this, "🔍 正在聯網搜尋…", Toast.LENGTH_SHORT).show();

        executor.execute(() -> {
            WebSearcher.SearchOutput out = WebSearcher.search(
                    query, settings.getTavilyKey(), settings.getMaxResults());

            ui.post(() -> {
                if (out.hasContent()) {
                    String augmented = WebSearcher.buildAugmentedPrompt(query, out);
                    copyToClipboard(augmented);

                    if (!readOnly) {
                        Intent result = new Intent();
                        result.putExtra(Intent.EXTRA_PROCESS_TEXT, augmented);
                        setResult(RESULT_OK, result);
                        Toast.makeText(this,
                                "✅ 已透過 " + out.engine + " 補齊資料（已原地替換並複製）",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this,
                                "✅ 已透過 " + out.engine + " 搜完並複製到剪貼簿，請貼上送出",
                                Toast.LENGTH_LONG).show();
                    }
                } else {
                    Toast.makeText(this,
                            "⚠️ 搜尋未取得結果：" + (out.error != null ? out.error : "請稍後再試"),
                            Toast.LENGTH_LONG).show();
                }
                finish();
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("MobiWeb", text));
        }
    }
}
