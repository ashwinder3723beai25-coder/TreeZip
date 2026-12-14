package huffman;

import java.util.List;

/**
 * Where compression records are saved.
 *
 * Right now FileRecordStore (a plain text file, Java only) implements it.
 * For Project Evaluation 2 a JdbcRecordStore (MySQL) can implement the same
 * interface, and nothing else in the project has to change.
 */
public interface RecordStore {

    /** Saves a record and returns it with its new id. */
    CompressionRecord add(CompressionRecord r);

    /** All records of one user, newest first. */
    List<CompressionRecord> list(String user);

    /** One record, or null if it does not exist or belongs to another user. */
    CompressionRecord get(String user, long id);

    /** Deletes a record. Returns true if something was deleted. */
    boolean delete(String user, long id);

    /**
     * Makes a record public under a secret link token. If it is already shared, the existing
     * token is returned and newToken is ignored. Returns null if the record is not found.
     */
    String share(String user, long id, String newToken);

    /** Turns the public link off. Returns true if the record exists and was shared. */
    boolean unshare(String user, long id);

    /** The record behind a public link token, or null. */
    CompressionRecord getShared(String token);

    /** For the admin page: username -> {number of records, original bytes, compressed bytes}. */
    java.util.Map<String, long[]> usage();

    /** Deletes every record of a user. Returns how many were deleted. */
    int deleteAll(String user);
}
