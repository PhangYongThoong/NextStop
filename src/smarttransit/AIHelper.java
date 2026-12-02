package smarttransit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * The only class that calls the AI. It sends an OpenAI-compatible chat request
 * to the ILMU API with HttpURLConnection. The JSON is built by hand and the
 * reply is parsed character by character, so no JSON library is needed.
 *
 * config.txt keys: API_KEY, BASE_URL (default https://api.ilmu.ai/v1),
 * MODEL (default ilmu-glm-5.3-flash)
 */
public class AIHelper {
    private static final String SYSTEM_PROMPT =
            "You are the NextStop assistant for the Universiti Malaya demand-responsive campus shuttle loop. "
            + "Answer briefly and practically (at most 120 words). Use only the live data you are given.";

    public static String ask(String prompt) throws AIServiceException {
        String apiKey = FileManager.readConfig("API_KEY", "");
        String baseUrl = FileManager.readConfig("BASE_URL", "https://api.ilmu.ai/v1");
        String model = FileManager.readConfig("MODEL", "ilmu-glm-5.3-flash");
        if (apiKey.isEmpty() || apiKey.startsWith("your-"))
            throw new AIServiceException("No API key in config.txt.");
        if (baseUrl.endsWith("/")) baseUrl = baseUrl.substring(0, baseUrl.length() - 1);

        String body = "{\"model\":\"" + escapeJson(model) + "\",\"messages\":["
                + "{\"role\":\"system\",\"content\":\"" + escapeJson(SYSTEM_PROMPT) + "\"},"
                + "{\"role\":\"user\",\"content\":\"" + escapeJson(prompt) + "\"}"
                + "],\"temperature\":0.4}";

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(baseUrl + "/chat/completions").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String err = readAll(conn.getErrorStream());
                throw new AIServiceException("AI server returned HTTP " + code
                        + (err.isEmpty() ? "" : ": " + shorten(err, 150)));
            }
            String json = readAll(conn.getInputStream());
            String content = extractContent(json);
            if (content == null || content.trim().isEmpty())
                throw new AIServiceException("AI reply had no content.");
            return content.trim();
        } catch (IOException e) {
            throw new AIServiceException("Cannot connect to the AI server (" + e.getClass().getSimpleName() + ": "
                    + e.getMessage() + ").");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) buf.write(chunk, 0, n);
        in.close();
        return buf.toString(StandardCharsets.UTF_8);
    }

    private static String shorten(String s, int max) {
        s = s.replace("\n", " ");
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    /** Escapes text for a JSON string. Backslashes first, then quotes, newlines and control characters. */
    public static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '"') sb.append("\\\"");
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\t') sb.append("\\t");
            else if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Finds "choices", then "message", then "content" and reads the string value
     * one character at a time, decoding escape sequences such as \" \n and \\uXXXX.
     */
    public static String extractContent(String json) {
        int pos = json.indexOf("\"choices\"");
        if (pos < 0) return null;
        pos = json.indexOf("\"message\"", pos);
        if (pos < 0) return null;
        pos = json.indexOf("\"content\"", pos);
        if (pos < 0) return null;
        pos = json.indexOf(':', pos);
        if (pos < 0) return null;
        pos++;
        while (pos < json.length() && Character.isWhitespace(json.charAt(pos))) pos++;
        if (pos >= json.length() || json.charAt(pos) != '"') return null; // e.g. "content": null
        pos++;
        StringBuilder sb = new StringBuilder();
        while (pos < json.length()) {
            char c = json.charAt(pos);
            if (c == '"') return sb.toString();
            if (c == '\\' && pos + 1 < json.length()) {
                char e = json.charAt(pos + 1);
                pos += 2;
                if (e == 'n') sb.append('\n');
                else if (e == 't') sb.append('\t');
                else if (e == 'r') sb.append('\r');
                else if (e == 'b') sb.append('\b');
                else if (e == 'f') sb.append('\f');
                else if (e == 'u' && pos + 4 <= json.length()) {
                    try {
                        sb.append((char) Integer.parseInt(json.substring(pos, pos + 4), 16));
                    } catch (NumberFormatException ex) {
                        sb.append('?');
                    }
                    pos += 4;
                } else sb.append(e); // \" \\ \/
                continue;
            }
            sb.append(c);
            pos++;
        }
        return null; // unterminated string
    }
}
