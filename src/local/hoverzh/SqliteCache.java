package local.hoverzh;

import org.sqlite.jdbc4.JDBC4Connection;
import org.sqlite.SQLiteErrorCode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;

/** Short-lived connections on the document's IO dispatcher. No project files or raw source keys. */
final class SqliteCache {
    static final int LIMIT = 4096;
    private final Path file;
    private final String namespace;
    private final int limit;
    private volatile boolean failed;
    private volatile String clearError = "";

    SqliteCache(Path file, String namespace, int limit) {
        this.file = file;
        this.namespace = namespace + "\n";
        this.limit = limit;
    }

    static String digest(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private Connection open() throws SQLException {
        var options = new Properties();
        options.setProperty("busy_timeout", "150");
        return new JDBC4Connection("jdbc:sqlite:" + file, file.toString(), options);
    }

    synchronized Map<String,String> read(Collection<String> inputs) {
        var output = new HashMap<String,String>();
        if (inputs.isEmpty() || !Files.isRegularFile(file)) return output;
        try (var conn = open();
             var query = conn.prepareStatement("SELECT zh FROM translations WHERE id=? AND length(zh) BETWEEN 1 AND 5000")) {
            for (String input : inputs) {
                query.setString(1, digest(namespace + input));
                try (var row = query.executeQuery()) {
                    if (row.next()) {
                        String zh = row.getString(1);
                        if (Translator.usable(zh)) output.put(input, zh);
                    }
                }
            }
            failed = false;
        } catch (SQLException | LinkageError | RuntimeException e) {
            failed = true;
        }
        return output;
    }

    synchronized void put(String input, String zh) {
        if (!Translator.usable(zh)) return;
        try {
            Files.createDirectories(file.getParent());
            try (var conn = open(); var statement = conn.createStatement()) {
                conn.setAutoCommit(false);
                statement.execute("CREATE TABLE IF NOT EXISTS translations (id TEXT PRIMARY KEY, zh TEXT NOT NULL)");
                try (var write = conn.prepareStatement("INSERT OR REPLACE INTO translations(id,zh) VALUES (?,?)")) {
                    write.setString(1, digest(namespace + input));
                    write.setString(2, zh);
                    write.executeUpdate();
                }
                statement.executeUpdate("DELETE FROM translations WHERE rowid <= " +
                        "(SELECT rowid FROM translations ORDER BY rowid DESC LIMIT 1 OFFSET " + limit + ")");
                conn.commit();
                failed = false;
            }
        } catch (IOException | SQLException | LinkageError | RuntimeException e) {
            failed = true; // Unavailable native driver or read-only storage: keep memory caching.
        }
    }

    boolean failed() { return failed; }
    String clearError() { return clearError; }

    private void resetTable() throws SQLException {
        try (var conn = open(); var statement = conn.createStatement()) {
            statement.execute("PRAGMA secure_delete = ON");
            conn.setAutoCommit(false);
            statement.execute("DROP TABLE IF EXISTS translations");
            statement.execute("CREATE TABLE translations (id TEXT PRIMARY KEY, zh TEXT NOT NULL)");
            conn.commit();
        }
    }

    private boolean hasSidecars() {
        for (String suffix : new String[]{"-wal", "-shm", "-journal"}) {
            if (!Files.notExists(file.resolveSibling(file.getFileName() + suffix), LinkOption.NOFOLLOW_LINKS))
                return true;
        }
        return false;
    }

    synchronized boolean clear() {
        clearError = "无法清空磁盘缓存，请检查文件权限或 SQLite 驱动。";
        try {
            if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Expected a regular cache file");
                try {
                    resetTable();
                } catch (SQLException e) {
                    int code = e.getErrorCode() & 0xff;
                    if (code == SQLiteErrorCode.SQLITE_BUSY.code || code == SQLiteErrorCode.SQLITE_LOCKED.code)
                        clearError = "磁盘缓存正在使用，请稍后重试。";
                    if (code != SQLiteErrorCode.SQLITE_CORRUPT.code && code != SQLiteErrorCode.SQLITE_NOTADB.code)
                        throw e;
                    // Only an explicit clear can discard a corrupt database. Never remove journals
                    // or replace a file on a busy, read-only, permission or generic I/O error.
                    clearError = "缓存已损坏且暂时无法重建，请关闭其他 IDE 实例并检查权限。";
                    if (hasSidecars()) throw e;
                    Files.delete(file);
                    resetTable();
                }
            }
            failed = false;
            clearError = "";
            return true;
        } catch (SQLException | IOException | LinkageError | RuntimeException e) {
            failed = true;
            return false;
        }
    }
}
