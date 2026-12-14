package huffman;

import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * User accounts and login sessions (JDK only).
 *
 *  - Users are saved through a UserStore: data/users.txt (FileUserStore) or MySQL (JdbcUserStore).
 *  - Passwords are never stored. Only a salted PBKDF2-HMAC-SHA256 hash is kept.
 *  - After login the server gives the browser a random session token (cookie).
 */
public final class Auth {

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{3,20}");
    private static final int ITERATIONS = 65_536;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserStore users;
    private final Map<String, String> sessions = new ConcurrentHashMap<>(); // token -> name

    /** Users saved in the given store (file or database). */
    public Auth(UserStore users) { this.users = users; }

    /** Users saved in a text file (the original behaviour). */
    public Auth(Path file) { this(new FileUserStore(file)); }

    public Auth() { this(new FileUserStore()); }

    // --------------------------------------------------------------- hashing

    private static byte[] hash(String password, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // --------------------------------------------------------------- sign up / login

    /** Creates an account. Throws IllegalArgumentException with a user-friendly message. */
    public synchronized void signup(String username, String password) {
        if (username == null || !USERNAME.matcher(username).matches())
            throw new IllegalArgumentException("Username must be 3-20 letters, digits or underscore.");
        if (password == null || password.length() < 6)
            throw new IllegalArgumentException("Password must be at least 6 characters.");
        String key = username.toLowerCase();
        if (users.find(key) != null) throw new IllegalArgumentException("That username is already taken.");

        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        String s = Base64.getEncoder().encodeToString(salt);
        String h = Base64.getEncoder().encodeToString(hash(password, salt));
        if (!users.insert(key, s, h)) throw new IllegalArgumentException("That username is already taken.");
    }

    /** Checks the password and returns a new session token. */
    public String login(String username, String password) {
        String[] rec = username == null ? null : users.find(username.toLowerCase());
        // Always compute a hash so a wrong username takes the same time as a wrong password.
        byte[] salt = rec != null ? Base64.getDecoder().decode(rec[0]) : new byte[16];
        byte[] got = hash(password == null ? "" : password, salt);
        boolean ok = rec != null && MessageDigest.isEqual(got, Base64.getDecoder().decode(rec[1]));
        if (!ok) throw new IllegalArgumentException("Wrong username or password.");

        byte[] t = new byte[32];
        RANDOM.nextBytes(t);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(t);
        sessions.put(token, username.toLowerCase());
        return token;
    }

    /**
     * Changes a password after checking the current one. All other login sessions of this
     * user are ended; the session in keepToken stays logged in.
     */
    public synchronized void changePassword(String username, String oldPassword, String newPassword, String keepToken) {
        String[] rec = username == null ? null : users.find(username.toLowerCase());
        byte[] salt = rec != null ? Base64.getDecoder().decode(rec[0]) : new byte[16];
        byte[] got = hash(oldPassword == null ? "" : oldPassword, salt);
        if (rec == null || !MessageDigest.isEqual(got, Base64.getDecoder().decode(rec[1])))
            throw new IllegalArgumentException("Current password is wrong.");
        if (newPassword == null || newPassword.length() < 6)
            throw new IllegalArgumentException("New password must be at least 6 characters.");

        byte[] fresh = new byte[16];
        RANDOM.nextBytes(fresh);
        users.updateHash(username.toLowerCase(), Base64.getEncoder().encodeToString(fresh),
                Base64.getEncoder().encodeToString(hash(newPassword, fresh)));
        final String name = username.toLowerCase();
        sessions.entrySet().removeIf(e -> e.getValue().equals(name) && !e.getKey().equals(keepToken));
    }

    /** All users as {username, created}. */
    public java.util.List<String[]> listUsers() { return users.listUsers(); }

    /** Deletes a user and ends all of their sessions. Returns false if there was no such user. */
    public synchronized boolean deleteUser(String username) {
        final String name = username == null ? "" : username.toLowerCase();
        boolean removed = users.delete(name);
        sessions.entrySet().removeIf(e -> e.getValue().equals(name));
        return removed;
    }

    public void logout(String token) {
        if (token != null) sessions.remove(token);
    }

    /** Returns the username for a session token, or null if not logged in. */
    public String userFor(String token) {
        return token == null ? null : sessions.get(token);
    }

    /** Extracts the SESSION cookie value from a Cookie header (may be null). */
    public static String tokenFromCookie(String cookieHeader) {
        if (cookieHeader == null) return null;
        for (String part : cookieHeader.split(";")) {
            String p = part.trim();
            if (p.startsWith("SESSION=")) return p.substring(8);
        }
        return null;
    }
}
