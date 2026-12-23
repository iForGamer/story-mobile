package io.github.iforgamer.novelvoice;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Books made by the tests. */
public final class Samples {
    private Samples() {}

    public static byte[] zip(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** Made like LNReader does it. Each page has a mistake that stops LNReader's EPUB export. */
    public static File backup(File file, Map<String, Integer> novels, int words) throws IOException {
        Map<String, byte[]> pages = new LinkedHashMap<>(), files = new LinkedHashMap<>();
        files.put("Version.json", utf8("{\"formatVersion\":2}"));
        files.put("NovelAndChapters/", new byte[0]);
        int id = 0;
        for (Map.Entry<String, Integer> novel : novels.entrySet()) {
            id++;
            StringBuilder chapters = new StringBuilder();
            for (int i = novel.getValue() + 1; i > 0; i--) { // in the wrong order, the last not downloaded
                chapters.append(chapters.length() == 0 ? "" : ",").append("{\"id\":").append(100 * id + i)
                        .append(",\"name\":\"Chapter ").append(i).append(": Go\",\"page\":\"1\",\"position\":")
                        .append(i).append(",\"isDownloaded\":").append(i <= novel.getValue()).append("}");
                if (i > novel.getValue()) continue;
                pages.put("wtrlab/" + id + "/" + (100 * id + i) + "/index.html", utf8(
                        "<html><head><title>x</title></head><body><p>Translation: ai — signed in as someone</p>"
                                + "<p>Skipped: Sign-in: HTTP 20" + i % 10 + "</p><h1>Chapter " + i + ": Go</h1>"
                                + "<p class=\"a\"b\" 5=x data->Text " + i + " &amp; more"
                                + " word".repeat(words) + ".</p></body></html>"));
            }
            files.put("NovelAndChapters/" + id + ".json", utf8("{\"id\":" + id + ",\"pluginId\":\"wtrlab\","
                    + "\"name\":\"" + novel.getKey() + "\",\"chapters\":[" + chapters + "]}"));
        }
        files.put("novel-files.zip", zip(pages));
        Files.write(file.toPath(), zip(files));
        return file;
    }

    public static File epub(File file) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("META-INF/container.xml", utf8("<container xmlns=\"urn:x\"><rootfiles>"
                + "<rootfile full-path=\"OEBPS/content.opf\"/></rootfiles></container>"));
        files.put("OEBPS/content.opf", utf8("<?xml version=\"1.0\"?><package xmlns=\"http://www.idpf.org/2007/opf\""
                + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><metadata><dc:title>My Novel</dc:title></metadata>"
                + "<manifest><item id=\"n\" href=\"nav.xhtml\" properties=\"nav\"/><item id=\"c\" href=\"cover.xhtml\"/>"
                + "<item id=\"b\" href=\"text/two%20b.xhtml\"/><item id=\"a\" href=\"text/../one.xhtml\"/></manifest>"
                + "<spine><itemref idref=\"c\"/><itemref idref=\"n\"/><itemref idref=\"a\"/><itemref idref=\"b\"/></spine></package>"));
        files.put("OEBPS/nav.xhtml", utf8("<body>" + "<li>Chapter</li>".repeat(50) + "</body>"));
        files.put("OEBPS/cover.xhtml", utf8("<body><h1>My Novel</h1></body>"));
        files.put("OEBPS/one.xhtml", utf8("<head><title/><style>p{}</style></head><body><h2>Chapter 1</h2><p>Chapter 1</p>"
                + "<p>&#8220;Hi,&#8221;&nbsp;she <i>said</i>.</p><p>" + "word ".repeat(40) + "</p></body>"));
        files.put("OEBPS/text/two b.xhtml", utf8("<body><h2>Chapter 2</h2><p>" + "word ".repeat(40) + "</p></body>"));
        Files.write(file.toPath(), zip(files));
        return file;
    }

    /** Pages with several chapters, and an old and a new table of contents. */
    public static File parts(File file) throws IOException {
        String story = "<p>" + "word ".repeat(70) + "</p>";
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("META-INF/container.xml", utf8("<container xmlns=\"urn:x\"><rootfiles>"
                + "<rootfile full-path=\"OPS/content.opf\"/></rootfiles></container>"));
        files.put("OPS/content.opf", utf8("<package xmlns=\"http://www.idpf.org/2007/opf\""
                + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><metadata><dc:title>Parts</dc:title></metadata>"
                + "<manifest><item id=\"n\" href=\"nav.xhtml\" properties=\"nav\"/>"
                + "<item id=\"t\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>"
                + "<item id=\"a\" href=\"Text/a.xhtml\"/><item id=\"b\" href=\"Text/b.xhtml\"/>"
                + "<item id=\"c\" href=\"Text/c.xhtml\"/></manifest>"
                + "<spine><itemref idref=\"a\"/><itemref idref=\"b\"/><itemref idref=\"c\"/></spine></package>"));
        files.put("OPS/nav.xhtml", utf8("<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><nav><ol>"
                + "<li><a href=\"Text/a.xhtml#one\">The Fox</a></li>"
                + "<li><a href=\"Text/a.xhtml#two\">The Crow</a></li></ol></nav></body></html>"));
        files.put("OPS/toc.ncx", utf8("<ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\"><navMap><navPoint>"
                + "<navLabel><text>A Picture Title</text></navLabel><content src=\"Text/b.xhtml\"/></navPoint></navMap></ncx>"));
        files.put("OPS/Text/a.xhtml", utf8("<body><p id=\"one\">The Fox</p>" + story + "<p id=\"two\">The Crow</p>"
                + story + "</body>"));
        files.put("OPS/Text/b.xhtml", utf8("<body><p><img src=\"title.png\"/></p>" + story + "</body>"));
        files.put("OPS/Text/c.xhtml", utf8("<body><p>Chapter 3</p>" + story + "<p>Chapter 4</p>" + story + "</body>"));
        Files.write(file.toPath(), zip(files));
        return file;
    }

    /** A .wav with silence, a tone and silence. */
    public static void wav(File file, int rate, double quiet, double tone) throws IOException {
        int silent = (int) (rate * quiet), loud = (int) (rate * tone);
        java.nio.ByteBuffer data = java.nio.ByteBuffer.allocate(44 + (2 * silent + loud) * 2)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        data.put(utf8("RIFF")).putInt(data.capacity() - 8).put(utf8("WAVEfmt ")).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2)
                .putShort((short) 2).putShort((short) 16).put(utf8("data")).putInt(data.capacity() - 44);
        for (int i = 0; i < 2 * silent + loud; i++) {
            boolean on = i >= silent && i < silent + loud;
            data.putShort((short) (on ? 8000 * Math.sin(i * 440 * 2 * Math.PI / rate) + (i % 2 == 0 ? 900 : -900) : 0));
        }
        Files.write(file.toPath(), data.array());
    }
}
