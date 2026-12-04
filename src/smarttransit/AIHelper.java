package smarttransit;

/**
 * Member 3 - merged AIHelper (merge of the team's parser with Member 3's additions).
 *
 * ALL AI traffic in NextStop goes through the single method ask(String prompt).
 * Rules enforced here (WIX1002 / ILMUCode hackathon):
 *   1. Uses java.net.HttpURLConnection (no external HTTP libraries).
 *   2. JSON request/response is built and parsed MANUALLY with String methods
 *      (indexOf / substring / charAt) - no JSON libraries.
 *   3. API key, BASE_URL and MODEL are read from config.txt - never stored in source code.
 *   4. Throws AIServiceException (with a reason code) when key/internet/response fails.
 *   5. Every AI reply shown to the user is appended to ai_log.txt (MANDATORY rule).
 */
public class AIHelper {

    private static final String AI_LOG_FILE = "ai_log.txt";
    private static final int MAX_REPLY_CHARS = 800; // keep chatbox answers short

    private static final String SYSTEM_PROMPT =
            "You are the NextStop assistant for the Universiti Malaya demand-responsive campus shuttle loop. "
            + "Answer briefly and practically (at most 120 words). Use only the live data you are given.";

    /**
     * The ONE entry point for AI.
     *
     * @param prompt what we ask the AI (already phrased by the caller)
     * @return the AI's reply text, ready to show in the chatbox
     * @throws AIServiceException when key/internet/response is unavailable
     */
    public static String ask(String prompt) throws AIServiceException {
        if (prompt == null || prompt.trim().length() == 0) {
            throw new AIServiceException("Please type a question first.", "EMPTY_PROMPT");
        }

        // config.txt supplies key, endpoint and model - nothing hardcoded.
        String apiKey = FileManager.readConfig("API_KEY", "");
        String baseUrl = FileManager.readConfig("BASE_URL", "https://api.ilmu.ai/v1");
        String model = FileManager.readConfig("MODEL", "ilmu-glm-5.3-flash");
        if (apiKey.isEmpty() || apiKey.startsWith("your-")) {
            throw new AIServiceException(
                    "AI is offline: no API key found in config.txt. NextStop's built-in tips are still available.",
                    "NO_KEY");
        }
        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }

        String body = "{\"model\":\"" + escapeJson(model) + "\",\"messages\":["
                + "{\"role\":\"system\",\"content\":\"" + escapeJson(SYSTEM_PROMPT) + "\"},"
                + "{\"role\":\"user\",\"content\":\"" + escapeJson(prompt) + "\"}"
                + "],\"temperature\":0.4}";

        // ---- Call the API ----
        java.net.HttpURLConnection conn = null;
        String json;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(baseUrl + "/chat/completions").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            try (java.io.OutputStream out = conn.getOutputStream()) {
                out.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String err = readAll(conn.getErrorStream());
                throw new AIServiceException("AI server returned HTTP " + code
                        + (err.isEmpty() ? "" : ": " + shorten(err, 150)),
                        "BAD_RESPONSE");
            }
            json = readAll(conn.getInputStream());
        } catch (java.net.UnknownHostException e) {
            throw new AIServiceException("AI is offline: no internet connection detected.", "NO_INTERNET");
        } catch (java.io.IOException e) {
            throw new AIServiceException("Cannot connect to the AI server.", "NO_INTERNET");
        } finally {
            if (conn != null) conn.disconnect();
        }

        // ---- Parse the reply with pure String methods ----
        String reply = extractContent(json);
        if (reply == null || reply.trim().isEmpty()) {
            throw new AIServiceException("AI reply could not be read. Please try again.", "BAD_RESPONSE");
        }
        reply = reply.trim();
        if (reply.length() > MAX_REPLY_CHARS) {
            reply = reply.substring(0, MAX_REPLY_CHARS) + "...";
        }

        // ---- MANDATORY rule: every user-shown AI reply is logged ----
        appendToLog(prompt, reply);
        return reply;
    }

    // ------------------------------------------------------------------
    // ai_log.txt - one entry per AI reply, pipe-delimited like the other
    // .txt files so FileManager can read it with the same style.
    // Format: timestamp | PROMPT: ... | REPLY: ...
    // Logging must never crash the app.
    // ------------------------------------------------------------------
    private static void appendToLog(String prompt, String reply) {
        String timestamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        try {
            java.io.BufferedWriter log = new java.io.BufferedWriter(new java.io.FileWriter(AI_LOG_FILE, true));
            log.write(timestamp + " | PROMPT: " + prompt.replace("\n", " ")
                    + " | REPLY: " + reply.replace("\n", " "));
            log.newLine();
            log.close();
        } catch (java.io.IOException e) {
            System.out.println("Warning: could not write to " + AI_LOG_FILE);
        }
    }

    // ------------------------------------------------------------------
    // HTTP response reading (byte chunks, UTF-8) - no Collections.
    // ------------------------------------------------------------------
    private static String readAll(java.io.InputStream in) throws java.io.IOException {
        if (in == null) return "";
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) buf.write(chunk, 0, n);
        in.close();
        return buf.toString(java.nio.charset.StandardCharsets.UTF_8);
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
