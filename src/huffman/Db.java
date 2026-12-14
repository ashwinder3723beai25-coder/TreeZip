package huffman;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Database connection settings + table creation (JDBC, MySQL/MariaDB).
 *
 * Settings come from environment variables or from a file named config.properties (see Config):
 *   DB_URL   e.g. jdbc:mysql://localhost:3306/treezip     (jdbc:mariadb://... also works)
 *   DB_USER  e.g. root
 *   DB_PASS  your password
 * If DB_URL is not set, the app keeps using plain files in data/ (no database needed).
 */
public final class Db {

    private final String url, user, pass;

    public Db(String url, String user, String pass) {
        this.url = url;
        this.user = user;
        this.pass = pass;
    }

    /** Reads settings. Returns null when no database is configured. */
    public static Db fromConfig() {
        String url = Config.get("DB_URL", "db.url");
        if (url == null) return null;
        String user = Config.get("DB_USER", "db.user");
        String pass = Config.get("DB_PASS", "db.pass");
        return new Db(url, user == null ? "root" : user, pass == null ? "" : pass);
    }

    public Connection connect() throws SQLException {
        // MySQL 8 commonly uses caching_sha2_password. The MariaDB JDBC driver
        // requires explicit permission to retrieve the server RSA public key
        // when the connection is not using TLS. This is suitable for the
        // local-development localhost connection used by this application.
        String connectionUrl = url;
        if (!connectionUrl.toLowerCase(java.util.Locale.ROOT).contains("allowpublickeyretrieval=")) {
            connectionUrl += (connectionUrl.contains("?") ? "&" : "?") + "allowPublicKeyRetrieval=true";
        }
        return DriverManager.getConnection(connectionUrl, user, pass);
    }

    /** Creates the tables if they do not exist yet. */
    public void createTables() {
        try (Connection c = connect(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS users ("
                    + "username VARCHAR(20) NOT NULL PRIMARY KEY,"
                    + "salt VARCHAR(64) NOT NULL,"
                    + "pass_hash VARCHAR(128) NOT NULL,"
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP"
                    + ") ENGINE=InnoDB");
            st.execute("CREATE TABLE IF NOT EXISTS records ("
                    + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                    + "username VARCHAR(20) NOT NULL,"
                    + "created_at VARCHAR(40) NOT NULL,"
                    + "preview VARCHAR(100) NOT NULL,"
                    + "original_bytes INT NOT NULL,"
                    + "compressed_bytes INT NOT NULL,"
                    + "unique_symbols INT NOT NULL,"
                    + "saved_percent DOUBLE NOT NULL,"
                    + "codes MEDIUMTEXT NOT NULL,"
                    + "bits LONGTEXT NOT NULL,"
                    + "share_token VARCHAR(64) NULL,"
                    + "INDEX idx_records_user (username, id),"
                    + "CONSTRAINT fk_records_user FOREIGN KEY (username) REFERENCES users(username) ON DELETE CASCADE"
                    + ") ENGINE=InnoDB");
            // tables made by an earlier version of Treezip do not have the share_token column yet
            boolean hasShare = false;
            try (java.sql.ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), null, "records", "share_token")) {
                hasShare = rs.next();
            }
            if (!hasShare) st.execute("ALTER TABLE records ADD COLUMN share_token VARCHAR(64) NULL");
            boolean hasIdx = false;
            try (java.sql.ResultSet rs = c.getMetaData().getIndexInfo(c.getCatalog(), null, "records", false, false)) {
                while (rs.next()) if ("uq_records_share".equalsIgnoreCase(rs.getString("INDEX_NAME"))) hasIdx = true;
            }
            if (!hasIdx) st.execute("ALTER TABLE records ADD UNIQUE INDEX uq_records_share (share_token)");
        } catch (SQLException e) {
            throw new IllegalStateException("Could not set up the database: " + e.getMessage(), e);
        }
    }
}
