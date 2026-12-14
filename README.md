# Treezip: Huffman Text Compressor (Core Java + HTML/CSS)

Web-based text compression app. Java backend (JDK only), HTML/CSS/JS frontend.

## Run
- Windows: `run.bat`    Linux/Mac: `./run.sh`    then open http://localhost:8000
- Tests: `./test.sh`
- Sign up on the first screen, then log in.

## Project requirements -> where they are done
| Requirement (from sir) | Where |
|---|---|
| Enter text for compression | Compress tab (`index.html`) |
| Calculate character frequency | `HuffmanCoder.compress` (frequency array) + code table |
| Generate Huffman codes | `HuffmanCoder.buildTree` / `buildCodes` |
| Display binary encoding | "Encoded bit stream" card |
| Decode compressed text | Decompress tab (`.huf`/Base64) and History "Decode" (bits + code table) |
| Display compression statistics | "Compression results" card |
| Save previous compression records | History tab, `RecordStore` / `FileRecordStore` (`data/records.txt`) |
| Login / sign up | `Auth.java`, `login.html` |

## Data structures and concepts
| Concept | Where |
|---|---|
| Node class | `HuffmanCoder.Node` |
| PriorityQueue | `HuffmanCoder.buildTree` (min-heap) |
| Greedy algorithm | always merge the two smallest-frequency nodes |
| Binary tree | Huffman tree, drawn as SVG |
| Tree traversal | pre/in/post/level-order (`HuffmanCoder.preOrder` ...), recursion for codes |
| HashMap | `codeTable` (byte -> code), `decodeBits` (code -> byte), user/session maps |
| Bit / string handling | bit packing in `compress`, `decodeBits`, `.huf` format |
| OOP | classes, interface `RecordStore`, encapsulation, separation of layers |

## Layers
`index.html` -> `Server` (HTTP) -> `Api` -> `HuffmanCoder` / `Auth` / `RecordStore`

## Extra features
| Feature | Where |
|---|---|
| Compare Huffman with gzip and Deflate | "Huffman vs gzip and Deflate" card on the Compress tab (`Api.compress`, `java.util.zip`) |
| Search, sort and export history as CSV | History tab |
| Load an old record back into the editor | History tab, "Open in editor" |
| Totals, averages and a savings chart | Stats tab |
| Change password (other devices are logged out) | Account tab, `Auth.changePassword`, `POST /api/password` |
| Smaller `.huf` files (compact header, old files still open) | `HuffmanCoder` (format "HUF2") |
| Public share link for one result | History tab, "Share"; public page `static/share.html` at `/s/<token>` |
| Admin page (users, usage, delete user) | Admin tab, only for users listed in `admin.user` |

### Share links
- "Share" makes a long secret link such as `http://localhost:8000/s/Xk3...`. Anyone who has the link can see that
  one result (text, code table, bits) without logging in. Your username is never shown.
- "Stop sharing" turns the link off at once. Deleting the record (or it being dropped after 100 records) also ends it.
- A `localhost` link only works on your own computer. For other people the server must be reachable by them
  (same Wi-Fi with your PC's IP address, or a deployed server).

### Admin
Set `admin.user=yourname` in `config.properties` (or the environment variable `ADMIN_USER`) and restart.
That user gets an **Admin** tab with all accounts, how much each one used, and a delete-user button
(deleting a user also deletes their records). Admins cannot delete themselves.

### File format
New files are written as `HUF2`: the length and the counts are stored as variable-length numbers, so the header
is about 60% smaller than the old `HUF1`. Old `.huf` files still open.

## Database (JDBC + MySQL / MariaDB)
Users and compression history can be saved in MySQL instead of files in `data/`.

1. Install MySQL (or MariaDB) and create the database: `mysql -u root -p < schema.sql`
   (the app also creates the tables itself on first start).
2. Copy `config.properties.example` to `config.properties` and fill in your password
   (or set the environment variables `DB_URL`, `DB_USER`, `DB_PASS`).
3. Run `./run.sh` (or `run.bat`). The console prints `Storage: database (JDBC)`.

If no `db.url` is set, the app keeps working with plain files in `data/`. If a database is configured but cannot be reached or authenticated, the app prints a warning and automatically falls back to file storage. Database records will not be visible during that fallback; fix the database connection to use the database again.
A JDBC driver jar is already in `lib/` (MariaDB Connector/J, works with MySQL URLs too).
To use Oracle's MySQL Connector/J instead, drop its jar into `lib/`.

| Part | File |
|---|---|
| Interfaces | `RecordStore`, `UserStore` |
| File versions | `FileRecordStore`, `FileUserStore` |
| JDBC versions | `JdbcRecordStore`, `JdbcUserStore` (PreparedStatement only) |
| Connection + table creation | `Db.java`, `schema.sql` |
| Chosen at start-up | `Server.java` |

Tests: `./test.sh` runs the database tests too when `DB_URL` is set.
