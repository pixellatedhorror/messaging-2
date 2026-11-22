package com.pagekeep.app;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;

/** Off-device checks for Mhtml. Usage: MhtmlTest <file.mhtml> [dumpDir]   (see test/run.sh) */
public class MhtmlTest {
    static int fails = 0;
    static void check(boolean ok, String what) {
        System.out.println((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) fails++;
    }

    public static void main(String[] args) throws Exception {
        // unit checks
        check(Mhtml.decodeWords("=?utf-8?Q?Caf=C3=A9=20p?=\n =?utf-8?Q?age?=").equals("Café page"), "RFC 2047 Q words joined");
        check(Mhtml.decodeWords("=?UTF-8?B?5pel5pys6Kqe?=").equals("日本語"), "RFC 2047 B word");
        check(new String(Mhtml.quotedPrintable("a=3Db=\r\nc=\nd"), "UTF-8").equals("a=bcd"), "quoted-printable soft breaks");
        check(new String(Mhtml.base64("aGVs\r\nbG8="), "UTF-8").equals("hello"), "base64 with line breaks");
        check(new String(Mhtml.base64("aGk"), "UTF-8").equals("hi"), "base64 missing padding");
        check(Mhtml.entities("a &amp; b &#233; &#x263A;").equals("a & b é ☺"), "HTML entities");
        check(Mhtml.param("multipart/related;\ttype=\"text/html\"; boundary=\"--a b\"", "boundary").equals("--a b"), "quoted boundary");

        // hand-written LF-only, IE-style file with nested multipart and cid image
        String ie = "MIME-Version: 1.0\nSubject: Plain title\nContent-Type: multipart/related; boundary=XYZ; start=\"<main>\"\n\n"
                + "--XYZ\nContent-Type: image/gif\nContent-ID: <img1>\nContent-Transfer-Encoding: base64\n\nR0lGODlhAQABAAAAACw=\n"
                + "--XYZ\nContent-Type: text/html; charset=windows-1252\nContent-ID: <main>\nContent-Location: http://x.test/p.html\n\n"
                + "<html><title>T</title><img src=\"cid:img1\">café</html>\n--XYZ--\n";
        Mhtml.Archive a = Mhtml.parse(ie.getBytes(Mhtml.LATIN1));
        check(a.parts.size() == 2, "IE-style: 2 parts");
        check(a.main != null && a.main.cid.equals("main"), "IE-style: start= picks main part");
        check(a.title().equals("Plain title") && a.url.equals("http://x.test/p.html"), "IE-style: title + url");
        check(Mhtml.text(a.main).contains("café"), "IE-style: windows-1252 decoded");
        check(new String(Mhtml.servable(a.main), "windows-1252").contains("src=\"" + Mhtml.CID_BASE + "img1\""), "cid: rewritten");
        check(a.find(Mhtml.CID_BASE + "img1") != null && a.find(Mhtml.CID_BASE + "img1").body.length > 0, "cid lookup");
        check(Mhtml.looksLikeMhtml(ie.getBytes(Mhtml.LATIN1)), "sniff: mhtml");
        check(!Mhtml.looksLikeMhtml("<!doctype html><html>".getBytes()), "sniff: html is not mhtml");

        if (args.length > 0) {
            byte[] data = Files.readAllBytes(new File(args[0]).toPath());
            Mhtml.Archive b = Mhtml.parse(data);
            System.out.println("file: " + args[0] + "\n  title: " + b.title() + "\n  url: " + b.url + "\n  date: " + b.date + "\n  parts: " + b.parts.size());
            check(Mhtml.looksLikeMhtml(data), "sniff real file");
            check(b.main != null && b.main.type.equals("text/html"), "main part is html");
            for (Mhtml.Part p : b.parts) System.out.println("    " + p.type + " " + p.body.length + "B " + p.location + " " + p.cid);
            if (args.length > 1) {
                File dir = new File(args[1]); dir.mkdirs();
                StringBuilder man = new StringBuilder("{\"main\":" + q(b.main.location) + ",\"parts\":[");
                int i = 0;
                for (Mhtml.Part p : b.parts) {
                    String f = "p" + i;
                    try (FileOutputStream o = new FileOutputStream(new File(dir, f))) { o.write(Mhtml.servable(p)); }
                    String cs = Mhtml.servableCharset(p);
                    man.append(i++ == 0 ? "" : ",").append("{\"file\":").append(q(f)).append(",\"type\":").append(q(p.type))
                       .append(",\"charset\":").append(cs == null ? "null" : q(cs)).append(",\"location\":").append(q(p.location))
                       .append(",\"cid\":").append(q(p.cid)).append("}");
                }
                man.append("],\"cidBase\":").append(q(Mhtml.CID_BASE)).append("}");
                Files.write(new File(dir, "manifest.json").toPath(), man.toString().getBytes("UTF-8"));
            }
        }
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

    static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }
}
