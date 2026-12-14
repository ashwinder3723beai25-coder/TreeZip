package huffman;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/** Settings from environment variables, or from config.properties in the project folder. */
public final class Config {

    private static final Properties PROPS = new Properties();

    static {
        Path f = Paths.get("config.properties");
        if (Files.isRegularFile(f)) {
            try (InputStream in = Files.newInputStream(f)) {
                PROPS.load(in);
            } catch (IOException e) {
                System.err.println("Could not read config.properties: " + e.getMessage());
            }
        }
    }

    private Config() {}

    /** Environment variable first, then the properties file. Returns null if neither is set. */
    public static String get(String envName, String key) {
        String v = System.getenv(envName);
        if (v == null || v.isBlank()) v = PROPS.getProperty(key);
        return v == null || v.isBlank() ? null : v.trim();
    }

    /** True if this user is listed in ADMIN_USER / admin.user (comma separated, not case sensitive). */
    public static boolean isAdmin(String username) {
        String list = get("ADMIN_USER", "admin.user");
        if (list == null || username == null) return false;
        for (String a : list.split(",")) if (a.trim().equalsIgnoreCase(username)) return true;
        return false;
    }
}
