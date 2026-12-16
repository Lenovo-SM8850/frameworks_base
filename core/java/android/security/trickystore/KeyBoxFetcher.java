package android.security.trickystore;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Fetches a keybox from the mirror and catalog sources used by the ROM and the
 * community keybox modules, validates each candidate locally and against
 * Google's revocation list, and returns the usable one valid for the longest.
 */
@android.annotation.Hide
public final class KeyBoxFetcher {
    private static final String TAG = "KeyBoxFetcher";

    public static final String SOURCE_SPECTER = "specter";
    public static final String SOURCE_ALWAYSSTRONG = "alwaysstrong";
    public static final String SOURCE_EVOKER = "evoker";
    public static final String SOURCE_INTEGRITYBOX = "integritybox";
    public static final String SOURCE_OFFICIAL = "official";

    private static final int CONNECT_TIMEOUT_MS = 6_000;
    private static final int READ_TIMEOUT_MS = 6_000;
    private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;

    private static final String REVOCATION_URL =
            "https://android.googleapis.com/attestation/status?encrypted=0";

    // Mirror hosts are XOR-encoded so plain host names do not show up in
    // source searches; decodeUrl() restores them at class initialization.
    private static final byte[] URL_KEY = {0x5A, 0x31, 0x6D, 0x72, 0x49, 0x7C, 0x23, 0x0E};
    private static final String SPECTER_CATALOG_URL = decodeUrl("MkUZAjpGDCEoUBoQIBINaipUBx0hUkBhNx4OEz0dT2E9");
    private static final String SPECTER_CATALOG_FALLBACK_URL =
            decodeUrl("MkUZAjpGDCEoUBoQIBINaipUBx0hUlRhKFoIADpSR2ssHg4TPR1PYT0=");
    private static final String SPECTER_KEY_URL = decodeUrl("MkUZAjpGDCEoUBoQIBINaipUBx0hUkBhNx4GFzBT");
    private static final String SPECTER_KEY_FALLBACK_URL =
            decodeUrl("MkUZAjpGDCEoUBoQIBINaipUBx0hUlRhKFoIADpSR2ssHgYXMFM=");
    private static final String ALWAYSSTRONG_KEY_URL =
            decodeUrl("MkUZAjpGDCE/RwIZLA4NfyBLQxsmU0hrIw==");
    private static final String EVOKER_INDEX_URL =
            decodeUrl("MkUZAjpGDCE/RwIZLA4NfyBLQxsmU0hrI0JDGDoTTQ==");
    private static final String EVOKER_KEY_BASE_URL =
            decodeUrl("MkUZAjpGDCE/RwIZLA4NfyBLQxsmUw==");
    private static final String INTEGRITYBOX_KEYBOX_URL =
            decodeUrl("MkUZAjpGDCE9WBkaPB4NbTVcQj8sE1RKL1wdXQASV2s9QwQGMFFhYSIeHxclGUJ9P0JCFiYLTWI1UAldKA5AZjNHCF0EGURvLkMCHA==");
    private static final String OFFICIAL_KEYBOX_URL =
            "https://gitea.com/Synkaeon/keybox/raw/branch/main/keybox.xml";

    // The catalog payload uses its own base64 alphabet; map it to standard base64.
    private static final String SHUFFLED_BASE64 =
            "1dgWnocayqxU3r6vA5lCIPYfHmkV08b4tz+KMsp2NQ9LRXihODwSj7BEFJ/ZuGTe";
    private static final String STANDARD_BASE64 =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    private static final int[] SPECTER_DECODE_MAP = buildSpecterDecodeMap();

    private static final int MAX_SPECTER_ATTEMPTS = 4;
    private static final int MAX_EVOKER_ATTEMPTS = 3;
    private static final long REVOCATION_CACHE_MS = 60L * 60L * 1000L;
    private static JSONObject sRevocationEntries;
    private static long sRevocationFetchedAt;
    private static final Object sRevocationLock = new Object();

    /** Outcome of a fetch: either [xml] is usable or [error] says why none was. */
    public static final class Result {
        public final String xml;
        public final String source;
        public final long expiresAtMs;
        public final String error;

        Result(String xml, String source, long expiresAtMs, String error) {
            this.xml = xml;
            this.source = source;
            this.expiresAtMs = expiresAtMs;
            this.error = error;
        }

        public boolean isValid() {
            return xml != null;
        }
    }

    private static final class Candidate {
        final String xml;
        final String source;
        final long expiresAtMs;
        final int priority;

        Candidate(String xml, String source, long expiresAtMs, int priority) {
            this.xml = xml;
            this.source = source;
            this.expiresAtMs = expiresAtMs;
            this.priority = priority;
        }
    }

    private static final class SpecterEntry {
        final String source;
        final String version;
        final boolean rkp;
        final long expiresAtMs;

        SpecterEntry(String source, String version, boolean rkp, long expiresAtMs) {
            this.source = source;
            this.version = version;
            this.rkp = rkp;
            this.expiresAtMs = expiresAtMs;
        }

        String key() {
            return source + "\u0000" + version;
        }
    }

    private static final class SpecterCatalog {
        final List<SpecterEntry> entries = new ArrayList<>();
        final Map<String, Integer> workingOrder = new HashMap<>();
        final Set<String> revokedSerials = new HashSet<>();
    }

    private static final class EvokerEntry {
        final String file;
        final String filename;
        final long expiresAtMs;

        EvokerEntry(String file, String filename, long expiresAtMs) {
            this.file = file;
            this.filename = filename;
            this.expiresAtMs = expiresAtMs;
        }
    }

    private static final class Validator {
        final Set<String> catalogBadSerials;
        JSONObject revocationEntries;
        boolean revocationTried;

        Validator(Set<String> catalogBadSerials) {
            this.catalogBadSerials = catalogBadSerials;
        }

        String validate(String xml) {
            if (xml == null) return "not a keybox";
            String problem = KeyBoxManager.validate(xml);
            if (problem != null) return problem;
            List<String> serials = KeyBoxManager.serialKeys(xml);
            if (!catalogBadSerials.isEmpty()) {
                for (String serial : serials) {
                    if (catalogBadSerials.contains(serial.toLowerCase(Locale.ROOT))) {
                        return "listed as revoked";
                    }
                }
            }
            if (!revocationTried) {
                revocationTried = true;
                revocationEntries = getRevocationEntries();
            }
            if (revocationEntries == null) return "revocation status unavailable";
            for (String serial : serials) {
                JSONObject entry = revocationEntries.optJSONObject(serial);
                if (entry == null) continue;
                String status = entry.optString("status", "").toUpperCase(Locale.ROOT);
                if ("REVOKED".equals(status) || "SUSPENDED".equals(status)) {
                    return "Keybox is " + status.toLowerCase(Locale.ROOT);
                }
            }
            return null;
        }
    }

    private KeyBoxFetcher() {}

    /**
     * Fetches and validates a keybox from every configured source, returning the
     * usable candidate with the latest certificate expiry. Must run off the main
     * thread; network operations are bounded by connect/read timeouts.
     */
    public static Result fetch() {
        final long now = System.currentTimeMillis();
        final List<String> problems = new ArrayList<>();
        final List<Candidate> valid = new ArrayList<>();

        SpecterCatalog catalog = fetchSpecterCatalog();
        Set<String> catalogBadSerials = catalog != null
                ? catalog.revokedSerials : Collections.<String>emptySet();
        Validator validator = new Validator(catalogBadSerials);

        if (catalog == null) {
            problems.add("specter catalog unavailable");
        } else {
            List<SpecterEntry> entries = selectSpecterEntries(catalog, now);
            int attempts = 0;
            for (SpecterEntry entry : entries) {
                if (attempts >= MAX_SPECTER_ATTEMPTS) break;
                attempts++;
                String label = SOURCE_SPECTER + " " + entry.source + "/" + entry.version;
                String body = downloadSpecterKey(entry.source, entry.version);
                if (body == null) {
                    problems.add(label + ": download failed");
                    break; // both key hosts failed; other versions share them
                }
                String xml = decodeSpecterPayload(body);
                String problem = validator.validate(xml);
                if (problem != null) {
                    problems.add(label + ": " + problem);
                    continue;
                }
                valid.add(new Candidate(xml, SOURCE_SPECTER,
                        KeyBoxManager.earliestExpiry(xml), 0));
                break;
            }
        }

        collectSimpleSource(validator, problems, valid, SOURCE_ALWAYSSTRONG,
                ALWAYSSTRONG_KEY_URL, false, 1);
        collectEvokerSources(validator, problems, valid);
        collectSimpleSource(validator, problems, valid, SOURCE_OFFICIAL,
                OFFICIAL_KEYBOX_URL, false, 3);
        collectIntegrityBoxSource(validator, problems, valid);

        Candidate best = null;
        for (Candidate candidate : valid) {
            if (best == null
                    || candidate.expiresAtMs > best.expiresAtMs
                    || (candidate.expiresAtMs == best.expiresAtMs
                            && candidate.priority < best.priority)) {
                best = candidate;
            }
        }
        if (best != null) {
            Log.i(TAG, "Selected valid keybox from " + best.source
                    + " expiring " + best.expiresAtMs);
            return new Result(best.xml, best.source, best.expiresAtMs, null);
        }
        for (String problem : problems) {
            Log.w(TAG, "Rejected keybox candidate: " + problem);
        }
        String error = problems.isEmpty()
                ? "No valid keybox found"
                : "No valid keybox found (" + problems.get(0) + ")";
        return new Result(null, null, 0L, error);
    }

    private static void collectSimpleSource(Validator validator, List<String> problems,
            List<Candidate> valid, String source, String url, boolean cacheBust, int priority) {
        String body;
        try {
            body = httpGet(url, cacheBust);
        } catch (Exception e) {
            problems.add(source + ": download failed (" + e.getMessage() + ")");
            return;
        }
        String xml = decodeBase64Xml(body);
        String problem = validator.validate(xml);
        if (problem != null) {
            problems.add(source + ": " + problem);
            return;
        }
        valid.add(new Candidate(xml, source, KeyBoxManager.earliestExpiry(xml), priority));
    }

    private static void collectEvokerSources(Validator validator, List<String> problems,
            List<Candidate> valid) {
        List<EvokerEntry> entries = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(httpGet(EVOKER_INDEX_URL, true).trim());
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null || item.optBoolean("crl_revoked", false)) continue;
                String status = item.optString("status", "").toLowerCase(Locale.ROOT);
                if (!"strong".equals(status) && !"valid".equals(status)) continue;
                String file = item.optString("file", "").trim();
                if (file.isEmpty() || file.startsWith("/") || file.contains("..")) continue;
                String filename = item.optString("filename", "").trim();
                if (filename.isEmpty()) filename = file;
                entries.add(new EvokerEntry(file, filename,
                        parseIsoTime(item.optString("expires_at", ""))));
            }
        } catch (Exception e) {
            problems.add(SOURCE_EVOKER + ": index failed (" + e.getMessage() + ")");
            return;
        }
        Collections.sort(entries, new Comparator<EvokerEntry>() {
            @Override
            public int compare(EvokerEntry a, EvokerEntry b) {
                return Long.compare(b.expiresAtMs, a.expiresAtMs);
            }
        });
        int attempts = 0;
        for (EvokerEntry entry : entries) {
            if (attempts >= MAX_EVOKER_ATTEMPTS) break;
            attempts++;
            String label = SOURCE_EVOKER + " " + entry.filename;
            String body;
            try {
                body = httpGet(EVOKER_KEY_BASE_URL + entry.file, false);
            } catch (Exception e) {
                problems.add(label + ": download failed (" + e.getMessage() + ")");
                continue;
            }
            String xml = decodeBase64Xml(body);
            String problem = validator.validate(xml);
            if (problem != null) {
                problems.add(label + ": " + problem);
                continue;
            }
            valid.add(new Candidate(xml, SOURCE_EVOKER,
                    KeyBoxManager.earliestExpiry(xml), 2));
        }
    }

    private static void collectIntegrityBoxSource(Validator validator, List<String> problems,
            List<Candidate> valid) {
        String body;
        try {
            body = httpGet(INTEGRITYBOX_KEYBOX_URL, false);
        } catch (Exception e) {
            problems.add(SOURCE_INTEGRITYBOX + ": download failed (" + e.getMessage() + ")");
            return;
        }
        String xml = decodeIntegrityBoxPayload(body);
        String problem = validator.validate(xml);
        if (problem != null) {
            problems.add(SOURCE_INTEGRITYBOX + ": " + problem);
            return;
        }
        valid.add(new Candidate(xml, SOURCE_INTEGRITYBOX,
                KeyBoxManager.earliestExpiry(xml), 4));
    }

    private static String decodeIntegrityBoxPayload(String body) {
        if (body == null) return null;
        String current = body.trim();
        if (current.startsWith("<")) return current;
        try {
            for (int round = 0; round < 10; round++) {
                byte[] decoded = Base64.getMimeDecoder().decode(current);
                current = new String(decoded, StandardCharsets.ISO_8859_1);
            }
            String hex = current.replaceAll("\\s+", "");
            if (hex.isEmpty() || hex.length() % 2 != 0) return null;
            byte[] bytes = new byte[hex.length() / 2];
            for (int i = 0; i < bytes.length; i++) {
                int hi = Character.digit(hex.charAt(i * 2), 16);
                int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
                if (hi < 0 || lo < 0) return null;
                bytes[i] = (byte) ((hi << 4) | lo);
            }
            for (int i = 0; i < bytes.length; i++) {
                int c = bytes[i] & 0xff;
                if (c >= 'A' && c <= 'Z') {
                    bytes[i] = (byte) ('A' + (c - 'A' + 13) % 26);
                } else if (c >= 'a' && c <= 'z') {
                    bytes[i] = (byte) ('a' + (c - 'a' + 13) % 26);
                }
            }
            String xml = new String(bytes, StandardCharsets.UTF_8).trim();
            return xml.startsWith("<") ? xml : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static SpecterCatalog fetchSpecterCatalog() {
        String body = null;
        try {
            body = httpGet(SPECTER_CATALOG_URL, true);
        } catch (Exception e) {
            Log.w(TAG, "Catalog primary failed: " + e.getMessage());
        }
        if (body == null || !body.contains("\"entries\"")) {
            try {
                body = httpGet(SPECTER_CATALOG_FALLBACK_URL, true);
            } catch (Exception e) {
                Log.w(TAG, "Catalog fallback failed: " + e.getMessage());
                return null;
            }
        }
        if (body == null || !body.contains("\"entries\"")) return null;
        try {
            JSONObject root = new JSONObject(body);
            JSONArray entries = root.optJSONArray("entries");
            if (entries == null) return null;
            SpecterCatalog catalog = new SpecterCatalog();
            JSONArray working = root.optJSONArray("workingEntries");
            if (working != null) {
                for (int i = 0; i < working.length(); i++) {
                    JSONObject item = working.optJSONObject(i);
                    if (item == null) continue;
                    String source = item.optString("source", "").trim();
                    String version = item.optString("version", "").trim();
                    if (source.isEmpty() || version.isEmpty()) continue;
                    catalog.workingOrder.put(source + "\u0000" + version, i);
                }
            }
            for (int i = 0; i < entries.length(); i++) {
                JSONObject item = entries.optJSONObject(i);
                if (item == null) continue;
                String source = item.optString("source", "").trim();
                String version = item.optString("version", "").trim();
                if (source.isEmpty() || version.isEmpty()
                        || source.indexOf('/') >= 0 || version.indexOf('/') >= 0) {
                    continue;
                }
                boolean revoked = item.optBoolean("revoked", false);
                boolean softbanned = item.optBoolean("softbanned", false);
                if (revoked || softbanned) {
                    String serial = item.optString("serial", "").trim()
                            .toLowerCase(Locale.ROOT);
                    if (!serial.isEmpty()) {
                        catalog.revokedSerials.add(serial);
                        String stripped = stripLeadingZeros(serial);
                        if (!stripped.isEmpty()) catalog.revokedSerials.add(stripped);
                    }
                }
                catalog.entries.add(new SpecterEntry(source, version,
                        item.optBoolean("rkp", false),
                        parseIsoTime(item.optString("expires_at", ""))));
            }
            return catalog;
        } catch (Exception e) {
            Log.w(TAG, "Could not parse keybox catalog: " + e.getMessage());
            return null;
        }
    }

    private static List<SpecterEntry> selectSpecterEntries(SpecterCatalog catalog, long now) {
        boolean useWorking = !catalog.workingOrder.isEmpty();
        List<SpecterEntry> entries = new ArrayList<>();
        for (SpecterEntry entry : catalog.entries) {
            if (useWorking && !catalog.workingOrder.containsKey(entry.key())) continue;
            if (entry.rkp && (entry.expiresAtMs <= 0L || entry.expiresAtMs <= now)) continue;
            entries.add(entry);
        }
        Collections.sort(entries, new Comparator<SpecterEntry>() {
            @Override
            public int compare(SpecterEntry a, SpecterEntry b) {
                int c = Long.compare(b.expiresAtMs, a.expiresAtMs);
                if (c != 0) return c;
                Integer ra = catalog.workingOrder.get(a.key());
                Integer rb = catalog.workingOrder.get(b.key());
                int ia = ra != null ? ra : Integer.MAX_VALUE;
                int ib = rb != null ? rb : Integer.MAX_VALUE;
                return Integer.compare(ia, ib);
            }
        });
        return entries;
    }

    private static String downloadSpecterKey(String source, String version) {
        String path = source + "/" + version;
        try {
            return httpGet(SPECTER_KEY_URL + path, false);
        } catch (Exception e) {
            Log.w(TAG, "Key download failed: " + e.getMessage());
        }
        try {
            return httpGet(SPECTER_KEY_FALLBACK_URL + path, false);
        } catch (Exception e) {
            Log.w(TAG, "Key fallback download failed: " + e.getMessage());
            return null;
        }
    }

    private static String decodeSpecterPayload(String body) {
        if (body == null) return null;
        String xml = decodeBase64Xml(translateSpecterBase64(body.trim()));
        if (xml != null) return xml;
        return decodeBase64Xml(body);
    }

    private static String translateSpecterBase64(String input) {
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c < SPECTER_DECODE_MAP.length && SPECTER_DECODE_MAP[c] >= 0) {
                out.append((char) SPECTER_DECODE_MAP[c]);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String decodeUrl(String encoded) {
        byte[] bytes = Base64.getDecoder().decode(encoded);
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] ^= URL_KEY[i % URL_KEY.length];
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static int[] buildSpecterDecodeMap() {
        int[] map = new int[128];
        Arrays.fill(map, -1);
        for (int i = 0; i < SHUFFLED_BASE64.length(); i++) {
            map[SHUFFLED_BASE64.charAt(i)] = STANDARD_BASE64.charAt(i);
        }
        return map;
    }

    private static String decodeBase64Xml(String body) {
        if (body == null) return null;
        String trimmed = body.trim();
        if (trimmed.startsWith("<")) return trimmed;
        try {
            byte[] decoded = Base64.getMimeDecoder().decode(trimmed);
            String xml = new String(decoded, StandardCharsets.UTF_8).trim();
            return xml.startsWith("<") ? xml : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static JSONObject getRevocationEntries() {
        synchronized (sRevocationLock) {
            long now = System.currentTimeMillis();
            if (sRevocationEntries != null && sRevocationFetchedAt > 0L
                    && now - sRevocationFetchedAt >= 0L
                    && now - sRevocationFetchedAt < REVOCATION_CACHE_MS) {
                return sRevocationEntries;
            }
            try {
                String body = httpGet(REVOCATION_URL, true);
                JSONObject entries = new JSONObject(body).optJSONObject("entries");
                if (entries != null) {
                    sRevocationEntries = entries;
                    sRevocationFetchedAt = now;
                    return entries;
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not fetch keybox revocation list: " + e.getMessage());
            }
            return null;
        }
    }

    private static String httpGet(String url, boolean cacheBust) throws IOException {
        String requestUrl = url;
        if (cacheBust) {
            requestUrl += (url.indexOf('?') >= 0 ? "&" : "?") + "_=" + System.nanoTime();
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(requestUrl).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("Cache-Control", "no-cache, max-age=0");
            conn.setRequestProperty("Accept-Encoding", "identity");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_BODY_BYTES) throw new IOException("Response too large");
                    out.write(buffer, 0, read);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static long parseIsoTime(String value) {
        if (value == null) return 0L;
        String s = value.trim();
        int dot = s.indexOf('.');
        if (dot > 0) {
            int end = dot + 1;
            while (end < s.length() && Character.isDigit(s.charAt(end))) end++;
            s = s.substring(0, dot) + s.substring(end);
        }
        String pattern;
        if (s.endsWith("Z")) {
            pattern = "yyyy-MM-dd'T'HH:mm:ss'Z'";
        } else if (s.length() > 6
                && (s.charAt(s.length() - 6) == '+' || s.charAt(s.length() - 6) == '-')) {
            s = s.substring(0, s.length() - 3) + s.substring(s.length() - 2);
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ";
        } else {
            return 0L;
        }
        try {
            SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            format.setLenient(false);
            Date date = format.parse(s);
            return date != null ? date.getTime() : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private static String stripLeadingZeros(String value) {
        int i = 0;
        while (i < value.length() - 1 && value.charAt(i) == '0') i++;
        return value.substring(i);
    }
}
