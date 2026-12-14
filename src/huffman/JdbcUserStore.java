package huffman;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;

/** Users saved in the MySQL/MariaDB table "users" (JDBC, PreparedStatement only - no SQL injection). */
public final class JdbcUserStore implements UserStore {

    private final Db db;

    public JdbcUserStore(Db db) { this.db = db; }

    @Override
    public String[] find(String username) {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("SELECT salt, pass_hash FROM users WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new String[] {rs.getString(1), rs.getString(2)} : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean insert(String username, String salt, String hash) {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("INSERT INTO users (username, salt, pass_hash) VALUES (?,?,?)")) {
            ps.setString(1, username);
            ps.setString(2, salt);
            ps.setString(3, hash);
            ps.executeUpdate();
            return true;
        } catch (SQLIntegrityConstraintViolationException dup) {
            return false;
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) return false;      // duplicate key
            throw new IllegalStateException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public void updateHash(String username, String salt, String hash) {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("UPDATE users SET salt = ?, pass_hash = ? WHERE username = ?")) {
            ps.setString(1, salt);
            ps.setString(2, hash);
            ps.setString(3, username);
            if (ps.executeUpdate() == 0) throw new IllegalArgumentException("No such user.");
        } catch (SQLException e) {
            throw new IllegalStateException("Database error: " + e.getMessage(), e);
        }
    }

    @Override
    public java.util.List<String[]> listUsers() {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        try (Connection c = db.connect(); java.sql.Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT username, created_at FROM users ORDER BY created_at, username")) {
            while (rs.next()) out.add(new String[] {rs.getString(1), String.valueOf(rs.getTimestamp(2))});
        } catch (SQLException e) {
            throw new IllegalStateException("Database error: " + e.getMessage(), e);
        }
        return out;
    }

    @Override
    public boolean delete(String username) {
        try (Connection c = db.connect(); PreparedStatement ps = c.prepareStatement("DELETE FROM users WHERE username = ?")) {
            ps.setString(1, username);
            return ps.executeUpdate() > 0;        // the user's records go too (ON DELETE CASCADE)
        } catch (SQLException e) {
            throw new IllegalStateException("Database error: " + e.getMessage(), e);
        }
    }
}
