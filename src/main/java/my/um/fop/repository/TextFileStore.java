package my.um.fop.repository;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

/**
 * Low-level text file helper shared by all repositories.
 * Reads a text file into a manually grown {@code String[]} and writes
 * files atomically (write to a temp file, then rename).
 */
public final class TextFileStore {

    /**
     * Utility class, never instantiated.
     */
    private TextFileStore() {
    }

    /**
     * Reads all lines of the given UTF-8 text file into an exact-size
     * {@code String[]} (grown manually by doubling while reading).
     *
     * @param f the file to read
     * @return the lines of the file, or an empty array if the file does not exist
     * @throws IOException if the file exists but cannot be read
     */
    public static String[] readLines(File f) throws IOException {
        if (f == null || !f.exists() || f.isDirectory()) {
            return new String[0];
        }
        String[] lines = new String[16];
        int count = 0;
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
        try {
            String line = reader.readLine();
            while (line != null) {
                if (count == lines.length) {
                    String[] bigger = new String[lines.length * 2];
                    for (int i = 0; i < count; i++) {
                        bigger[i] = lines[i];
                    }
                    lines = bigger;
                }
                lines[count] = line;
                count++;
                line = reader.readLine();
            }
        } finally {
            reader.close();
        }
        String[] exact = new String[count];
        for (int i = 0; i < count; i++) {
            exact[i] = lines[i];
        }
        return exact;
    }

    /**
     * Atomically writes the first {@code count} lines to {@code target}:
     * writes to {@code <name>.txt.tmp}, closes it, then renames it over the
     * target. If the rename fails the target is deleted and the rename is
     * retried; if that also fails the temp file is stream-copied over the
     * target and then deleted. If everything fails an {@code IOException}
     * is thrown.
     *
     * @param target the destination file
     * @param lines  the lines to write
     * @param count  how many entries of {@code lines} to write
     * @throws IOException if the file cannot be written by any means
     */
    public static synchronized void writeAtomic(File target, String[] lines, int count) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        File tmp = new File(parent, target.getName() + ".tmp");
        OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(tmp), StandardCharsets.UTF_8);
        try {
            for (int i = 0; i < count; i++) {
                writer.write(lines[i]);
                writer.write("\n");
            }
            writer.flush();
        } finally {
            writer.close();
        }
        if (tmp.renameTo(target)) {
            return;
        }
        if (target.exists()) {
            target.delete();
            if (tmp.renameTo(target)) {
                return;
            }
        }
        streamCopy(tmp, target);
        tmp.delete();
    }

    /**
     * Copies {@code source} to {@code target} byte by byte with a buffer,
     * throwing an {@code IOException} if the copy fails partway.
     *
     * @param source the file to copy from
     * @param target the file to copy to
     * @throws IOException if reading or writing fails
     */
    private static void streamCopy(File source, File target) throws IOException {
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new FileInputStream(source);
            out = new FileOutputStream(target);
            byte[] buffer = new byte[8192];
            int read = in.read(buffer);
            while (read != -1) {
                out.write(buffer, 0, read);
                read = in.read(buffer);
            }
            out.flush();
        } catch (IOException e) {
            throw new IOException("Failed to write " + target.getName() + ": " + e.getMessage());
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // best effort close
                }
            }
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // best effort close
                }
            }
        }
    }
}
