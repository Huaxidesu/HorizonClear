package dev.dsmnh.horizon.clear.item;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/** Versioned directories for the public bin. CURRENT is the single atomic commit point. */
public final class BinGenerationStore {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Charset ASCII = Charset.forName("US-ASCII");

    interface PageWriter {
        void write(File target, byte[] payload) throws IOException;
    }

    interface Cleaner {
        void clean(File generationDirectory) throws IOException;
    }

    static final PageWriter GZIP_WRITER = new PageWriter() {
        public void write(File target, byte[] payload) throws IOException {
            File temp = new File(target.getParentFile(), target.getName() + ".tmp");
            try {
                FileOutputStream fos = new FileOutputStream(temp);
                GZIPOutputStream gz = new GZIPOutputStream(fos, 8192) {{
                    def.setLevel(1);
                }};
                try {
                    gz.write(payload);
                    gz.finish();
                    gz.flush();
                    fos.getFD().sync();
                } finally {
                    gz.close();
                }
                try {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp.toPath());
            }
        }
    };

    static final Cleaner DEFAULT_CLEANER = new Cleaner() {
        public void clean(File generationDirectory) throws IOException {
            Path start = generationDirectory.toPath();
            if (!Files.exists(start)) return;
            Files.walkFileTree(start, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
                    if (failure != null) throw failure;
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    };

    private final File root;
    private final File generationsDirectory;
    private final File pointerFile;
    private final int pageCount;
    private final PageWriter writer;
    private final Cleaner cleaner;
    private File activeDirectory;
    private long activeGeneration;
    private int cleanupFailures;

    public BinGenerationStore(File root, int pageCount) {
        this(root, pageCount, GZIP_WRITER, DEFAULT_CLEANER);
    }

    BinGenerationStore(File root, int pageCount, PageWriter writer) {
        this(root, pageCount, writer, DEFAULT_CLEANER);
    }

    BinGenerationStore(File root, int pageCount, PageWriter writer, Cleaner cleaner) {
        if (root == null) throw new IllegalArgumentException("root must not be null");
        if (pageCount < 1) throw new IllegalArgumentException("pageCount must be positive");
        if (writer == null || cleaner == null) throw new IllegalArgumentException("writer and cleaner must not be null");
        this.root = root.getAbsoluteFile();
        this.generationsDirectory = new File(this.root, "generations");
        this.pointerFile = new File(this.root, "CURRENT");
        this.pageCount = pageCount;
        this.writer = writer;
        this.cleaner = cleaner;
        selectActive();
    }

    public File activeDirectory() {
        return activeDirectory;
    }

    public long activeGeneration() {
        return activeGeneration;
    }

    public int inactiveCleanupFailures() {
        return cleanupFailures;
    }

    static String pageFileName(int page) {
        return String.format(Locale.ROOT, "public-%03d.hcz", Integer.valueOf(page));
    }

    private File generationDirectory(long id) {
        return new File(generationsDirectory, Long.toString(id));
    }

    private static Long numericName(String name) {
        if (name == null || name.length() == 0) return null;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < '0' || c > '9') return null;
        }
        try {
            long id = Long.parseLong(name);
            return id > 0 ? Long.valueOf(id) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Long readPointer() {
        if (!pointerFile.isFile()) return null;
        try {
            byte[] raw = Files.readAllBytes(pointerFile.toPath());
            if (raw.length == 0 || raw.length > 64) return null;
            String text = new String(raw, UTF8).trim();
            if (text.length() == 0) return null;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c < '0' || c > '9') return null;
            }
            long id = Long.parseLong(text);
            return id > 0 ? Long.valueOf(id) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean complete(File directory) {
        if (!directory.isDirectory()) return false;
        for (int page = 0; page < pageCount; page++) {
            if (!new File(directory, pageFileName(page)).isFile()) return false;
        }
        return true;
    }

    private long highestExistingGeneration() {
        File[] children = generationsDirectory.listFiles();
        long highest = 0;
        if (children != null) for (File child : children) {
            if (!child.isDirectory()) continue;
            Long id = numericName(child.getName());
            if (id != null && id.longValue() > highest) highest = id.longValue();
        }
        return highest;
    }

    private void selectActive() {
        Long pointer = readPointer();
        if (pointer != null) {
            File candidate = generationDirectory(pointer.longValue());
            if (complete(candidate)) {
                activeDirectory = candidate;
                activeGeneration = pointer.longValue();
                return;
            }
        }
        File[] children = generationsDirectory.listFiles();
        long best = 0;
        File bestDirectory = null;
        if (children != null) for (File child : children) {
            if (!child.isDirectory()) continue;
            Long id = numericName(child.getName());
            if (id == null || id.longValue() <= best || !complete(child)) continue;
            best = id.longValue();
            bestDirectory = child;
        }
        if (bestDirectory != null) {
            activeDirectory = bestDirectory.getAbsoluteFile();
            activeGeneration = best;
        } else {
            activeDirectory = root;
            activeGeneration = 0L;
        }
    }

    /** Writes every configured page, syncs each one and only then atomically publishes CURRENT. */
    public void commit(Map<Integer, byte[]> payloads) throws IOException {
        if (payloads == null || payloads.size() != pageCount) throw new IOException("commit must contain exactly " + pageCount + " pages");
        byte[][] ordered = new byte[pageCount][];
        for (int page = 0; page < pageCount; page++) {
            byte[] payload = payloads.get(Integer.valueOf(page));
            if (payload == null) throw new IOException("commit is missing page " + page);
            ordered[page] = payload;
        }
        long highest = highestExistingGeneration();
        if (highest == Long.MAX_VALUE) throw new IOException("generation identifier exhausted");
        long next = highest + 1L;
        if (!generationsDirectory.isDirectory() && !generationsDirectory.mkdirs()) throw new IOException("cannot create generations directory");
        File targetDirectory = generationDirectory(next);
        if (targetDirectory.exists() || !targetDirectory.mkdir()) throw new IOException("cannot create generation " + next);
        try {
            for (int page = 0; page < pageCount; page++) {
                File target = new File(targetDirectory, pageFileName(page));
                writer.write(target, ordered[page]);
                if (!target.isFile()) throw new IOException("page writer produced no file for page " + page);
            }
            writePointer(next);
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("generation write failed", e);
        }
        activeDirectory = targetDirectory;
        activeGeneration = next;
        deleteInactive();
    }

    private void writePointer(long generation) throws IOException {
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("cannot create store root");
        File temp = new File(root, "CURRENT.tmp");
        byte[] content = (Long.toString(generation) + "\n").getBytes(ASCII);
        try {
            FileOutputStream out = new FileOutputStream(temp);
            try {
                out.write(content);
                out.flush();
                out.getFD().sync();
            } finally {
                out.close();
            }
            Files.move(temp.toPath(), pointerFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    /** Best-effort removal of every non-active numbered directory; failures never undo a commit. */
    public void deleteInactive() {
        File[] children = generationsDirectory.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (!child.isDirectory() || numericName(child.getName()) == null) continue;
            if (activeGeneration > 0 && child.getAbsoluteFile().equals(activeDirectory)) continue;
            try {
                cleaner.clean(child);
            } catch (Throwable failure) {
                cleanupFailures++;
            }
        }
    }
}
