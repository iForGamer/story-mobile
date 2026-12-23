package io.github.iforgamer.novelvoice.book;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Reads English novels from a backup made by LNReader, or from an .epub file.
 *
 * A backup is a zip. NovelAndChapters/*.json has the titles and the order, and
 * another zip inside it, novel-files.zip, has one page for each chapter.
 */
public final class BookFile {
    private static final String EPUB = "epub";

    /** A novel inside a file. */
    public static final class Found {
        public final String key;
        public final String title;
        public final int chapters;

        public Found(String key, String title, int chapters) {
            this.key = key;
            this.title = title;
            this.chapters = chapters;
        }
    }

    private final File file;

    public BookFile(File file) {
        this.file = file;
    }

    /** Lists the novels. An .epub has one, a backup can have many. */
    public List<Found> contents() throws BookException, IOException {
        List<Found> found = new ArrayList<>();
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.getEntry("META-INF/container.xml") != null) {
                List<Chapter> chapters = new ArrayList<>();
                found.add(new Found(EPUB, readEpub(zip, chapters), chapters.size()));
                return found;
            }
            for (Novel novel : novels(zip)) {
                if (!novel.chapters.isEmpty()) {
                    found.add(new Found(novel.id, novel.title, novel.chapters.size()));
                }
            }
        } catch (ZipException e) {
            throw new BookException("This isn't an LNReader backup or an EPUB.");
        }
        if (found.isEmpty()) {
            throw new BookException("There are no downloaded chapters in this file. In LNReader, "
                    + "download them first. Then make a backup with Library data and "
                    + "Downloaded chapters.");
        }
        found.sort(Comparator.comparing(f -> f.title.toLowerCase()));
        return found;
    }

    /** Reads one novel. Big zips inside the backup are unpacked into the folder. */
    public List<Chapter> read(Found novel, File folder) throws BookException, IOException {
        List<Chapter> chapters = new ArrayList<>();
        try (ZipFile zip = new ZipFile(file)) {
            if (novel.key.equals(EPUB)) readEpub(zip, chapters);
            else readBackup(zip, novel.key, folder, chapters);
        }
        if (chapters.isEmpty()) throw new BookException("No English chapters were found "
                + "in this file. A Chinese novel must be translated on the computer first.");
        Cleaner.removeNotes(chapters);
        return ChapterFinder.cutLong(chapters);
    }

    // --- LNReader backup ---------------------------------------------------

    private static final class Novel {
        String id, plugin, title;
        final List<JSONObject> chapters = new ArrayList<>();
    }

    private static List<Novel> novels(ZipFile zip) throws IOException {
        List<Novel> novels = new ArrayList<>();
        for (ZipEntry entry : Collections.list(zip.entries())) {
            if (!entry.getName().matches("NovelAndChapters/[^/]+\\.json")) continue;
            try {
                JSONObject json = new JSONObject(text(zip, entry));
                Novel novel = new Novel();
                novel.id = json.get("id").toString(); // a number, used as a folder name
                novel.plugin = json.getString("pluginId");
                novel.title = json.getString("name").trim();
                JSONArray chapters = json.getJSONArray("chapters");
                for (int i = 0; i < chapters.length(); i++) {
                    JSONObject chapter = chapters.getJSONObject(i);
                    // SQLite has no true and false, so older versions write 1 and 0.
                    if (chapter.optBoolean("isDownloaded") || chapter.optInt("isDownloaded") == 1) {
                        novel.chapters.add(chapter);
                    }
                }
                novel.chapters.sort(Comparator
                        .comparingInt((JSONObject c) -> number(c.optString("page", "1")))
                        .thenComparingInt(c -> c.optInt("position"))
                        .thenComparingInt(c -> c.optInt("id")));
                novels.add(novel);
            } catch (JSONException e) {
                // One damaged novel must not hide the others.
            }
        }
        return novels;
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void readBackup(ZipFile zip, String id, File folder, List<Chapter> chapters)
            throws BookException, IOException {
        Novel novel = null;
        for (Novel n : novels(zip)) if (n.id.equals(id)) novel = n;
        ZipEntry inside = zip.getEntry("novel-files.zip");
        if (inside == null) inside = zip.getEntry("download.zip"); // older versions
        if (novel == null || inside == null) {
            throw new BookException("This novel's chapters aren't in the backup. Make it again "
                    + "with Downloaded chapters turned on.");
        }
        File pages = File.createTempFile("pages", ".zip", folder);
        try {
            try (InputStream in = zip.getInputStream(inside);
                 OutputStream out = new FileOutputStream(pages)) {
                copy(in, out);
            }
            try (ZipFile files = new ZipFile(pages)) {
                for (JSONObject item : novel.chapters) {
                    String name = novel.plugin + "/" + novel.id + "/" + item.optString("id") + "/index.html";
                    ZipEntry entry = files.getEntry(name);
                    if (entry == null) entry = files.getEntry("Novels/" + name);
                    if (entry == null) continue;
                    String title = item.optString("name").trim();
                    List<Html> found = ChapterFinder.split(Html.parse(text(files, entry)), Map.of());
                    for (Html page : found) {
                        // LNReader's name is for the whole page. Chapters inside it have their own.
                        boolean whole = found.size() == 1 || page.heading.isEmpty();
                        add(chapters, Cleaner.chapter(page, whole ? title : ""));
                    }
                }
            }
        } finally {
            pages.delete();
        }
    }

    private static void add(List<Chapter> chapters, Chapter chapter) {
        if (chapter != null) chapters.add(chapter);
    }

    // --- EPUB ----------------------------------------------------------------

    private static String readEpub(ZipFile zip, List<Chapter> chapters)
            throws BookException, IOException {
        try {
            Document container = xml(zip, "META-INF/container.xml");
            String index = elements(container, "rootfile").get(0).getAttribute("full-path");
            Document book = xml(zip, index);
            String folder = index.contains("/") ? index.substring(0, index.lastIndexOf('/') + 1) : "";
            Map<String, Element> items = new HashMap<>();
            for (Element item : elements(book, "item")) items.put(item.getAttribute("id"), item);
            Map<String, Map<String, String>> contents = tableOfContents(zip, folder, items);
            for (Element ref : elements(book, "itemref")) {
                Element item = items.get(ref.getAttribute("idref"));
                if (item == null || (" " + item.getAttribute("properties") + " ").contains(" nav ")) continue;
                String path = path(folder, item.getAttribute("href"));
                ZipEntry page = zip.getEntry(path);
                if (page == null) continue;
                Map<String, String> inside = contents.getOrDefault(path, Map.of());
                List<Html> found = ChapterFinder.split(Html.parse(text(zip, page)), inside);
                for (Html part : found) {
                    // The title can be a picture. Then only the table of contents knows it.
                    boolean unknown = part.heading.isEmpty() && part == found.get(0);
                    add(chapters, Cleaner.chapter(part, unknown ? inside.getOrDefault("", "") : ""));
                }
            }
            List<Element> titles = elements(book, "title");
            String title = titles.isEmpty() ? "" : titles.get(0).getTextContent().trim();
            return title.isEmpty() ? "Novel" : title;
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            throw new BookException("This EPUB can't be read.");
        }
    }

    /**
     * Reads the table of contents: for each page, the names inside it and their
     * titles. The empty name is the start of the page.
     */
    private static Map<String, Map<String, String>> tableOfContents(ZipFile zip, String folder,
            Map<String, Element> items) {
        Map<String, Map<String, String>> contents = new HashMap<>();
        for (Element item : items.values()) {
            boolean modern = (" " + item.getAttribute("properties") + " ").contains(" nav ");
            if (!modern && !item.getAttribute("media-type").equals("application/x-dtbncx+xml")) continue;
            try {
                String file = path(folder, item.getAttribute("href"));
                String base = file.contains("/") ? file.substring(0, file.lastIndexOf('/') + 1) : "";
                for (Element entry : elements(xml(zip, file), modern ? "a" : "navPoint")) {
                    Element target = modern ? entry : first(entry, "content");
                    Element label = modern ? entry : first(entry, "text");
                    if (target == null || label == null) continue;
                    String[] link = target.getAttribute(modern ? "href" : "src").split("#", 2);
                    String title = label.getTextContent().replaceAll("\\s+", " ").trim();
                    if (title.isEmpty() || link[0].isEmpty()) continue;
                    contents.computeIfAbsent(path(base, link[0]), p -> new LinkedHashMap<>())
                            .putIfAbsent(link.length > 1 ? link[1] : "", title);
                }
            } catch (IOException | BookException | IllegalArgumentException e) {
                // A damaged table of contents: the pages themselves are enough.
            }
        }
        return contents;
    }

    private static Element first(Element parent, String name) {
        NodeList nodes = parent.getElementsByTagNameNS("*", name);
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
    }

    private static String path(String folder, String href) throws IOException {
        return resolve(folder + URLDecoder.decode(href.replace("+", "%2B"), "UTF-8"));
    }

    private static Document xml(ZipFile zip, String name) throws BookException, IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) throw new BookException("This EPUB can't be read.");
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().parse(
                    new ByteArrayInputStream(text(zip, entry).getBytes(StandardCharsets.UTF_8)));
        } catch (javax.xml.parsers.ParserConfigurationException | org.xml.sax.SAXException e) {
            throw new BookException("This EPUB can't be read.");
        }
    }

    private static List<Element> elements(Document document, String name) {
        NodeList nodes = document.getElementsByTagNameNS("*", name);
        List<Element> elements = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) elements.add((Element) nodes.item(i));
        return elements;
    }

    /** Turns OEBPS/text/../c1.xhtml into OEBPS/c1.xhtml. */
    private static String resolve(String path) {
        List<String> parts = new ArrayList<>();
        for (String part : path.split("/")) {
            if (part.equals("..") && !parts.isEmpty()) parts.remove(parts.size() - 1);
            else if (!part.equals(".") && !part.equals("..")) parts.add(part);
        }
        return String.join("/", parts);
    }

    // --- files -----------------------------------------------------------------

    private static String text(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out);
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            return text.startsWith("\ufeff") ? text.substring(1) : text;
        }
    }

    public static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[1 << 16];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
    }
}
