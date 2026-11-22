package com.pagekeep.app;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small, forgiving MHTML (RFC 2557) reader. Pure Java so it can be tested off-device.
 *
 * Used for two things:
 *  - reading a saved page's title, original link and date for the library;
 *  - "compatibility mode": when Chrome's own MHTML loader refuses a file (some tools write
 *    MHTML it is strict about), the viewer serves the parts itself from this archive.
 */
final class Mhtml {
    private Mhtml() {}

    static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    static final Charset UTF8 = Charset.forName("UTF-8");

    /** Prefix that cid: references are rewritten to, so WebView routes them through shouldInterceptRequest. */
    static final String CID_BASE = "https://cid.pagekeep.invalid/";

    static final class Part {
        String type = "", charset = "", location = "", cid = "", encoding = "";
        byte[] body = new byte[0];

        boolean isText() {
            return type.startsWith("text/") || type.contains("xml") || type.contains("javascript") || type.contains("json");
        }
    }

    static final class Archive {
        /** Page title from the Subject header (decoded). */
        String subject = "";
        /** Original page link (Snapshot-Content-Location, else the main part's Content-Location). */
        String url = "";
        /** Date header as written by the saving browser. */
        String date = "";
        final List<Part> parts = new ArrayList<>();
        Part main;
        final Map<String, Part> byLocation = new HashMap<>();
        final Map<String, Part> byCid = new HashMap<>();

        /** The resource saved for this URL (exact match, then without the #fragment), or null. */
        Part find(String u) {
            if (u == null) return null;
            if (u.startsWith(CID_BASE)) return byCid.get(decodePct(u.substring(CID_BASE.length())));
            if (u.regionMatches(true, 0, "cid:", 0, 4)) return byCid.get(u.substring(4));
            Part p = byLocation.get(u);
            if (p == null) {
                int h = u.indexOf('#');
                if (h >= 0) p = byLocation.get(u.substring(0, h));
            }
            return p;
        }

        /** Page title: Subject header, else the main document's <title>. */
        String title() {
            if (!subject.isEmpty()) return subject;
            if (main != null && main.type.contains("html")) return htmlTitle(text(main));
            return "";
        }
    }

    // ------------------------------------------------------------------ parsing

    static boolean looksLikeMhtml(byte[] head) {
        String s = new String(head, 0, Math.min(head.length, 16384), LATIN1).toLowerCase(Locale.ROOT);
        int body = s.indexOf("\n\n"), body2 = s.indexOf("\r\n\r\n");
        if (body < 0 || (body2 >= 0 && body2 < body)) body = body2;
        String headers = body < 0 ? s : s.substring(0, body);
        return headers.contains("content-type:") && (headers.contains("multipart/related") || headers.contains("multipart/mixed")
                || (headers.contains("mime-version:") && headers.contains("text/html")));
    }

    static Archive parse(byte[] data) {
        String all = new String(data, LATIN1); // byte-for-byte; decoded per part later
        Archive a = new Archive();
        int[] pos = {0};
        Map<String, String> h = headers(all, pos);
        a.subject = decodeWords(h.getOrDefault("subject", ""));
        a.date = h.getOrDefault("date", "");
        a.url = h.getOrDefault("snapshot-content-location", "").trim();

        String ct = h.getOrDefault("content-type", "text/html");
        String start = param(ct, "start");
        if (ct.toLowerCase(Locale.ROOT).startsWith("multipart/")) {
            readMultipart(all.substring(pos[0]), param(ct, "boundary"), a);
        } else {
            a.parts.add(part(h, all.substring(pos[0])));
        }

        for (Part p : a.parts) {
            if (!p.location.isEmpty() && !a.byLocation.containsKey(p.location)) a.byLocation.put(p.location, p);
            if (!p.cid.isEmpty() && !a.byCid.containsKey(p.cid)) a.byCid.put(p.cid, p);
        }
        if (!start.isEmpty()) a.main = a.byCid.get(stripAngles(start));
        if (a.main == null) for (Part p : a.parts) if (p.type.contains("html")) { a.main = p; break; }
        if (a.main == null && !a.parts.isEmpty()) a.main = a.parts.get(0);
        if (a.url.isEmpty() && a.main != null && a.main.location.startsWith("http")) a.url = a.main.location;
        return a;
    }

    private static void readMultipart(String s, String boundary, Archive a) {
        if (boundary.isEmpty()) {
            // Missing boundary parameter: guess it from the first "--xxx" line.
            Matcher m = Pattern.compile("(?m)^--(\\S+)\\r?$").matcher(s);
            if (!m.find()) return;
            boundary = m.group(1);
        }
        String delim = "--" + boundary;
        int i = s.indexOf(delim);
        while (i >= 0) {
            int lineEnd = s.indexOf('\n', i);
            if (lineEnd < 0) break;
            if (s.startsWith(delim + "--", i)) break; // closing delimiter
            int next = s.indexOf("\n" + delim, lineEnd);
            int end = next < 0 ? s.length() : next;
            if (end > lineEnd && s.charAt(end - 1) == '\r') end--; // drop the CRLF that belongs to the delimiter
            String chunk = s.substring(lineEnd + 1, Math.max(lineEnd + 1, end));
            int[] pos = {0};
            Map<String, String> h = headers(chunk, pos);
            String ct = h.getOrDefault("content-type", "text/plain");
            if (ct.toLowerCase(Locale.ROOT).startsWith("multipart/")) {
                readMultipart(chunk.substring(pos[0]), param(ct, "boundary"), a); // nested (some IE/Word files)
            } else {
                a.parts.add(part(h, chunk.substring(pos[0])));
            }
            i = next < 0 ? -1 : next + 1;
        }
    }

    private static Part part(Map<String, String> h, String body) {
        Part p = new Part();
        String ct = h.getOrDefault("content-type", "text/plain");
        int semi = ct.indexOf(';');
        p.type = (semi < 0 ? ct : ct.substring(0, semi)).trim().toLowerCase(Locale.ROOT);
        p.charset = param(ct, "charset");
        p.location = h.getOrDefault("content-location", "").trim();
        p.cid = stripAngles(h.getOrDefault("content-id", ""));
        p.encoding = h.getOrDefault("content-transfer-encoding", "").trim().toLowerCase(Locale.ROOT);
        if (p.encoding.equals("base64")) p.body = base64(body);
        else if (p.encoding.equals("quoted-printable")) p.body = quotedPrintable(body);
        else p.body = body.getBytes(LATIN1);
        return p;
    }

    /** Reads RFC 822 headers starting at pos[0] (lower-cased names, folded lines joined); leaves pos at the body. */
    static Map<String, String> headers(String s, int[] pos) {
        Map<String, String> h = new LinkedHashMap<>();
        int i = pos[0];
        // tolerate leading blank lines
        while (i < s.length() && (s.charAt(i) == '\r' || s.charAt(i) == '\n')) i++;
        String lastKey = null;
        while (i < s.length()) {
            int nl = s.indexOf('\n', i);
            if (nl < 0) nl = s.length();
            String line = s.substring(i, nl);
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            i = Math.min(s.length(), nl + 1);
            if (line.isEmpty()) break;
            if ((line.charAt(0) == ' ' || line.charAt(0) == '\t') && lastKey != null) {
                h.put(lastKey, h.get(lastKey) + " " + line.trim());
                continue;
            }
            int c = line.indexOf(':');
            if (c <= 0) continue;
            lastKey = line.substring(0, c).trim().toLowerCase(Locale.ROOT);
            String v = line.substring(c + 1).trim();
            if (!h.containsKey(lastKey)) h.put(lastKey, v);
            else lastKey = "\u0000ignored"; // keep the first of duplicate headers
        }
        pos[0] = i;
        return h;
    }

    static String param(String header, String name) {
        Matcher m = Pattern.compile("(?i)(?:^|;)\\s*" + Pattern.quote(name) + "\\s*=\\s*(?:\"([^\"]*)\"|([^;\\s]*))").matcher(header);
        if (!m.find()) return "";
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    private static String stripAngles(String s) {
        s = s.trim();
        if (s.startsWith("<") && s.endsWith(">")) s = s.substring(1, s.length() - 1);
        return s;
    }

    static byte[] base64(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '+' || c == '/') b.append(c);
            else if (c == '-') b.append('+');
            else if (c == '_') b.append('/');
        }
        while (b.length() % 4 != 0) {
            if (b.length() % 4 == 1) b.setLength(b.length() - 1); // a stray char: drop it
            else b.append('=');
        }
        int n = b.length();
        ByteArrayOutputStream out = new ByteArrayOutputStream(n / 4 * 3);
        for (int i = 0; i + 3 < n; i += 4) {
            int c0 = b64(b.charAt(i)), c1 = b64(b.charAt(i + 1)), c2 = b64(b.charAt(i + 2)), c3 = b64(b.charAt(i + 3));
            out.write((c0 << 2) | (c1 >> 4));
            if (c2 >= 0) out.write(((c1 & 15) << 4) | (c2 >> 2));
            if (c3 >= 0) out.write(((c2 & 3) << 6) | c3);
        }
        return out.toByteArray();
    }

    private static int b64(char c) {
        if (c >= 'A' && c <= 'Z') return c - 'A';
        if (c >= 'a' && c <= 'z') return c - 'a' + 26;
        if (c >= '0' && c <= '9') return c - '0' + 52;
        if (c == '+') return 62;
        if (c == '/') return 63;
        return -1; // '='
    }

    static byte[] quotedPrintable(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length());
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '=') {
                if (i + 1 < n && s.charAt(i + 1) == '\n') { i += 1; continue; }            // soft break (LF)
                if (i + 2 < n && s.charAt(i + 1) == '\r' && s.charAt(i + 2) == '\n') { i += 2; continue; } // soft break (CRLF)
                if (i + 2 < n) {
                    int hi = Character.digit(s.charAt(i + 1), 16), lo = Character.digit(s.charAt(i + 2), 16);
                    if (hi >= 0 && lo >= 0) { out.write(hi * 16 + lo); i += 2; continue; }
                }
                out.write('=');
            } else {
                out.write(c & 0xff);
            }
        }
        return out.toByteArray();
    }

    /** Decodes RFC 2047 encoded words (=?utf-8?Q?...?= / =?utf-8?B?...?=), as Chrome writes the Subject. */
    static String decodeWords(String s) {
        Matcher m = Pattern.compile("=\\?([^?]+)\\?([bBqQ])\\?([^?]*)\\?=").matcher(s);
        StringBuilder out = new StringBuilder();
        int last = 0;
        boolean prevWord = false;
        while (m.find()) {
            String between = s.substring(last, m.start());
            if (!(prevWord && between.trim().isEmpty())) out.append(between); // whitespace between words is dropped
            byte[] raw;
            if (m.group(2).equalsIgnoreCase("b")) raw = base64(m.group(3));
            else raw = quotedPrintable(m.group(3).replace('_', ' '));
            out.append(new String(raw, charset(m.group(1))));
            last = m.end();
            prevWord = true;
        }
        out.append(s.substring(last));
        return out.toString().trim();
    }

    static Charset charset(String name) {
        try {
            if (name != null && !name.isEmpty()) return Charset.forName(name.trim());
        } catch (Exception ignored) { }
        return UTF8;
    }

    /** Decoded text of a part, using its charset, else a <meta charset> sniffed from the start, else UTF-8. */
    static String text(Part p) {
        return new String(p.body, charset(effectiveCharset(p)));
    }

    /** The part's declared charset, else a <meta charset> sniffed from its start, else "utf-8". */
    static String effectiveCharset(Part p) {
        if (!p.charset.isEmpty()) return p.charset;
        String head = new String(p.body, 0, Math.min(p.body.length, 4096), LATIN1);
        Matcher m = Pattern.compile("(?i)<meta[^>]+charset\\s*=\\s*[\"']?([\\w-]+)").matcher(head);
        if (m.find()) return m.group(1);
        m = Pattern.compile("(?i)^@charset\\s+\"([\\w-]+)\"").matcher(head);
        return m.find() ? m.group(1) : "utf-8";
    }

    // ------------------------------------------------------------------ HTML helpers

    private static final Pattern TITLE = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");

    static String htmlTitle(String html) {
        Matcher m = TITLE.matcher(html);
        if (m.find()) {
            String t = entities(m.group(1).replaceAll("<[^>]*>", "").replaceAll("\\s+", " ").trim());
            if (!t.isEmpty()) return t;
        }
        Matcher og = Pattern.compile("(?is)<meta[^>]+property\\s*=\\s*[\"']og:title[\"'][^>]*content\\s*=\\s*[\"']([^\"']*)").matcher(html);
        return og.find() ? entities(og.group(1).trim()) : "";
    }

    /** Original link of an HTML page: SingleFile's "url:" comment, then canonical, then og:url. */
    static String htmlUrl(String html) {
        Matcher m = Pattern.compile("(?m)^\\s*url:\\s*(https?://\\S+)").matcher(html.length() > 4000 ? html.substring(0, 4000) : html);
        if (m.find()) return m.group(1);
        m = Pattern.compile("(?is)<link[^>]+rel\\s*=\\s*[\"']canonical[\"'][^>]*href\\s*=\\s*[\"']([^\"']+)").matcher(html);
        if (m.find()) return entities(m.group(1));
        m = Pattern.compile("(?is)<meta[^>]+property\\s*=\\s*[\"']og:url[\"'][^>]*content\\s*=\\s*[\"']([^\"']+)").matcher(html);
        if (m.find()) return entities(m.group(1));
        return "";
    }

    static String entities(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = Pattern.compile("&(#x[0-9a-fA-F]+|#\\d+|amp|lt|gt|quot|apos|nbsp|#39);").matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String e = m.group(1), r;
            if (e.startsWith("#x")) r = new String(Character.toChars(Integer.parseInt(e.substring(2), 16)));
            else if (e.startsWith("#")) r = new String(Character.toChars(Integer.parseInt(e.substring(1))));
            else if (e.equals("amp")) r = "&";
            else if (e.equals("lt")) r = "<";
            else if (e.equals("gt")) r = ">";
            else if (e.equals("quot")) r = "\"";
            else if (e.equals("nbsp")) r = " ";
            else r = "'";
            m.appendReplacement(b, Matcher.quoteReplacement(r));
        }
        m.appendTail(b);
        return b.toString();
    }

    /** For compatibility mode: text parts with cid: references rewritten so WebView asks us for them. */
    static byte[] servable(Part p) {
        if (!(p.type.contains("html") || p.type.contains("css") || p.type.contains("svg"))) return p.body;
        String t = text(p);
        if (!t.regionMatches(true, 0, "cid:", 0, 4) && t.toLowerCase(Locale.ROOT).indexOf("cid:") < 0) return p.body;
        String r = Pattern.compile("(?i)([\"'(=\\s])cid:").matcher(t).replaceAll("$1" + Matcher.quoteReplacement(CID_BASE));
        return r.getBytes(charset(effectiveCharset(p)));
    }

    /** Charset to declare when serving a part: the same one its bytes are in. */
    static String servableCharset(Part p) {
        return p.isText() ? charset(effectiveCharset(p)).name() : null;
    }

    private static String decodePct(String s) {
        try {
            return java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
