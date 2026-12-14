package huffman;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Saves users in data/users.txt as   username:salt:hash   (the original storage, no database needed). */
public final class FileUserStore implements UserStore {

    private final Path file;
    private final Map<String, String[]> users = new ConcurrentHashMap<>();

    public FileUserStore(Path file) {
        this.file = file;
        try {
            if (Files.isRegularFile(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String[] p = line.split(":");
                    if (p.length == 3) users.put(p[0], new String[] {p[1], p[2]});
                }
            }
        } catch (IOException e) {
            System.err.println("Could not read users file: " + e.getMessage());
        }
    }

    public FileUserStore() { this(Paths.get("data", "users.txt")); }

    @Override
    public String[] find(String username) { return users.get(username); }

    @Override
    public synchronized boolean insert(String username, String salt, String hash) {
        if (users.containsKey(username)) return false;
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.write(file, (username + ":" + salt + ":" + hash + "\n").getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new IllegalStateException("Could not save user: " + e.getMessage());
        }
        users.put(username, new String[] {salt, hash});
        return true;
    }

    @Override
    public synchronized void updateHash(String username, String salt, String hash) {
        if (!users.containsKey(username)) throw new IllegalArgumentException("No such user.");
        users.put(username, new String[] {salt, hash});
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String[]> e : users.entrySet())
            sb.append(e.getKey()).append(':').append(e.getValue()[0]).append(':').append(e.getValue()[1]).append('\n');
        try {
            Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Could not save user: " + e.getMessage());
        }
    }

    @Override
    public synchronized java.util.List<String[]> listUsers() {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        for (String name : new java.util.TreeSet<>(users.keySet())) out.add(new String[] {name, ""});
        return out;
    }

    @Override
    public synchronized boolean delete(String username) {
        if (users.remove(username) == null) return false;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String[]> e : users.entrySet())
            sb.append(e.getKey()).append(':').append(e.getValue()[0]).append(':').append(e.getValue()[1]).append('\n');
        try {
            Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Could not save users: " + e.getMessage());
        }
        return true;
    }
}
