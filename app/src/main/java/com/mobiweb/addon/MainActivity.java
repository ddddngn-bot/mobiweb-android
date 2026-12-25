package com.mobiweb.addon;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {

    private SettingsStore settings;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<LlmClient.ChatTurn> history = new ArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private AtomicBoolean currentCancel = new AtomicBoolean(false);

    private LinearLayout chatContainer;
    private ScrollView chatScroll;
    private EditText inputEdit;
    private Button sendBtn;
    private Switch webSwitch;

    private boolean isDark;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = new SettingsStore(this);
        isDark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;

        buildUi();
        addWelcomeHint();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        currentCancel.set(true);
        executor.shutdownNow();
    }

    private void buildUi() {
        int bgColor = isDark ? Color.parseColor("#121212") : Color.parseColor("#F5F7FA");
        int barColor = isDark ? Color.parseColor("#1E1E1E") : Color.parseColor("#1A73E8");
        int inputBarColor = isDark ? Color.parseColor("#1E1E1E") : Color.WHITE;
        int textColor = isDark ? Color.parseColor("#ECECEC") : Color.parseColor("#1F1F1F");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bgColor);

        // Top Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setBackgroundColor(barColor);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(14), dp(10), dp(10), dp(10));

        TextView title = new TextView(this);
        title.setText("MobiWeb");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(title, titleLp);

        webSwitch = new Switch(this);
        webSwitch.setText("聯網 ");
        webSwitch.setTextColor(Color.WHITE);
        webSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        webSwitch.setChecked(settings.isWebEnabled());
        webSwitch.setOnCheckedChangeListener((b, checked) -> settings.setWebEnabled(checked));
        topBar.addView(webSwitch);

        Button clearBtn = makeTopButton("清空");
        clearBtn.setOnClickListener(v -> clearChat());
        topBar.addView(clearBtn);

        Button settingsBtn = makeTopButton("設定");
        settingsBtn.setOnClickListener(v -> showSettingsDialog());
        topBar.addView(settingsBtn);

        root.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Scrollable chat area
        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(true);
        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatContainer.setPadding(dp(12), dp(12), dp(12), dp(16));
        chatScroll.addView(chatContainer, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        root.addView(chatScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom input bar
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(inputBarColor);
        bottomBar.setGravity(Gravity.BOTTOM);
        bottomBar.setPadding(dp(10), dp(8), dp(10), dp(10));

        inputEdit = new EditText(this);
        inputEdit.setHint("輸入問題，自動聯網問 MobiInfer…");
        inputEdit.setHintTextColor(isDark ? Color.parseColor("#888888") : Color.parseColor("#888888"));
        inputEdit.setTextColor(textColor);
        inputEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        inputEdit.setMaxLines(4);
        inputEdit.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable editBg = new GradientDrawable();
        editBg.setColor(isDark ? Color.parseColor("#2A2A2A") : Color.parseColor("#F0F2F5"));
        editBg.setCornerRadius(dp(18));
        inputEdit.setBackground(editBg);

        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        editLp.rightMargin = dp(8);
        bottomBar.addView(inputEdit, editLp);

        sendBtn = new Button(this);
        sendBtn.setText("送出");
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setAllCaps(false);
        sendBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        styleSendButton(false);
        sendBtn.setOnClickListener(v -> onSendClicked());
        bottomBar.addView(sendBtn, new LinearLayout.LayoutParams(dp(72), dp(44)));

        root.addView(bottomBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private Button makeTopButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        b.setPadding(dp(10), dp(4), dp(10), dp(4));
        return b;
    }

    private void styleSendButton(boolean isRunning) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(22));
        bg.setColor(isRunning ? Color.parseColor("#D93025") : Color.parseColor("#1A73E8"));
        sendBtn.setBackground(bg);
        sendBtn.setText(isRunning ? "停止" : "送出");
    }

    private void addWelcomeHint() {
        String engineHint = settings.getTavilyKey().isEmpty()
                ? "免 Key 內建搜尋（可在「設定」選填 Tavily Key 更穩）"
                : "Tavily 搜尋引擎";
        TextView hint = new TextView(this);
        hint.setText("MobiInfer 極簡聯網外掛已就緒\n"
                + "• 推理後端：" + settings.getBaseUrl() + "\n"
                + "• 搜尋引擎：" + engineHint + "\n"
                + "• 備用招式：在 MobiInfer 原生輸入框選取文字 → 點「聯網補強」可原地插入資料");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setTextColor(isDark ? Color.parseColor("#AAAAAA") : Color.parseColor("#5F6368"));
        hint.setPadding(dp(12), dp(10), dp(12), dp(10));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(isDark ? Color.parseColor("#1D2228") : Color.parseColor("#E8F0FE"));
        cardBg.setCornerRadius(dp(12));
        hint.setBackground(cardBg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        chatContainer.addView(hint, lp);
    }

    private void clearChat() {
        if (running.get()) {
            currentCancel.set(true);
        }
        history.clear();
        chatContainer.removeAllViews();
        addWelcomeHint();
    }

    private void onSendClicked() {
        if (running.get()) {
            currentCancel.set(true);
            return;
        }
        String question = inputEdit.getText().toString().trim();
        if (question.isEmpty()) {
            return;
        }
        inputEdit.setText("");
        startTurn(question);
    }

    private void startTurn(String question) {
        addUserBubble(question);

        final LinearLayout aiCard = addAssistantCard();
        final TextView statusView = (TextView) aiCard.getChildAt(0);
        final TextView thinkView = (TextView) aiCard.getChildAt(1);
        final TextView answerView = (TextView) aiCard.getChildAt(2);
        final LinearLayout actionsRow = (LinearLayout) aiCard.getChildAt(3);

        running.set(true);
        currentCancel = new AtomicBoolean(false);
        final AtomicBoolean cancelToken = currentCancel;
        styleSendButton(true);

        final boolean useWeb = settings.isWebEnabled();
        final String baseUrl = settings.getBaseUrl();
        final String modelId = settings.getModelId();
        final String tavilyKey = settings.getTavilyKey();
        final int maxResults = settings.getMaxResults();
        final List<LlmClient.ChatTurn> historySnapshot = new ArrayList<>(history);

        executor.execute(() -> {
            String promptToSend = question;
            WebSearcher.SearchOutput searchOutput = null;

            if (useWeb) {
                ui.post(() -> statusView.setText("🔍 正在上網搜尋最新資料…"));
                searchOutput = WebSearcher.search(question, tavilyKey, maxResults);
                if (cancelToken.get()) {
                    finishRun(statusView, "已停止");
                    return;
                }
                if (searchOutput.hasContent()) {
                    promptToSend = WebSearcher.buildAugmentedPrompt(question, searchOutput);
                    final WebSearcher.SearchOutput finalOut = searchOutput;
                    ui.post(() -> statusView.setText(formatSourcesSummary(finalOut)));
                } else {
                    final String err = searchOutput.error != null ? searchOutput.error : "無結果";
                    ui.post(() -> statusView.setText("⚠️ 搜尋未取到資料（" + err + "），改由本地模型直接回答…"));
                }
            } else {
                ui.post(() -> statusView.setText("⚡ 離線模式，正在詢問 MobiInfer…"));
            }

            final String finalPrompt = promptToSend;
            final StringBuilder thinkBuf = new StringBuilder();
            final StringBuilder answerBuf = new StringBuilder();

            LlmClient.streamChat(baseUrl, modelId, historySnapshot, finalPrompt, cancelToken,
                    new LlmClient.StreamCallback() {
                        @Override
                        public void onThinking(String delta) {
                            thinkBuf.append(delta);
                            final String text = "💭 思考過程：\n" + thinkBuf;
                            ui.post(() -> {
                                thinkView.setVisibility(View.VISIBLE);
                                thinkView.setText(text);
                                scrollToBottom();
                            });
                        }

                        @Override
                        public void onContent(String delta) {
                            answerBuf.append(delta);
                            final String text = answerBuf.toString();
                            ui.post(() -> {
                                answerView.setVisibility(View.VISIBLE);
                                answerView.setText(text);
                                scrollToBottom();
                            });
                        }

                        @Override
                        public void onComplete() {
                            ui.post(() -> {
                                running.set(false);
                                styleSendButton(false);
                                String ans = answerBuf.toString().trim();
                                if (!ans.isEmpty()) {
                                    history.add(new LlmClient.ChatTurn("user", question));
                                    history.add(new LlmClient.ChatTurn("assistant", ans));
                                    addCopyButton(actionsRow, "複製回覆", ans);
                                } else if (thinkBuf.length() == 0 && !cancelToken.get()) {
                                    answerView.setVisibility(View.VISIBLE);
                                    answerView.setText("（未收到模型輸出）");
                                }
                                scrollToBottom();
                            });
                        }

                        @Override
                        public void onError(String message) {
                            ui.post(() -> {
                                running.set(false);
                                styleSendButton(false);
                                answerView.setVisibility(View.VISIBLE);
                                answerView.setText("❌ " + message
                                        + "\n\n提示：請先開啟 MobiInfer 並啟用 Local API 服務，"
                                        + "或直接點下方按鈕複製已搜好的聯網提問，貼回 MobiInfer 原生介面！");
                                addCopyButton(actionsRow, "📋 複製聯網提問（貼回 MobiInfer）", finalPrompt);
                                scrollToBottom();
                            });
                        }
                    });
        });
    }

    private void finishRun(TextView statusView, String msg) {
        ui.post(() -> {
            running.set(false);
            styleSendButton(false);
            statusView.setText(msg);
        });
    }

    private String formatSourcesSummary(WebSearcher.SearchOutput out) {
        StringBuilder sb = new StringBuilder();
        sb.append("📚 已透過 ").append(out.engine).append(" 取得 ")
                .append(out.items.size()).append(" 筆資料，MobiInfer 生成中：");
        for (int i = 0; i < out.items.size(); i++) {
            sb.append("\n  ").append(i + 1).append(". ").append(out.items.get(i).title);
        }
        return sb.toString();
    }

    private void addUserBubble(String text) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1A73E8"));
        bg.setCornerRadius(dp(16));
        tv.setBackground(bg);

        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tvLp.leftMargin = dp(48);
        row.addView(tv, tvLp);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(10);
        chatContainer.addView(row, rowLp);
        scrollToBottom();
    }

    private LinearLayout addAssistantCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(isDark ? Color.parseColor("#1E1E1E") : Color.WHITE);
        bg.setCornerRadius(dp(14));
        card.setBackground(bg);

        TextView statusView = new TextView(this);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusView.setTextColor(isDark ? Color.parseColor("#8AB4F8") : Color.parseColor("#1A73E8"));
        card.addView(statusView);

        TextView thinkView = new TextView(this);
        thinkView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        thinkView.setTextColor(isDark ? Color.parseColor("#9AA0A6") : Color.parseColor("#5F6368"));
        thinkView.setPadding(0, dp(6), 0, dp(4));
        thinkView.setVisibility(View.GONE);
        thinkView.setTextIsSelectable(true);
        card.addView(thinkView);

        TextView answerView = new TextView(this);
        answerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        answerView.setTextColor(isDark ? Color.parseColor("#ECECEC") : Color.parseColor("#1F1F1F"));
        answerView.setLineSpacing(dp(3), 1.0f);
        answerView.setPadding(0, dp(6), 0, 0);
        answerView.setVisibility(View.GONE);
        answerView.setTextIsSelectable(true);
        card.addView(answerView);

        LinearLayout actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setPadding(0, dp(6), 0, 0);
        card.addView(actionsRow);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        chatContainer.addView(card, lp);
        scrollToBottom();
        return card;
    }

    private void addCopyButton(LinearLayout actionsRow, String label, String textToCopy) {
        actionsRow.removeAllViews();
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setTextColor(isDark ? Color.parseColor("#8AB4F8") : Color.parseColor("#1A73E8"));
        btn.setBackgroundColor(Color.TRANSPARENT);
        btn.setPadding(dp(4), dp(2), dp(8), dp(2));
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("MobiWeb", textToCopy));
                Toast.makeText(this, "已複製到剪貼簿", Toast.LENGTH_SHORT).show();
            }
        });
        actionsRow.addView(btn);
    }

    private void showSettingsDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(14), dp(20), dp(6));

        EditText urlEdit = addSettingField(form, "MobiInfer Local API 位址",
                settings.getBaseUrl(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText modelEdit = addSettingField(form, "模型 ID（留空＝自動偵測）",
                settings.getModelId(), InputType.TYPE_CLASS_TEXT);
        EditText tavilyEdit = addSettingField(form, "Tavily API Key（選填，留空走免費免 Key 搜尋）",
                settings.getTavilyKey(), InputType.TYPE_CLASS_TEXT);
        EditText countEdit = addSettingField(form, "搜尋筆數（1～5，建議 3 速度最快）",
                String.valueOf(settings.getMaxResults()), InputType.TYPE_CLASS_NUMBER);

        TextView testResult = new TextView(this);
        testResult.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        testResult.setPadding(0, dp(6), 0, 0);
        form.addView(testResult);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("MobiWeb 設定")
                .setView(form)
                .setPositiveButton("儲存", (d, w) -> {
                    settings.setBaseUrl(urlEdit.getText().toString());
                    settings.setModelId(modelEdit.getText().toString());
                    settings.setTavilyKey(tavilyEdit.getText().toString());
                    try {
                        settings.setMaxResults(Integer.parseInt(countEdit.getText().toString().trim()));
                    } catch (Exception ignored) {
                    }
                    Toast.makeText(this, "設定已儲存", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("測試連線", null)
                .setNegativeButton("取消", null)
                .create();

        dialog.setOnShowListener(d -> {
            Button testBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            testBtn.setOnClickListener(v -> {
                String testUrl = urlEdit.getText().toString();
                testResult.setText("⏳ 正在測試連線…");
                executor.execute(() -> {
                    String res = LlmClient.testConnection(testUrl);
                    ui.post(() -> testResult.setText(res));
                });
            });
        });
        dialog.show();
    }

    private EditText addSettingField(LinearLayout parent, String label, String value, int inputType) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(0, dp(8), 0, dp(2));
        parent.addView(tv);

        EditText et = new EditText(this);
        et.setText(value);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        parent.addView(et);
        return et;
    }

    private void scrollToBottom() {
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
