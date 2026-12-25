package com.mobiweb.addon;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class WebSearcher {
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final int MAX_CONTEXT_CHARS = 1600;

    public static final class SearchItem {
        public final String title;
        public final String url;
        public final String snippet;

        public SearchItem(String title, String url, String snippet) {
            this.title = title;
            this.url = url;
            this.snippet = snippet;
        }
    }

    public static final class SearchOutput {
        public final String engine;
        public final String answer;
        public final List<SearchItem> items;
        public final String error;

        public SearchOutput(String engine, String answer, List<SearchItem> items, String error) {
            this.engine = engine;
            this.answer = answer;
            this.items = items;
            this.error = error;
        }

        public boolean hasContent() {
            return (answer != null && !answer.isEmpty()) || (items != null && !items.isEmpty());
        }
    }

    public static SearchOutput search(String query, String tavilyKey, int maxResults) {
        if (query == null || query.trim().isEmpty()) {
            return new SearchOutput("none", "", new ArrayList<>(), "搜尋問題為空");
        }
        String q = query.trim();
        int limit = Math.max(1, Math.min(5, maxResults));

        // 1. Prefer Tavily API if user configured an API key
        if (tavilyKey != null && !tavilyKey.trim().isEmpty()) {
            SearchOutput tavily = searchTavily(q, tavilyKey.trim(), limit);
            if (tavily.hasContent()) {
                return tavily;
            }
            // Fall back to keyless engines if Tavily fails
            SearchOutput fallback = searchKeyless(q, limit);
            if (fallback.hasContent()) {
                return fallback;
            }
            return tavily;
        }

        // 2. Default keyless path
        return searchKeyless(q, limit);
    }

    private static SearchOutput searchKeyless(String q, int limit) {
        StringBuilder errs = new StringBuilder();

        SearchOutput ddgHtml = searchDuckDuckGoHtml(q, limit);
        if (ddgHtml.hasContent()) {
            return ddgHtml;
        }
        if (ddgHtml.error != null) errs.append("DDG: ").append(ddgHtml.error).append("; ");

        SearchOutput ddgLite = searchDuckDuckGoLite(q, limit);
        if (ddgLite.hasContent()) {
            return ddgLite;
        }
        if (ddgLite.error != null) errs.append("DDG-Lite: ").append(ddgLite.error).append("; ");

        SearchOutput wikiZh = searchWikipedia(q, "zh", limit);
        if (wikiZh.hasContent()) {
            return wikiZh;
        }

        SearchOutput wikiEn = searchWikipedia(q, "en", limit);
        if (wikiEn.hasContent()) {
            return wikiEn;
        }

        return new SearchOutput("免 Key 搜尋", "", new ArrayList<>(),
                errs.length() > 0 ? errs.toString() : "未找到相關網頁結果");
    }

    private static SearchOutput searchTavily(String query, String apiKey, int maxResults) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://api.tavily.com/search");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setDoOutput(true);

            JSONObject body = new JSONObject();
            body.put("query", query);
            body.put("search_depth", "basic");
            body.put("max_results", maxResults);
            body.put("include_answer", true);

            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }

            int code = conn.getResponseCode();
            String resp = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (code < 200 || code >= 300) {
                return new SearchOutput("Tavily", "", new ArrayList<>(), "HTTP " + code);
            }

            JSONObject json = new JSONObject(resp);
            String answer = json.optString("answer", "").trim();
            JSONArray arr = json.optJSONArray("results");
            List<SearchItem> list = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length() && list.size() < maxResults; i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    String title = cleanText(item.optString("title", ""));
                    String link = item.optString("url", "").trim();
                    String content = cleanText(item.optString("content", ""));
                    if (content.length() > 380) {
                        content = content.substring(0, 380) + "…";
                    }
                    if (!title.isEmpty() || !content.isEmpty()) {
                        list.add(new SearchItem(title, link, content));
                    }
                }
            }
            return new SearchOutput("Tavily", answer, list, null);
        } catch (Exception e) {
            return new SearchOutput("Tavily", "", new ArrayList<>(), e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static SearchOutput searchDuckDuckGoHtml(String query, int maxResults) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://html.duckduckgo.com/html/");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept-Language", "zh-TW,zh;q=0.9,en;q=0.8");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            conn.setDoOutput(true);

            String form = "q=" + URLEncoder.encode(query, "UTF-8") + "&kl=wt-wt";
            try (OutputStream os = conn.getOutputStream()) {
                os.write(form.getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code != 200) {
                return new SearchOutput("DuckDuckGo", "", new ArrayList<>(), "HTTP " + code);
            }
            String html = readStream(conn.getInputStream());
            List<SearchItem> items = parseDdgHtml(html, maxResults);
            return new SearchOutput("DuckDuckGo", "", items, items.isEmpty() ? "無解析結果" : null);
        } catch (Exception e) {
            return new SearchOutput("DuckDuckGo", "", new ArrayList<>(), e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static List<SearchItem> parseDdgHtml(String html, int maxResults) {
        List<SearchItem> items = new ArrayList<>();
        if (html == null || html.isEmpty()) return items;

        Pattern titlePat = Pattern.compile(
                "<a[^>]*class=\"[^\"]*result__a[^\"]*\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        Pattern snippetPat = Pattern.compile(
                "<(?:a|div)[^>]*class=\"[^\"]*result__snippet[^\"]*\"[^>]*>(.*?)</(?:a|div)>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

        List<String> titles = new ArrayList<>();
        List<String> links = new ArrayList<>();
        Matcher tm = titlePat.matcher(html);
        while (tm.find() && titles.size() < maxResults + 2) {
            String href = decodeDdgHref(tm.group(1));
            String title = stripHtml(tm.group(2));
            if (!title.isEmpty()) {
                links.add(href);
                titles.add(title);
            }
        }

        List<String> snippets = new ArrayList<>();
        Matcher sm = snippetPat.matcher(html);
        while (sm.find() && snippets.size() < maxResults + 2) {
            snippets.add(stripHtml(sm.group(1)));
        }

        for (int i = 0; i < titles.size() && items.size() < maxResults; i++) {
            String snippet = i < snippets.size() ? snippets.get(i) : "";
            if (snippet.length() > 360) snippet = snippet.substring(0, 360) + "…";
            items.add(new SearchItem(titles.get(i), links.get(i), snippet));
        }
        return items;
    }

    private static SearchOutput searchDuckDuckGoLite(String query, int maxResults) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://lite.duckduckgo.com/lite/");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept-Language", "zh-TW,zh;q=0.9,en;q=0.8");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            conn.setDoOutput(true);

            String form = "q=" + URLEncoder.encode(query, "UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(form.getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code != 200) {
                return new SearchOutput("DDG-Lite", "", new ArrayList<>(), "HTTP " + code);
            }
            String html = readStream(conn.getInputStream());
            List<SearchItem> items = new ArrayList<>();

            Pattern linkPat = Pattern.compile(
                    "<a[^>]*class=['\"]result-link['\"][^>]*href=['\"]([^'\"]+)['\"][^>]*>(.*?)</a>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
            Pattern snipPat = Pattern.compile(
                    "<td[^>]*class=['\"]result-snippet['\"][^>]*>(.*?)</td>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

            List<String> titles = new ArrayList<>();
            List<String> links = new ArrayList<>();
            Matcher lm = linkPat.matcher(html);
            while (lm.find() && titles.size() < maxResults) {
                links.add(decodeDdgHref(lm.group(1)));
                titles.add(stripHtml(lm.group(2)));
            }

            List<String> snippets = new ArrayList<>();
            Matcher sm = snipPat.matcher(html);
            while (sm.find() && snippets.size() < maxResults) {
                snippets.add(stripHtml(sm.group(1)));
            }

            for (int i = 0; i < titles.size(); i++) {
                String snip = i < snippets.size() ? snippets.get(i) : "";
                if (snip.length() > 360) snip = snip.substring(0, 360) + "…";
                items.add(new SearchItem(titles.get(i), links.get(i), snip));
            }
            return new SearchOutput("DDG-Lite", "", items, items.isEmpty() ? "無解析結果" : null);
        } catch (Exception e) {
            return new SearchOutput("DDG-Lite", "", new ArrayList<>(), e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static SearchOutput searchWikipedia(String query, String lang, int maxResults) {
        HttpURLConnection conn = null;
        try {
            String apiUrl = "https://" + lang + ".wikipedia.org/w/api.php"
                    + "?action=query&list=search&format=json&utf8=1&srlimit=" + maxResults
                    + "&srsearch=" + URLEncoder.encode(query, "UTF-8");
            conn = (HttpURLConnection) new URL(apiUrl).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "MobiWebAddon/1.0 (Android)");

            if (conn.getResponseCode() != 200) {
                return new SearchOutput("Wikipedia-" + lang, "", new ArrayList<>(), "HTTP " + conn.getResponseCode());
            }
            JSONObject root = new JSONObject(readStream(conn.getInputStream()));
            JSONObject queryObj = root.optJSONObject("query");
            JSONArray arr = queryObj != null ? queryObj.optJSONArray("search") : null;
            List<SearchItem> items = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length() && items.size() < maxResults; i++) {
                    JSONObject it = arr.optJSONObject(i);
                    if (it == null) continue;
                    String title = cleanText(it.optString("title", ""));
                    String snippet = stripHtml(it.optString("snippet", ""));
                    String link = "https://" + lang + ".wikipedia.org/wiki/"
                            + URLEncoder.encode(title.replace(' ', '_'), "UTF-8");
                    if (!title.isEmpty()) {
                        items.add(new SearchItem(title, link, snippet));
                    }
                }
            }
            return new SearchOutput("Wikipedia(" + lang + ")", "", items, null);
        } catch (Exception e) {
            return new SearchOutput("Wikipedia", "", new ArrayList<>(), e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static String buildAugmentedPrompt(String question, SearchOutput output) {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        StringBuilder sb = new StringBuilder();
        sb.append("【最新網路參考資料｜日期：").append(today)
                .append("｜來源：").append(output.engine).append("】\n");

        if (output.answer != null && !output.answer.isEmpty()) {
            sb.append("摘要：").append(output.answer).append("\n\n");
        }

        if (output.items != null) {
            for (int i = 0; i < output.items.size(); i++) {
                SearchItem it = output.items.get(i);
                sb.append(i + 1).append(". ").append(it.title).append("\n");
                if (it.snippet != null && !it.snippet.isEmpty()) {
                    sb.append("   ").append(it.snippet).append("\n");
                }
                if (sb.length() > MAX_CONTEXT_CHARS) {
                    break;
                }
            }
        }

        if (sb.length() > MAX_CONTEXT_CHARS) {
            sb.setLength(MAX_CONTEXT_CHARS);
            sb.append("…\n");
        }

        sb.append("\n請根據以上最新資料，用繁體中文簡潔回答我的問題：\n").append(question);
        return sb.toString();
    }

    private static String decodeDdgHref(String href) {
        if (href == null) return "";
        String clean = unescapeHtml(href);
        int idx = clean.indexOf("uddg=");
        if (idx >= 0) {
            String sub = clean.substring(idx + 5);
            int amp = sub.indexOf('&');
            if (amp >= 0) sub = sub.substring(0, amp);
            try {
                return java.net.URLDecoder.decode(sub, "UTF-8");
            } catch (Exception ignored) {
            }
        }
        return clean;
    }

    private static String stripHtml(String s) {
        if (s == null) return "";
        String noTags = s.replaceAll("<[^>]+>", " ");
        return cleanText(unescapeHtml(noTags));
    }

    private static String unescapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#x27;", "'")
                .replace("&nbsp;", " ");
    }

    private static String cleanText(String s) {
        if (s == null) return "";
        return s.replaceAll("\\s+", " ").trim();
    }

    private static String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }
}
