package huffman;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Compression history saved in the MySQL/MariaDB table "records". */
public final class JdbcRecordStore implements RecordStore {

    private static final int MAX_PER_USER = 100;   // oldest records are dropped after this

    private final Db db;

    public JdbcRecordStore(Db db) { this.db = db; }

    private static IllegalStateException fail(SQLException e) {
        return new IllegalStateException("Database error: " + e.getMessage(), e);
    }

    @Override
    public CompressionRecord add(CompressionRecord r) {
        r.created = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        String sql = "INSERT INTO records (username, created_at, preview, original_bytes, compressed_bytes,"
                + " unique_symbols, saved_percent, codes, bits) VALUES (?,?,?,?,?,?,?,?,?)";
        try (Connection c = db.connect()) {
            try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, r.user);
                ps.setString(2, r.created);
                ps.setString(3, r.preview);
                ps.setInt(4, r.originalBytes);
                ps.setInt(5, r.compressedBytes);
                ps.setInt(6, r.uniqueSymbols);
                ps.setDouble(7, r.savedPercent);
                ps.setString(8, Json.stringify(new java.util.LinkedHashMap<String, Object>(r.codes)));
                ps.setString(9, r.bits);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) r.id = keys.getLong(1);
                }
            }
            // keep only the newest MAX_PER_USER records for this user
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM records WHERE username = ? AND id NOT IN ("
                    + "SELECT id FROM (SELECT id FROM records WHERE username = ? ORDER BY id DESC LIMIT ?) keep)")) {
                ps.setString(1, r.user);
                ps.setString(2, r.user);
                ps.setInt(3, MAX_PER_USER);
                ps.executeUpdate();
            }
            return r;
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    @Override
    public List<CompressionRecord> list(String user) {
        // the long columns (codes, bits) are not needed for the history table; summary() only reads bit_count
        String sql = "SELECT id, created_at, preview, original_bytes, compressed_bytes, unique_symbols,"
                + " saved_percent, bits, share_token FROM records WHERE username = ? ORDER BY id DESC";
        List<CompressionRecord> out = new ArrayList<>();
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, user);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    CompressionRecord r = new CompressionRecord();
                    r.id = rs.getLong("id");
                    r.user = user;
                    r.created = rs.getString("created_at");
                    r.preview = rs.getString("preview");
                    r.originalBytes = rs.getInt("original_bytes");
                    r.compressedBytes = rs.getInt("compressed_bytes");
                    r.uniqueSymbols = rs.getInt("unique_symbols");
                    r.savedPercent = rs.getDouble("saved_percent");
                    r.bits = rs.getString("bits");
                    r.share = rs.getString("share_token");
                    out.add(r);
                }
            }
        } catch (SQLException e) {
            throw fail(e);
        }
        return out;
    }

    @Override
    @SuppressWarnings("unchecked")
    public CompressionRecord get(String user, long id) {
        String sql = "SELECT id, created_at, preview, original_bytes, compressed_bytes, unique_symbols,"
                + " saved_percent, codes, bits, share_token FROM records WHERE id = ? AND username = ?";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.setString(2, user);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                CompressionRecord r = new CompressionRecord();
                r.id = rs.getLong("id");
                r.user = user;
                r.created = rs.getString("created_at");
                r.preview = rs.getString("preview");
                r.originalBytes = rs.getInt("original_bytes");
                r.compressedBytes = rs.getInt("compressed_bytes");
                r.uniqueSymbols = rs.getInt("unique_symbols");
                r.savedPercent = rs.getDouble("saved_percent");
                for (Map.Entry<String, Object> e : ((Map<String, Object>) Json.parse(rs.getString("codes"))).entrySet()) {
                    r.codes.put(e.getKey(), (String) e.getValue());
                }
                r.bits = rs.getString("bits");
                r.share = rs.getString("share_token");
                return r;
            }
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    @Override
    public boolean delete(String user, long id) {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("DELETE FROM records WHERE id = ? AND username = ?")) {
            ps.setLong(1, id);
            ps.setString(2, user);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    @Override
    public String share(String user, long id, String newToken) {
        try (Connection c = db.connect()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE records SET share_token = ? WHERE id = ? AND username = ? AND share_token IS NULL")) {
                ps.setString(1, newToken);
                ps.setLong(2, id);
                ps.setString(3, user);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT share_token FROM records WHERE id = ? AND username = ?")) {
                ps.setLong(1, id);
                ps.setString(2, user);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString(1) : null;
                }
            }
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    @Override
    public boolean unshare(String user, long id) {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE records SET share_token = NULL WHERE id = ? AND username = ? AND share_token IS NOT NULL")) {
            ps.setLong(1, id);
            ps.setString(2, user);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public CompressionRecord getShared(String token) {
        if (token == null) return null;
        String sql = "SELECT id, username, created_at, preview, original_bytes, compressed_bytes, unique_symbols,"
                + " saved_percent, codes, bits, share_token FROM records WHERE share_token = ?";
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                CompressionRecord r = new CompressionRecord();
                r.id = rs.getLong("id");
                r.user = rs.getString("username");
                r.created = rs.getString("created_at");
                r.preview = rs.getString("preview");
                r.originalBytes = rs.getInt("original_bytes");
                r.compressedBytes = rs.getInt("compressed_bytes");
                r.uniqueSymbols = rs.getInt("unique_symbols");
                r.savedPercent = rs.getDouble("saved_percent");
                for (Map.Entry<String, Object> e : ((Map<String, Object>) Json.parse(rs.getString("codes"))).entrySet()) {
                    r.codes.put(e.getKey(), (String) e.getValue());
                }
                r.bits = rs.getString("bits");
                r.share = rs.getString("share_token");
                return r;
            }
        } catch (SQLException e) {
            throw fail(e);
        }
    }

    @Override
    public Map<String, long[]> usage() {
        Map<String, long[]> out = new java.util.HashMap<>();
        try (Connection c = db.connect(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT username, COUNT(*), SUM(original_bytes), SUM(compressed_bytes) FROM records GROUP BY username")) {
            while (rs.next()) out.put(rs.getString(1), new long[] {rs.getLong(2), rs.getLong(3), rs.getLong(4)});
        } catch (SQLException e) {
            throw fail(e);
        }
        return out;
    }

    @Override
    public int deleteAll(String user) {
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement("DELETE FROM records WHERE username = ?")) {
            ps.setString(1, user);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw fail(e);
        }
    }
}
