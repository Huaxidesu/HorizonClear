package dev.dsmnh.horizon.clear.item;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class BinGenerationStoreTest {
    private static final Charset UTF8 = Charset.forName("UTF-8");

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    private File newRoot(String name) throws IOException {
        File root = new File(temporary.getRoot(), name);
        assertTrue(root.mkdirs());
        return root;
    }

    private static Map<Integer, byte[]> payloads(String tag, int... pageValues) {
        Map<Integer, byte[]> out = new LinkedHashMap<Integer, byte[]>();
        for (int page = 0; page < pageValues.length; page++) {
            byte[] payload = new byte[64 + pageValues[page] % 17];
            for (int i = 0; i < payload.length; i++) payload[i] = (byte) (pageValues[page] + i * 31 + page);
            byte[] prefix = (tag + ":page" + page + ":").getBytes(UTF8);
            for (int i = 0; i < prefix.length && i < payload.length; i++) payload[i] = prefix[i];
            out.put(Integer.valueOf(page), payload);
        }
        return out;
    }

    private static String pageName(int page) {
        return String.format(java.util.Locale.ROOT, "public-%03d.hcz", Integer.valueOf(page));
    }

    private static byte[] unzip(File file) throws IOException {
        GZIPInputStream in = new GZIPInputStream(new FileInputStream(file));
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[256];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static byte[] read(File file) throws IOException {
        return Files.readAllBytes(file.toPath());
    }

    private static String pointer(File root) throws IOException {
        return new String(read(new File(root, "CURRENT")), UTF8);
    }

    private static void writeGzip(File target, byte[] payload) throws IOException {
        FileOutputStream fos = new FileOutputStream(target);
        GZIPOutputStream gz = new GZIPOutputStream(fos, 4096) {{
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
    }

    @Test
    public void firstCommitCreatesCompleteGenerationAndSwitchesPointer() throws Exception {
        File root = newRoot("first");
        byte[] legacy = "root-layout-stays-untouched".getBytes(UTF8);
        for (int page = 0; page < 3; page++) Files.write(new File(root, pageName(page)).toPath(), legacy);
        BinGenerationStore store = new BinGenerationStore(root, 3);
        assertEquals(root, store.activeDirectory());
        assertEquals(0L, store.activeGeneration());

        Map<Integer, byte[]> first = payloads("first", 3, 77, 9001);
        store.commit(first);

        File active = new File(new File(root, "generations"), "1");
        assertEquals(active, store.activeDirectory());
        assertEquals(1L, store.activeGeneration());
        assertEquals("1\n", pointer(root));
        for (int page = 0; page < 3; page++) {
            File written = new File(active, pageName(page));
            assertTrue(written.isFile());
            assertArrayEquals(first.get(Integer.valueOf(page)), unzip(written));
            assertArrayEquals(legacy, read(new File(root, pageName(page))));
        }
    }

    @Test
    public void failedCommitLeavesPreviousPointerAndActiveDirectory() throws Exception {
        File root = newRoot("failed");
        BinGenerationStore store = new BinGenerationStore(root, 3);
        Map<Integer, byte[]> first = payloads("first", 11, 22, 33);
        store.commit(first);
        final File firstGeneration = store.activeDirectory();

        final AtomicInteger writes = new AtomicInteger();
        BinGenerationStore.PageWriter failing = new BinGenerationStore.PageWriter() {
            public void write(File target, byte[] payload) throws IOException {
                if (writes.incrementAndGet() == 2) throw new IOException("injected page failure");
                writeGzip(target, payload);
            }
        };
        BinGenerationStore faulty = new BinGenerationStore(root, 3, failing);
        assertEquals(firstGeneration, faulty.activeDirectory());
        IOException error = null;
        try {
            faulty.commit(payloads("second", 44, 55, 66));
        } catch (IOException expected) {
            error = expected;
        }
        assertNotNull("failed commit must throw IOException", error);
        assertEquals(2, writes.get());
        assertEquals("1\n", pointer(root));
        assertEquals(firstGeneration, faulty.activeDirectory());
        assertEquals(1L, faulty.activeGeneration());
        for (int page = 0; page < 3; page++) assertArrayEquals(first.get(Integer.valueOf(page)), unzip(new File(firstGeneration, pageName(page))));
        File orphan = new File(new File(root, "generations"), "2");
        assertTrue(orphan.isDirectory());
        assertEquals(firstGeneration, new BinGenerationStore(root, 3).activeDirectory());
    }

    @Test
    public void loadsHighestCompleteGenerationWhenPointerMissingOrCorrupt() throws Exception {
        File root = newRoot("recovery");
        BinGenerationStore store = new BinGenerationStore(root, 3);
        Map<Integer, byte[]> first = payloads("durable", 1, 2, 3);
        store.commit(first);
        File generationOne = store.activeDirectory();
        File orphan = new File(new File(root, "generations"), "2");
        assertTrue(orphan.mkdirs());
        Files.copy(new File(generationOne, pageName(0)).toPath(), new File(orphan, pageName(0)).toPath());
        Files.copy(new File(generationOne, pageName(1)).toPath(), new File(orphan, pageName(1)).toPath());
        assertFalse(new File(orphan, pageName(2)).exists());

        File pointer = new File(root, "CURRENT");
        assertTrue(pointer.delete());
        BinGenerationStore missing = new BinGenerationStore(root, 3);
        assertEquals(generationOne, missing.activeDirectory());
        assertEquals(1L, missing.activeGeneration());

        for (String bad : new String[]{"this is not a generation\n", "", "-2\n", "2\n", "999\n"}) {
            Files.write(pointer.toPath(), bad.getBytes(UTF8));
            BinGenerationStore recovered = new BinGenerationStore(root, 3);
            assertEquals("pointer=" + bad, generationOne, recovered.activeDirectory());
            assertEquals("pointer=" + bad, 1L, recovered.activeGeneration());
        }

        File emptyRoot = newRoot("legacy-fallback");
        Files.write(new File(emptyRoot, pageName(0)).toPath(), "legacy-root-page".getBytes(UTF8));
        BinGenerationStore legacy = new BinGenerationStore(emptyRoot, 3);
        assertEquals(emptyRoot, legacy.activeDirectory());
        assertEquals(0L, legacy.activeGeneration());
    }

    @Test
    public void nextCommitBecomesActiveAndInactiveCleanupKeepsIt() throws Exception {
        File root = newRoot("cleanup");
        BinGenerationStore store = new BinGenerationStore(root, 3);
        Map<Integer, byte[]> first = payloads("one", 1, 4, 9);
        store.commit(first);
        File generationOne = store.activeDirectory();
        Map<Integer, byte[]> second = payloads("two", 8, 15, 16);
        store.commit(second);
        File generationTwo = store.activeDirectory();
        assertEquals(new File(new File(root, "generations"), "2"), generationTwo);
        assertNotEquals(generationOne, generationTwo);
        assertEquals("2\n", pointer(root));
        assertEquals(2L, store.activeGeneration());
        for (int page = 0; page < 3; page++) assertArrayEquals(second.get(Integer.valueOf(page)), unzip(new File(generationTwo, pageName(page))));
        assertFalse("previous generation is cleared after successful pointer switch", generationOne.exists());

        store.deleteInactive();
        assertEquals(generationTwo, store.activeDirectory());
        for (int page = 0; page < 3; page++) assertTrue(new File(generationTwo, pageName(page)).isFile());
        assertEquals(generationTwo, new BinGenerationStore(root, 3).activeDirectory());
    }

    @Test
    public void inactiveCleanupFailureDoesNotUndoCommittedGeneration() throws Exception {
        File root = newRoot("cleanup-failure");
        BinGenerationStore.Cleaner refusing = new BinGenerationStore.Cleaner() {
            public void clean(File generationDirectory) throws IOException {
                throw new IOException("injected cleanup refusal");
            }
        };
        BinGenerationStore store = new BinGenerationStore(root, 3, BinGenerationStore.GZIP_WRITER, refusing);
        Map<Integer, byte[]> first = payloads("one", 3, 2, 1);
        store.commit(first);
        File generationOne = store.activeDirectory();
        Map<Integer, byte[]> second = payloads("two", 99, 42, 7);
        store.commit(second);
        File generationTwo = store.activeDirectory();
        assertEquals("2\n", pointer(root));
        assertEquals(generationTwo, store.activeDirectory());
        assertEquals(2L, store.activeGeneration());
        assertTrue("the unremovable old directory may remain", generationOne.isDirectory());
        for (int page = 0; page < 3; page++) assertArrayEquals(second.get(Integer.valueOf(page)), unzip(new File(generationTwo, pageName(page))));
        store.deleteInactive();
        assertEquals(generationTwo, store.activeDirectory());
        assertEquals(generationTwo, new BinGenerationStore(root, 3).activeDirectory());
    }
}
