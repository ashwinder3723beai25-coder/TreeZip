package huffman;

/** Where user accounts (name, salt, password hash) are saved. */
public interface UserStore {

    /** Returns {salt, hash} for the user, or null if there is no such user. */
    String[] find(String username);

    /** Saves a new user. Returns false if the username already exists. */
    boolean insert(String username, String salt, String hash);

    /** Replaces the salt and hash of an existing user (used when the password is changed). */
    void updateHash(String username, String salt, String hash);

    /** All users as {username, created} (created may be empty if the store does not know it). */
    java.util.List<String[]> listUsers();

    /** Deletes a user. Returns false if there was no such user. */
    boolean delete(String username);
}
