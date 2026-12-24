package io.github.iforgamer.novelvoice.book;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * The novels and their episodes, saved as files:
 *
 *   books/ID/book.json   the title, and the state of every episode
 *   books/ID/7.json      the text of episode 7, and what to leave out of it
 *   books/ID/fixes.json  how words are said, and lines to leave out everywhere
 *   books/ID/places.json bookmarks, and where you stopped
 *   books/ID/7.times.json  when the voice reads each paragraph of it
 *
 * The screens and the background work use the same object, so every method is
 * synchronized. Each one reads the file and writes it again. That is fast
 * enough here, and nothing can be out of date.
 */
public final class Library {
    public enum State { NEW, WAITING, WORKING, DONE, FAILED }

    public static final class Episode {
        public final int number, first, last;
        public State state = State.NEW;
        public int percent;
        public int seconds;
        public String error = "";
        public String audio = ""; // the address of the finished file
        public int position; // where you stopped, in seconds
        public boolean heard;
        public boolean loud; // made as loud as music, since version 1.7

        Episode(int number, int first, int last) {
            this.number = number;
            this.first = first;
            this.last = last;
        }

        public String chapters() {
            return first == last ? "Chapter " + first : "Chapters " + first + "–" + last;
        }
    }

    public static final class Book {
        public final String id, title;
        public final List<Episode> episodes = new ArrayList<>();
        String lastTitle = "";

        Book(String id, String title) {
            this.id = id;
            this.title = title;
        }

        public Episode episode(int number) {
            for (Episode e : episodes) if (e.number == number) return e;
            return null;
        }

        public int chapters() {
            return episodes.isEmpty() ? 0 : episodes.get(episodes.size() - 1).last;
        }

        public int count(State state) {
            int count = 0;
            for (Episode e : episodes) if (e.state == state) count++;
            return count;
        }
    }

    /** About 30 minutes, measured with Andrew at normal speed. */
    static final int EPISODE_CHARS = 31_500;
    private static final int MOST_STOPS = 10;

    private final File folder;

    public Library(File folder) {
        this.folder = folder;
    }

    // --- add -----------------------------------------------------------------

    /**
     * Saves a novel. A newer file of a novel that is already here adds only the
     * chapters after the last one, because sites limit how fast you can download.
     */
    public synchronized Book add(String title, List<Chapter> chapters) throws IOException {
        String id = id(title);
        Book book = load(id);
        int start = 0;
        if (book == null) book = new Book(id, title);
        else start = after(book, chapters);
        int number = book.episodes.size();
        for (int from = start; from < chapters.size(); ) {
            int to = from, length = 0;
            // Whole chapters only. Take one more while at least half of it fits.
            while (to < chapters.size()
                    && (to == from || length + chapters.get(to).length() / 2 <= EPISODE_CHARS)) {
                length += chapters.get(to++).length();
            }
            number++;
            saveText(id, number, chapters.subList(from, to));
            book.episodes.add(new Episode(number, from + 1, to));
            book.lastTitle = chapters.get(to - 1).title;
            from = to;
        }
        save(book);
        return book;
    }

    /** Finds the last chapter we have in the new list, by its title or else its number. */
    private static int after(Book book, List<Chapter> chapters) {
        int last = book.episodes.isEmpty() ? 0 : book.episodes.get(book.episodes.size() - 1).last;
        int best = -1;
        for (int i = 0; i < chapters.size(); i++) {
            boolean same = !book.lastTitle.isEmpty() && chapters.get(i).title.equals(book.lastTitle);
            if (same && (best < 0 || Math.abs(i + 1 - last) < Math.abs(best - last))) best = i + 1;
        }
        return best < 0 ? last : best;
    }

    private static String id(String title) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(title.getBytes(StandardCharsets.UTF_8));
            StringBuilder id = new StringBuilder();
            for (int i = 0; i < 8; i++) id.append(String.format("%02x", hash[i]));
            return id.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Android has it
        }
    }

    // --- read ------------------------------------------------------------------

    public synchronized List<Book> books() {
        File[] folders = folder.listFiles(File::isDirectory);
        List<Book> books = new ArrayList<>();
        if (folders == null) return books;
        Arrays.sort(folders, Comparator.comparingLong(File::lastModified).reversed());
        for (File f : folders) {
            Book book = load(f.getName());
            if (book != null) books.add(book);
        }
        return books;
    }

    /** The novel with this title, or null. */
    public synchronized Book withTitle(String title) {
        return load(id(title));
    }

    public synchronized Book book(String id) {
        return load(id);
    }

    public synchronized List<Chapter> text(String id, int number) throws IOException {
        try {
            JSONArray json = new JSONArray(read(new File(folder, id + "/" + number + ".json")));
            List<Chapter> chapters = new ArrayList<>();
            for (int i = 0; i < json.length(); i++) {
                JSONArray lines = json.getJSONObject(i).getJSONArray("paragraphs");
                List<String> paragraphs = new ArrayList<>();
                for (int n = 0; n < lines.length(); n++) paragraphs.add(lines.getString(n));
                Chapter chapter = new Chapter(json.getJSONObject(i).getString("title"), paragraphs);
                chapter.skip = json.getJSONObject(i).optBoolean("skip");
                JSONArray leftOut = json.getJSONObject(i).optJSONArray("leftOut");
                for (int n = 0; leftOut != null && n < leftOut.length(); n++) chapter.leftOut.add(leftOut.getInt(n));
                chapters.add(chapter);
            }
            return chapters;
        } catch (JSONException e) {
            throw new IOException("The text of this episode is damaged", e);
        }
    }

    /** The text for the voice: without what you left out in the preview. */
    public synchronized List<Chapter> spoken(String id, int number) throws IOException {
        List<Chapter> chapters = new ArrayList<>();
        Fixes fixes = fixes(id);
        for (Chapter c : text(id, number)) if (!c.skip) chapters.add(c.spoken(fixes));
        return chapters;
    }

    /** Saves what to leave out of one chapter. `index` is its place in the episode. */
    public synchronized void leaveOut(String id, int number, int index, boolean skip, Set<Integer> leftOut)
            throws IOException {
        List<Chapter> chapters = text(id, number);
        Chapter chapter = chapters.get(index);
        chapter.skip = skip;
        TreeSet<Integer> chosen = new TreeSet<>(leftOut); // it can be the same set
        chapter.leftOut.clear();
        chapter.leftOut.addAll(chosen);
        saveText(id, number, chapters);
    }

    public synchronized Fixes fixes(String id) {
        Fixes fixes = new Fixes();
        File file = new File(folder, id + "/fixes.json");
        if (!file.isFile()) return fixes;
        try {
            JSONObject json = new JSONObject(read(file));
            JSONArray words = json.getJSONArray("words"), lines = json.getJSONArray("lines");
            for (int i = 0; i < words.length(); i++) {
                fixes.words.put(words.getJSONArray(i).getString(0), words.getJSONArray(i).getString(1));
            }
            for (int i = 0; i < lines.length(); i++) fixes.lines.add(lines.getString(i));
        } catch (JSONException | IOException e) {
            // Damaged: the story can still be read without them.
        }
        return fixes;
    }

    public synchronized void saveFixes(String id, Fixes fixes) throws IOException {
        JSONArray words = new JSONArray();
        for (Map.Entry<String, String> word : fixes.words.entrySet()) {
            words.put(new JSONArray(List.of(word.getKey(), word.getValue())));
        }
        try {
            write(new File(folder, id + "/fixes.json"), new JSONObject().put("words", words)
                    .put("lines", new JSONArray(fixes.lines)).toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    // --- bookmarks and places --------------------------------------------------------

    /** The newest first. */
    public synchronized List<Place> places(String id) {
        List<Place> places = new ArrayList<>();
        File file = new File(folder, id + "/places.json");
        if (!file.isFile()) return places;
        try {
            JSONArray json = new JSONArray(read(file));
            for (int i = 0; i < json.length(); i++) {
                JSONObject item = json.getJSONObject(i);
                places.add(new Place(item.getInt("episode"), item.getInt("second"), item.optString("text"),
                        item.optLong("time"), item.optBoolean("bookmark")));
            }
        } catch (JSONException | IOException e) {
            // Damaged: the novel still works without them.
        }
        return places;
    }

    /** Saves a bookmark, or a place where you stopped. Of those only the last ones stay. */
    public synchronized void addPlace(String id, int number, int second, boolean bookmark, long now) throws IOException {
        Book book = load(id);
        Episode episode = book == null ? null : book.episode(number);
        if (episode == null) return;
        List<Line> lines = lines(id, episode);
        String text = lines.isEmpty() ? "" : lines.get(Line.at(lines, second)).text;
        Place place = new Place(number, second, text.substring(0, Math.min(200, text.length())), now, bookmark);
        List<Place> places = places(id);
        places.removeIf(place::near);
        places.add(0, place);
        int stops = 0;
        for (int i = 0; i < places.size(); i++) {
            if (!places.get(i).bookmark && ++stops > MOST_STOPS) places.remove(i--);
        }
        savePlaces(id, places);
    }

    public synchronized void removePlace(String id, Place place) throws IOException {
        List<Place> places = places(id);
        places.removeIf(p -> p.bookmark == place.bookmark && p.time == place.time
                && p.episode == place.episode && p.second == place.second);
        savePlaces(id, places);
    }

    private void savePlaces(String id, List<Place> places) throws IOException {
        try {
            JSONArray json = new JSONArray();
            for (Place p : places) {
                json.put(new JSONObject().put("episode", p.episode).put("second", p.second).put("text", p.text)
                        .put("time", p.time).put("bookmark", p.bookmark));
            }
            write(new File(folder, id + "/places.json"), json.toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    // --- search ------------------------------------------------------------------------

    /** Text that was found. `second` is -1 when the episode has no audio. */
    public static final class Hit {
        public final int episode, second, chapter, paragraph;
        public final String text;

        Hit(int episode, int second, int chapter, int paragraph, String text) {
            this.episode = episode;
            this.second = second;
            this.chapter = chapter;
            this.paragraph = paragraph;
            this.text = text;
        }
    }

    /** Small and big letters, and the kinds of quotation marks, are the same. */
    public static String simple(String text) {
        return text.replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"').toLowerCase(Locale.ROOT);
    }

    /** Finds text in one episode. One at a time, so the screens don't wait for a long search. */
    public synchronized List<Hit> search(String id, Episode episode, String wanted) {
        List<Hit> hits = new ArrayList<>();
        String query = simple(wanted.trim());
        if (query.isEmpty()) return hits;
        if (!episode.audio.isEmpty()) {
            for (Line line : lines(id, episode)) {
                if (simple(line.text).contains(query)) hits.add(new Hit(episode.number, (int) line.start, 0, 0, line.text));
            }
            return hits;
        }
        try {
            List<Chapter> chapters = text(id, episode.number);
            for (int c = 0; c < chapters.size(); c++) {
                Chapter chapter = chapters.get(c);
                if (simple(chapter.title).contains(query)) {
                    hits.add(new Hit(episode.number, -1, c, Chapter.TITLE, chapter.title));
                }
                for (int p = 0; p < chapter.paragraphs.size(); p++) {
                    String text = chapter.paragraphs.get(p);
                    if (simple(text).contains(query)) hits.add(new Hit(episode.number, -1, c, p, text));
                }
            }
        } catch (IOException e) {
            // One damaged episode must not end the search.
        }
        return hits;
    }

    // --- backup --------------------------------------------------------------------------

    private static final Pattern IN_BACKUP = Pattern.compile(
            "books/([0-9a-f]{16})/(?:book|fixes|places|\\d+|\\d+\\.times)\\.json");

    /** Writes every novel, without the audio. */
    public synchronized void backup(ZipOutputStream zip) throws IOException {
        for (Book book : books()) {
            File[] files = new File(folder, book.id).listFiles();
            if (files == null) continue;
            for (File file : files) {
                String name = "books/" + book.id + "/" + file.getName();
                if (!IN_BACKUP.matcher(name).matches()) continue;
                zip.putNextEntry(new ZipEntry(name));
                zip.write(Files.readAllBytes(file.toPath()));
                zip.closeEntry();
            }
        }
    }

    public interface Audio {
        /** Returns an address that can be played on this phone, or "". */
        String find(String novel, Episode episode);
    }

    /**
     * Brings back the novels of a backup. A novel that is here too is replaced, but
     * audio that is here stays. Returns how many novels came back.
     */
    public synchronized int restore(ZipFile zip, Audio audio) throws IOException {
        Map<String, List<ZipEntry>> found = new TreeMap<>();
        for (ZipEntry entry : Collections.list(zip.entries())) {
            Matcher name = IN_BACKUP.matcher(entry.getName()); // nothing else, and nothing outside our folder
            if (name.matches()) found.computeIfAbsent(name.group(1), id -> new ArrayList<>()).add(entry);
        }
        int count = 0;
        for (Map.Entry<String, List<ZipEntry>> novel : found.entrySet()) {
            String id = novel.getKey();
            Book old = load(id);
            Set<Integer> mine = new TreeSet<>(); // episodes with audio here, whose times fit that audio
            if (old != null) for (Episode e : old.episodes) if (!e.audio.isEmpty()) mine.add(e.number);
            novel.getValue().sort(Comparator.comparing(e -> e.getName().endsWith("/book.json"))); // that one last
            for (ZipEntry entry : novel.getValue()) {
                String file = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                if (file.endsWith(".times.json") && mine.contains(Integer.parseInt(file.replace(".times.json", "")))) continue;
                try (InputStream in = zip.getInputStream(entry)) {
                    ByteArrayOutputStream text = new ByteArrayOutputStream();
                    BookFile.copy(in, text);
                    write(new File(folder, id + "/" + file), text.toString("UTF-8"));
                }
            }
            Book book = load(id);
            if (book == null) continue;
            for (Episode e : book.episodes) {
                Episode here = old == null ? null : old.episode(e.number);
                if (here != null && !here.audio.isEmpty()) {
                    e.audio = here.audio;
                    e.seconds = here.seconds;
                    e.loud = here.loud;
                } else {
                    e.audio = audio.find(book.title, e);
                }
                e.state = e.audio.isEmpty() ? State.NEW : State.DONE;
                e.percent = 0;
                e.error = "";
            }
            save(book);
            count++;
        }
        return count;
    }

    /** Looks again for audio of episodes that have none. Returns how many were found. */
    public synchronized int findAudio(Audio audio) throws IOException {
        int found = 0;
        for (Book book : books()) {
            boolean changed = false;
            for (Episode e : book.episodes) {
                // Only what was made once: its length is known.
                if (!e.audio.isEmpty() || e.seconds == 0 || busy(e)) continue;
                e.audio = audio.find(book.title, e);
                if (e.audio.isEmpty()) continue;
                e.state = State.DONE;
                changed = true;
                found++;
            }
            if (changed) save(book);
        }
        return found;
    }

    /**
     * Forgets the audio of an episode, and returns the address of the file to
     * delete. Empty when there is nothing to delete.
     */
    public synchronized String forgetAudio(String id, int number) throws IOException {
        Book book = load(id);
        Episode episode = book == null ? null : book.episode(number);
        if (episode == null || episode.audio.isEmpty() || busy(episode)) return "";
        String audio = episode.audio;
        episode.audio = "";
        episode.state = State.NEW;
        episode.percent = 0;
        if (episode.heard) episode.position = 0; // or else you can go on when it is made again
        save(book);
        return audio;
    }

    /** The text to read along. Older episodes have no saved times, so those are guessed. */
    public synchronized List<Line> lines(String id, Episode episode) {
        try {
            File file = new File(folder, id + "/" + episode.number + ".times.json");
            if (!file.isFile()) return Line.guess(spoken(id, episode.number), episode.seconds);
            JSONArray json = new JSONArray(read(file));
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < json.length(); i++) {
                JSONObject item = json.getJSONObject(i);
                lines.add(new Line(item.getDouble("start"), item.getString("text"), item.optBoolean("title")));
            }
            return lines;
        } catch (JSONException | IOException e) {
            return new ArrayList<>(); // it can still be played
        }
    }

    public synchronized void saveLines(String id, int number, List<Line> lines) throws IOException {
        try {
            JSONArray json = new JSONArray();
            for (Line line : lines) {
                json.put(new JSONObject().put("start", line.start).put("text", line.text).put("title", line.title));
            }
            write(new File(folder, id + "/" + number + ".times.json"), json.toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** Remembers where you stopped. An episode stays "heard" when you play it again. */
    public synchronized void listened(String id, int number, int position, boolean toTheEnd) {
        Book book = load(id);
        Episode episode = book == null ? null : book.episode(number);
        if (episode == null) return;
        episode.position = position;
        episode.heard |= toTheEnd;
        try {
            save(book);
        } catch (IOException e) {
            // The phone is full. Losing a few seconds is better than stopping the story.
        }
    }

    // --- the queue ---------------------------------------------------------------

    /** Puts episodes in the queue. Those already waiting stay where they are. */
    public synchronized void queue(String id, List<Integer> numbers) throws IOException {
        Book book = load(id);
        if (book == null) return;
        for (Episode e : book.episodes) {
            if (numbers.contains(e.number) && e.state != State.WAITING && e.state != State.WORKING) {
                e.state = State.WAITING;
                e.percent = 0;
                e.error = "";
            }
        }
        save(book);
    }

    /** One episode to make, and its novel. */
    public static final class Job {
        public final Book book;
        public final Episode episode;

        Job(Book book, Episode episode) {
            this.book = book;
            this.episode = episode;
        }
    }

    /** The next episode. An interrupted one comes first, then the novels in order. */
    public synchronized Job next() {
        for (State state : new State[]{State.WORKING, State.WAITING}) {
            for (Book book : books()) {
                for (Episode e : book.episodes) if (e.state == state) return new Job(book, e);
            }
        }
        return null;
    }

    public synchronized int waiting() {
        int count = 0;
        for (Book b : books()) count += b.count(State.WAITING) + b.count(State.WORKING);
        return count;
    }

    private static boolean busy(Episode e) {
        return e.state == State.WAITING || e.state == State.WORKING;
    }

    /** Takes one episode out of the queue. The others go on. */
    public synchronized void cancel(String id, int number) throws IOException {
        update(id, number, e -> {
            e.state = e.audio.isEmpty() ? State.NEW : State.DONE;
            e.percent = 0;
        });
    }

    /** Takes every episode out of the queue. */
    public synchronized void stopAll() throws IOException {
        for (Book book : books()) {
            for (Episode e : book.episodes) {
                if (e.state == State.WAITING || e.state == State.WORKING) {
                    e.state = e.audio.isEmpty() ? State.NEW : State.DONE;
                }
            }
            save(book);
        }
    }

    public interface Change {
        void apply(Episode episode);
    }

    /** Changes one episode. Returns false when it is gone or was stopped. */
    public synchronized boolean update(String id, int number, Change change) throws IOException {
        Book book = load(id);
        Episode episode = book == null ? null : book.episode(number);
        if (episode == null || episode.state != State.WAITING && episode.state != State.WORKING) return false;
        change.apply(episode);
        save(book);
        return true;
    }

    /** Is the episode still in the queue? */
    public synchronized boolean wanted(String id, int number) {
        Book book = load(id);
        Episode e = book == null ? null : book.episode(number);
        return e != null && (e.state == State.WAITING || e.state == State.WORKING);
    }

    public synchronized void delete(String id) {
        File[] files = new File(folder, id).listFiles();
        if (files != null) for (File f : files) f.delete();
        new File(folder, id).delete();
    }

    // --- files -----------------------------------------------------------------

    private Book load(String id) {
        File file = new File(folder, id + "/book.json");
        if (!file.isFile()) return null;
        try {
            JSONObject json = new JSONObject(read(file));
            Book book = new Book(id, json.getString("title"));
            book.lastTitle = json.optString("lastTitle");
            JSONArray episodes = json.getJSONArray("episodes");
            for (int i = 0; i < episodes.length(); i++) {
                JSONObject item = episodes.getJSONObject(i);
                Episode e = new Episode(item.getInt("number"), item.getInt("first"), item.getInt("last"));
                e.state = State.valueOf(item.getString("state"));
                e.percent = item.optInt("percent");
                e.seconds = item.optInt("seconds");
                e.error = item.optString("error");
                e.audio = item.optString("audio");
                e.position = item.optInt("position");
                e.heard = item.optBoolean("heard");
                e.loud = item.optBoolean("loud");
                book.episodes.add(e);
            }
            return book;
        } catch (JSONException | IOException | IllegalArgumentException e) {
            return null;
        }
    }

    private void save(Book book) throws IOException {
        try {
            JSONArray episodes = new JSONArray();
            for (Episode e : book.episodes) {
                episodes.put(new JSONObject().put("number", e.number).put("first", e.first)
                        .put("last", e.last).put("state", e.state.name()).put("percent", e.percent)
                        .put("seconds", e.seconds).put("error", e.error).put("audio", e.audio)
                        .put("position", e.position).put("heard", e.heard)
                        .put("loud", e.loud));
            }
            write(new File(folder, book.id + "/book.json"), new JSONObject().put("title", book.title)
                    .put("lastTitle", book.lastTitle).put("episodes", episodes).toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private void saveText(String id, int number, List<Chapter> chapters) throws IOException {
        try {
            JSONArray json = new JSONArray();
            for (Chapter c : chapters) {
                json.put(new JSONObject().put("title", c.title).put("paragraphs", new JSONArray(c.paragraphs))
                        .put("skip", c.skip).put("leftOut", new JSONArray(c.leftOut)));
            }
            write(new File(folder, id + "/" + number + ".json"), json.toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** Writes to another name first, so a crash can't leave half a file. */
    private static void write(File file, String text) throws IOException {
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("No space to save the novel");
        File partial = new File(parent, file.getName() + ".new");
        try (FileOutputStream out = new FileOutputStream(partial)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (!partial.renameTo(file)) throw new IOException("The novel could not be saved");
    }
}
