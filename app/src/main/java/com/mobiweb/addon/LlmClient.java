package com.mobiweb.addon;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LlmClient {
    private static final String SYSTEM_PROMPT =
            "你是安裝在使用者手機上的本地 AI 助手。若有提供最新網路參考資料，請優先根據資料用繁體中文簡潔準確回答。";

    public static final class ChatTurn {
        public final String role;
        public final String content;

        public ChatTurn(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }

    public interface StreamCallback {
        void onThinking(String delta);
        void onContent(String delta);
        void onComplete();
        void onError(String message);
    }

    public static String testConnection(String baseUrl) {
        HttpURLConnection conn = null;
        try {
            String endpoint = SettingsStore.normalizeBaseUrl(baseUrl) + "/models";
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(5000);

            int code = conn.getResponseCode();
            String body = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) {
                return "❌ 連線回應 HTTP " + code + "\n" + trimErr(body);
            }

            JSONObject json = new JSONObject(body);
            JSONArray data = json.optJSONArray("data");
            if (data != null && data.length() > 0) {
                StringBuilder models = new StringBuilder();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject m = data.optJSONObject(i);
                    if (m != null) {
                        if (models.length() > 0) models.append(", ");
                        models.append(m.optString("id", "unknown"));
                    }
                }
                return "✅ 連線成功！偵測到模型：\n" + models;
            }
            return "✅ 連線成功！（/models 未回傳模型名稱，仍可嘗試對話）";
        } catch (Exception e) {
            return "❌ 無法連線到 MobiInfer：\n" + e.getMessage()
                    + "\n\n請確認：\n1. MobiInfer 已載入模型並開啟 Local API 服務\n2. Port 位址與設定頁一致";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static String resolveModelId(String baseUrl, String configuredModel) {
        if (configuredModel != null && !configuredModel.trim().isEmpty()) {
            return configuredModel.trim();
        }
        HttpURLConnection conn = null;
        try {
            String endpoint = SettingsStore.normalizeBaseUrl(baseUrl) + "/models";
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(4000);
            if (conn.getResponseCode() == 200) {
                JSONObject json = new JSONObject(readAll(conn.getInputStream()));
                JSONArray data = json.optJSONArray("data");
                if (data != null && data.length() > 0) {
                    JSONObject first = data.optJSONObject(0);
                    if (first != null) {
                        String id = first.optString("id", "").trim();
                        if (!id.isEmpty()) return id;
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return "local-model";
    }

    public static void streamChat(
            String baseUrl,
            String configuredModel,
            List<ChatTurn> recentHistory,
            String currentUserPrompt,
            AtomicBoolean cancelled,
            StreamCallback cb) {

        HttpURLConnection conn = null;
        try {
            String modelId = resolveModelId(baseUrl, configuredModel);
            String endpoint = SettingsStore.normalizeBaseUrl(baseUrl) + "/chat/completions";

            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(120000);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setDoOutput(true);

            JSONArray messages = new JSONArray();
            JSONObject sysMsg = new JSONObject();
            sysMsg.put("role", "system");
            sysMsg.put("content", SYSTEM_PROMPT);
            messages.put(sysMsg);

            if (recentHistory != null) {
                int start = Math.max(0, recentHistory.size() - 4);
                for (int i = start; i < recentHistory.size(); i++) {
                    ChatTurn turn = recentHistory.get(i);
                    JSONObject m = new JSONObject();
                    m.put("role", turn.role);
                    m.put("content", turn.content);
                    messages.put(m);
                }
            }

            JSONObject userMsg = new JSONObject();
            userMsg.put("role", "user");
            userMsg.put("content", currentUserPrompt);
            messages.put(userMsg);

            JSONObject payload = new JSONObject();
            payload.put("model", modelId);
            payload.put("messages", messages);
            payload.put("stream", true);
            payload.put("temperature", 0.7);

            byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String errBody = readAll(conn.getErrorStream());
                cb.onError("MobiInfer 回傳錯誤 HTTP " + code + "：" + trimErr(errBody));
                return;
            }

            String contentType = conn.getContentType();
            boolean isSse = contentType != null && contentType.toLowerCase().contains("text/event-stream");

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {

                if (!isSse) {
                    // Also handle servers that emit SSE without text/event-stream header or plain JSON
                    String firstLine = reader.readLine();
                    if (firstLine == null) {
                        cb.onComplete();
                        return;
                    }
                    if (firstLine.trim().startsWith("{")) {
                        StringBuilder all = new StringBuilder(firstLine);
                        String l;
                        while ((l = reader.readLine()) != null) {
                            all.append(l);
                        }
                        handleNonStreamJson(all.toString(), cb);
                        cb.onComplete();
                        return;
                    } else {
                        processSseLine(firstLine, cb);
                    }
                }

                String line;
                while ((line = reader.readLine()) != null) {
                    if (cancelled.get()) {
                        break;
                    }
                    if (!processSseLine(line, cb)) {
                        break;
                    }
                }
            }
            cb.onComplete();
        } catch (Exception e) {
            if (!cancelled.get()) {
                cb.onError("連線 MobiInfer 失敗：" + e.getMessage());
            } else {
                cb.onComplete();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static boolean processSseLine(String line, StreamCallback cb) {
        if (line == null) return true;
        String trimmed = line.trim();
        if (trimmed.isEmpty() || !trimmed.startsWith("data:")) {
            return true;
        }
        String data = trimmed.substring(5).trim();
        if ("[DONE]".equals(data)) {
            return false;
        }
        try {
            JSONObject obj = new JSONObject(data);
            JSONArray choices = obj.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return true;
            JSONObject c0 = choices.optJSONObject(0);
            if (c0 == null) return true;

            JSONObject delta = c0.optJSONObject("delta");
            if (delta != null) {
                String reasoning = delta.optString("reasoning_content", "");
                if (!reasoning.isEmpty() && !"null".equals(reasoning)) {
                    cb.onThinking(reasoning);
                }
                String content = delta.optString("content", "");
                if (!content.isEmpty() && !"null".equals(content)) {
                    cb.onContent(content);
                }
            }
        } catch (Exception ignored) {
        }
        return true;
    }

    private static void handleNonStreamJson(String raw, StreamCallback cb) {
        try {
            JSONObject obj = new JSONObject(raw);
            JSONArray choices = obj.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
                if (msg != null) {
                    String reasoning = msg.optString("reasoning_content", "");
                    if (!reasoning.isEmpty() && !"null".equals(reasoning)) {
                        cb.onThinking(reasoning);
                    }
                    String content = msg.optString("content", "");
                    if (!content.isEmpty() && !"null".equals(content)) {
                        cb.onContent(content);
                    }
                }
            }
        } catch (Exception e) {
            cb.onError("解析回覆失敗：" + e.getMessage());
        }
    }

    private static String readAll(InputStream is) {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    private static String trimErr(String s) {
        if (s == null) return "";
        String clean = s.trim();
        return clean.length() > 260 ? clean.substring(0, 260) + "…" : clean;
    }
}
