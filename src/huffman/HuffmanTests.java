package huffman;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Dependency-free test runner. Exit code 1 if any test fails. */
public final class HuffmanTests {

    private static int passed = 0, failed = 0;

    private interface Check { void run() throws Exception; }

    private static boolean throwsSecurity(Check c) {
        try { c.run(); return false; } catch (SecurityException e) { return true; } catch (Exception e) { return false; }
    }

    private static void test(String name, Check c) {
        try {
            c.run();
            passed++;
            System.out.println("  PASS  " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("  FAIL  " + name + " -> " + t);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void roundTrip(String text) {
        byte[] blob = HuffmanCoder.compressText(text).blob;
        String back = HuffmanCoder.decompressText(blob);
        assertTrue(back.equals(text), "round trip mismatch for: " + text);
    }

    private static boolean throwsIAE(Check c) {
        try { c.run(); } catch (IllegalArgumentException e) { return true; } catch (Exception e) { return false; }
        return false;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        System.out.println("Running Huffman tests...");

        test("basic", () -> roundTrip("abracadabra"));
        test("empty", () -> roundTrip(""));
        test("single symbol", () -> { roundTrip("aaaaaaaaaaaa"); roundTrip("a"); });
        test("two symbols", () -> roundTrip("ababababbbba"));
        test("unicode and control chars", () ->
                roundTrip("héllo wörld — नमस्ते ਪੰਜਾਬ 😀\nline2\r\n\ttabbed"));

        test("large text compresses well", () -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 2000; i++) sb.append("the quick brown fox jumps over the lazy dog. ");
            String text = sb.toString();
            byte[] blob = HuffmanCoder.compressText(text).blob;
            // ~28 distinct symbols => ~4.5 bits/char => roughly 56% of the original size
            assertTrue(blob.length < text.length() * 0.65, "expected >35% reduction, got " + blob.length);
            assertTrue(HuffmanCoder.decompressText(blob).equals(text), "mismatch");
        });

        test("random bytes round trip", () -> {
            byte[] raw = new byte[5000];
            new Random(42).nextBytes(raw);
            byte[] back = HuffmanCoder.decompress(HuffmanCoder.compress(raw).blob);
            assertTrue(Arrays.equals(raw, back), "random bytes mismatch");
        });

        test("codes are prefix free", () -> {
            HuffmanCoder.Result r = HuffmanCoder.compressText("this is an example of a huffman tree");
            for (int a = 0; a < 256; a++) {
                for (int b = 0; b < 256; b++) {
                    if (a != b && r.codes[a] != null && r.codes[b] != null) {
                        assertTrue(!r.codes[b].startsWith(r.codes[a]), "prefix clash " + a + "/" + b);
                    }
                }
            }
        });

        test("frequent symbols get shorter codes", () -> {
            HuffmanCoder.Result r = HuffmanCoder.compressText("aaaaaaaaaabbbbcc d");
            assertTrue(r.codes['a'].length() <= r.codes['d'].length(), "a should be <= d");
        });

        test("invalid and corrupt files rejected", () -> {
            assertTrue(throwsIAE(() -> HuffmanCoder.decompress("garbage data here".getBytes())), "garbage");
            assertTrue(throwsIAE(() -> HuffmanCoder.decompress("HUF1".getBytes())), "short");
            byte[] blob = HuffmanCoder.compressText("hello world, hello huffman").blob;
            byte[] cut = Arrays.copyOf(blob, blob.length - 3);
            assertTrue(throwsIAE(() -> HuffmanCoder.decompress(cut)), "truncated");
        });

        test("JSON parse and stringify", () -> {
            Map<String, Object> m = (Map<String, Object>) Json.parse(
                    "{\"text\":\"a\\n\\\"q\\\" \\u00e9 \\ud83d\\ude00\",\"n\":[1,2,{\"x\":null}],\"b\":true}");
            assertTrue(m.get("text").equals("a\n\"q\" é 😀"), "string escapes");
            assertTrue(((List<Object>) m.get("n")).size() == 3, "array");
            String s = Json.stringify(m);
            Map<String, Object> m2 = (Map<String, Object>) Json.parse(s);
            assertTrue(m2.get("text").equals(m.get("text")), "re-parse");
            assertTrue(throwsIAE(() -> Json.parse("{bad json")), "invalid json");
        });

        test("API round trip", () -> {
            Map<String, Object> req = new java.util.HashMap<>();
            req.put("text", "hello hello hello");
            Map<String, Object> res = Api.compress(req);
            Map<String, Object> stats = (Map<String, Object>) res.get("stats");
            assertTrue(((Integer) stats.get("original_bytes")) == 17, "original_bytes");
            Map<String, Object> dreq = new java.util.HashMap<>();
            dreq.put("data", res.get("data"));
            assertTrue(Api.decompress(dreq).get("text").equals("hello hello hello"), "api text");
        });

        test("API errors", () -> {
            Map<String, Object> bad1 = new java.util.HashMap<>();
            bad1.put("text", 5.0);
            assertTrue(throwsIAE(() -> Api.compress(bad1)), "non-string text");
            Map<String, Object> bad2 = new java.util.HashMap<>();
            bad2.put("data", "!!!not base64!!!");
            assertTrue(throwsIAE(() -> Api.decompress(bad2)), "bad base64");
        });

        test("auth: signup, login, logout", () -> {
            java.nio.file.Path f = java.nio.file.Files.createTempDirectory("huf").resolve("users.txt");
            Auth auth = new Auth(f);
            auth.signup("Alice_1", "secret12");
            String tok = auth.login("alice_1", "secret12");   // username is case-insensitive
            assertTrue("alice_1".equals(auth.userFor(tok)), "session user");
            auth.logout(tok);
            assertTrue(auth.userFor(tok) == null, "logged out");
            String stored = new String(java.nio.file.Files.readAllBytes(f), StandardCharsets.UTF_8);
            assertTrue(!stored.contains("secret12"), "password must not be stored in plain text");
            Auth reloaded = new Auth(f);                        // users survive a restart
            assertTrue(reloaded.login("alice_1", "secret12") != null, "persisted user");
        });

        test("auth: validation and wrong credentials", () -> {
            Auth auth = new Auth(java.nio.file.Files.createTempDirectory("huf").resolve("u.txt"));
            auth.signup("bob", "password1");
            assertTrue(throwsIAE(() -> auth.signup("BOB", "password2")), "duplicate username");
            assertTrue(throwsIAE(() -> auth.signup("a", "password1")), "short username");
            assertTrue(throwsIAE(() -> auth.signup("bad name!", "password1")), "bad characters");
            assertTrue(throwsIAE(() -> auth.signup("carol", "123")), "short password");
            assertTrue(throwsIAE(() -> auth.login("bob", "wrong")), "wrong password");
            assertTrue(throwsIAE(() -> auth.login("nobody", "password1")), "unknown user");
            assertTrue(Auth.tokenFromCookie("a=1; SESSION=xyz; b=2").equals("xyz"), "cookie parse");
        });

        test("decode from bit string + HashMap code table", () -> {
            String text = "this is an example of a huffman tree é😀";
            HuffmanCoder.Result r = HuffmanCoder.compressText(text);
            Map<String, Integer> rev = new java.util.HashMap<>();
            for (Map.Entry<Integer, String> e : HuffmanCoder.codeTable(r.codes).entrySet()) rev.put(e.getValue(), e.getKey());
            StringBuilder bits = new StringBuilder();
            for (byte b : text.getBytes(StandardCharsets.UTF_8)) bits.append(r.codes[b & 0xFF]);
            assertTrue(new String(HuffmanCoder.decodeBits(bits.toString(), rev), StandardCharsets.UTF_8).equals(text), "decoded text");
            assertTrue(throwsIAE(() -> HuffmanCoder.decodeBits("012", rev)), "non-bit char");
        });

        test("tree traversals", () -> {
            HuffmanCoder.Result r = HuffmanCoder.compressText("aaabbc");   // 3 leaves + 2 internal = 5 nodes
            assertTrue(HuffmanCoder.preOrder(r.tree).size() == 5, "preorder size");
            assertTrue(HuffmanCoder.inOrder(r.tree).size() == 5, "inorder size");
            assertTrue(HuffmanCoder.postOrder(r.tree).size() == 5, "postorder size");
            assertTrue(HuffmanCoder.levelOrder(r.tree).get(0).equals("6"), "root frequency first in level order");
            assertTrue(HuffmanCoder.postOrder(r.tree).get(4).equals("6"), "root last in postorder");
        });

        test("history: save, list, decode, delete, per-user", () -> {
            java.nio.file.Path f = java.nio.file.Files.createTempDirectory("huf").resolve("records.txt");
            RecordStore store = new FileRecordStore(f);
            Map<String, Object> req = new java.util.HashMap<>();
            req.put("text", "hello hello huffman\nline 2 é");
            Map<String, Object> res = Api.compress(req, "alice", store);
            assertTrue(Boolean.TRUE.equals(res.get("saved")), "saved flag");
            long id = (Long) res.get("record_id");
            Api.compress(req, "bob", store);

            assertTrue(((List<Object>) Api.listRecords("alice", store).get("records")).size() == 1, "alice sees only hers");
            Map<String, Object> idReq = new java.util.HashMap<>();
            idReq.put("id", (double) id);
            assertTrue(Api.decodeRecord("alice", idReq, store).get("text").equals("hello hello huffman\nline 2 é"), "decoded record");
            assertTrue(throwsIAE(() -> Api.decodeRecord("bob", idReq, store)), "bob cannot read alice's record");

            RecordStore reloaded = new FileRecordStore(f);        // survives a restart
            assertTrue(reloaded.get("alice", id) != null, "persisted record");
            Api.deleteRecord("alice", idReq, reloaded);
            assertTrue(reloaded.list("alice").isEmpty(), "deleted");
            assertTrue(throwsIAE(() -> Api.deleteRecord("alice", idReq, reloaded)), "delete twice");
        });

        test("history: large text is not saved", () -> {
            RecordStore store = new FileRecordStore(java.nio.file.Files.createTempDirectory("huf").resolve("r.txt"));
            Map<String, Object> req = new java.util.HashMap<>();
            req.put("text", "ab".repeat(Api.MAX_SAVED_BYTES));
            assertTrue(Boolean.FALSE.equals(Api.compress(req, "alice", store).get("saved")), "too large");
            assertTrue(store.list("alice").isEmpty(), "nothing stored");
        });

        test("compare with gzip and deflate", () -> {
            Map<String, Object> req = new java.util.HashMap<>();
            req.put("text", "the quick brown fox jumps over the lazy dog ".repeat(40));
            Map<String, Object> cmp = (Map<String, Object>) Api.compress(req).get("compare");
            int orig = (Integer) cmp.get("original");
            assertTrue(orig == 44 * 40, "original size");
            for (String k : new String[] {"huffman", "deflate", "gzip"}) assertTrue((Integer) cmp.get(k) > 0, k + " size");
            assertTrue((Integer) cmp.get("gzip") < orig / 4, "gzip shrinks repeated text a lot");
        });

        test("auth: change password", () -> {
            java.nio.file.Path f = java.nio.file.Files.createTempDirectory("huf").resolve("users.txt");
            Auth auth = new Auth(f);
            auth.signup("dave", "oldpass1");
            auth.signup("erin", "erinpass1");
            String t1 = auth.login("dave", "oldpass1");
            String t2 = auth.login("dave", "oldpass1");
            assertTrue(throwsIAE(() -> auth.changePassword("dave", "wrong", "newpass1", t1)), "wrong current password");
            assertTrue(throwsIAE(() -> auth.changePassword("dave", "oldpass1", "123", t1)), "new password too short");
            auth.changePassword("dave", "oldpass1", "newpass1", t1);
            assertTrue(auth.userFor(t1) != null, "current session stays");
            assertTrue(auth.userFor(t2) == null, "other sessions end");
            assertTrue(throwsIAE(() -> auth.login("dave", "oldpass1")), "old password no longer works");
            assertTrue(auth.login("dave", "newpass1") != null, "new password works");
            Auth reloaded = new Auth(f);                         // saved in the file, other users untouched
            assertTrue(reloaded.login("dave", "newpass1") != null, "new password persisted");
            assertTrue(reloaded.login("erin", "erinpass1") != null, "other user unchanged");
        });

        test("compact header (HUF2) and old HUF1 files still open", () -> {
            String text = "the quick brown fox jumps over the lazy dog";
            byte[] blob = HuffmanCoder.compressText(text).blob;
            assertTrue(blob[3] == '2', "new files are version 2");
            assertTrue(HuffmanCoder.compressText(text).headerBytes < 11 + 5 * 28, "header smaller than the old format");
            // hand-built version 1 file for "aab": freqs a=2, b=1 ; tree: a=0? -> use the coder's own codes
            HuffmanCoder.Result r = HuffmanCoder.compressText("aab");
            java.nio.ByteBuffer v1 = java.nio.ByteBuffer.allocate(4 + 4 + 2 + 2 * 5 + 1 + 1);
            v1.put(new byte[] {'H', 'U', 'F', '1'}).putInt(3).putShort((short) 2);
            v1.put((byte) 'a').putInt(2).put((byte) 'b').putInt(1);
            String bits = r.codes['a'] + r.codes['a'] + r.codes['b'];
            int payload = 0;
            for (int i = 0; i < bits.length(); i++) if (bits.charAt(i) == '1') payload |= 0x80 >> i;
            v1.put((byte) (8 - bits.length())).put((byte) payload);
            assertTrue(HuffmanCoder.decompressText(v1.array()).equals("aab"), "version 1 file decodes");
            // big counts need multi-byte varints
            String big = "a".repeat(70000) + "b".repeat(300) + "c";
            assertTrue(HuffmanCoder.decompressText(HuffmanCoder.compressText(big).blob).equals(big), "multi-byte counts round trip");
            // truncations of a v2 file must be rejected, never crash
            for (int cut = 0; cut < blob.length; cut++) {
                final byte[] part = Arrays.copyOf(blob, cut);
                try { HuffmanCoder.decompress(part); throw new AssertionError("truncated file accepted at " + cut); }
                catch (IllegalArgumentException expected) { }
            }
        });

        test("share links: create, view, unshare, privacy", () -> {
            RecordStore store = new FileRecordStore(java.nio.file.Files.createTempDirectory("huf").resolve("r.txt"));
            Map<String, Object> req = new java.util.HashMap<>();
            req.put("text", "share me: hello hello \u00e9");
            long id = (Long) Api.compress(req, "alice", store).get("record_id");
            Map<String, Object> idReq = new java.util.HashMap<>();
            idReq.put("id", (double) id);

            String token = (String) Api.shareRecord("alice", idReq, store).get("token");
            assertTrue(token.length() >= 16, "token is long");
            assertTrue(token.equals(Api.shareRecord("alice", idReq, store).get("token")), "sharing twice gives the same link");
            assertTrue(throwsIAE(() -> Api.shareRecord("bob", idReq, store)), "bob cannot share alice's record");
            assertTrue(throwsIAE(() -> Api.unshareRecord("bob", idReq, store)), "bob cannot unshare it");

            Map<String, Object> view = Api.sharedView(token, store);
            assertTrue(view.get("text").equals("share me: hello hello \u00e9"), "public view shows the text");
            assertTrue(!view.containsKey("user") && !view.containsKey("username") && !view.toString().contains("alice"), "owner name is not exposed");
            assertTrue(((List<Object>) view.get("codes")).size() > 3, "code table included");
            assertTrue(throwsIAE(() -> Api.sharedView("short", store)), "malformed token");
            assertTrue(throwsIAE(() -> Api.sharedView("A".repeat(22), store)), "unknown token");

            RecordStore reloaded = new FileRecordStore(java.nio.file.Files.createTempFile("huf", ".txt"));
            assertTrue(reloaded.getShared(token) == null, "empty store has no shares");

            assertTrue(((List<Object>) Api.listRecords("alice", store).get("records")).get(0).toString().contains(token), "owner sees the token in the history");
            Api.unshareRecord("alice", idReq, store);
            assertTrue(throwsIAE(() -> Api.sharedView(token, store)), "link stops working after unshare");
            assertTrue(throwsIAE(() -> Api.unshareRecord("alice", idReq, store)), "unshare twice");
        });

        test("share links survive a restart (file store)", () -> {
            java.nio.file.Path f = java.nio.file.Files.createTempDirectory("huf").resolve("records.txt");
            RecordStore store = new FileRecordStore(f);
            Map<String, Object> req = new java.util.HashMap<>();
            req.put("text", "persist my share");
            long id = (Long) Api.compress(req, "alice", store).get("record_id");
            String token = store.share("alice", id, "T".repeat(22));
            assertTrue(new FileRecordStore(f).getShared(token) != null, "share persisted");
            assertTrue(new FileRecordStore(f).usage().get("alice")[0] == 1, "usage counts records");
            assertTrue(new FileRecordStore(f).deleteAll("alice") == 1, "deleteAll");
        });

        test("admin: only admins, user listing and removal", () -> {
            assertTrue(throwsSecurity(() -> Api.requireAdmin("definitely_not_an_admin_xyz")), "non-admin rejected");
            java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("huf");
            Auth auth = new Auth(dir.resolve("u.txt"));
            RecordStore store = new FileRecordStore(dir.resolve("r.txt"));
            auth.signup("alice", "secret12");
            auth.signup("bob", "secret12");
            Map<String, Object> req = new java.util.HashMap<>();
            req.put("text", "some text for bob");
            Api.compress(req, "bob", store);
            Api.compress(req, "bob", store);
            assertTrue(throwsSecurity(() -> Api.adminUsers("alice", auth, store)), "adminUsers needs admin");
            Map<String, long[]> usage = store.usage();
            assertTrue(usage.get("bob")[0] == 2 && !usage.containsKey("alice"), "usage per user");
            String tok = auth.login("bob", "secret12");
            assertTrue(auth.deleteUser("bob"), "user deleted");
            assertTrue(auth.userFor(tok) == null, "deleted user is logged out");
            assertTrue(throwsIAE(() -> auth.login("bob", "secret12")), "deleted user cannot log in");
            assertTrue(!auth.deleteUser("bob"), "deleting twice returns false");
            assertTrue(store.deleteAll("bob") == 2, "their records removed");
            assertTrue(auth.listUsers().size() == 1 && auth.listUsers().get(0)[0].equals("alice"), "listing");
        });

        Db db = Db.fromConfig();
        if (db == null) {
            System.out.println("(database tests skipped: set DB_URL, DB_USER, DB_PASS to run them)");
        } else {
            test("database: users and history (JDBC)", () -> {
                db.createTables();
                JdbcUserStore users = new JdbcUserStore(db);
                RecordStore store = new JdbcRecordStore(db);
                String a = "t_" + Long.toString(System.nanoTime() % 100000000L, 36);
                String b = a + "b";
                try {
                    Auth auth = new Auth(users);
                    auth.signup(a, "secret12");
                    auth.signup(b, "secret12");
                    assertTrue(throwsIAE(() -> auth.signup(a.toUpperCase(), "secret34")), "duplicate username");
                    assertTrue(auth.userFor(auth.login(a, "secret12")).equals(a), "login via database");
                    assertTrue(throwsIAE(() -> auth.login(a, "wrong")), "wrong password");
                    auth.changePassword(a, "secret12", "changed34", null);
                    assertTrue(throwsIAE(() -> auth.login(a, "secret12")), "old password rejected (database)");
                    assertTrue(auth.login(a, "changed34") != null, "new password works (database)");

                    Map<String, Object> req = new java.util.HashMap<>();
                    req.put("text", "hello hello huffman\nline 2 \u00e9 \ud83d\ude00");
                    Map<String, Object> res = Api.compress(req, a, store);
                    assertTrue(Boolean.TRUE.equals(res.get("saved")), "saved flag");
                    long id = (Long) res.get("record_id");
                    Api.compress(req, b, store);

                    assertTrue(((List<Object>) Api.listRecords(a, store).get("records")).size() == 1, "sees only own records");
                    Map<String, Object> idReq = new java.util.HashMap<>();
                    idReq.put("id", (double) id);
                    assertTrue(Api.decodeRecord(a, idReq, store).get("text").equals("hello hello huffman\nline 2 \u00e9 \ud83d\ude00"), "decoded from database");
                    assertTrue(throwsIAE(() -> Api.decodeRecord(b, idReq, store)), "other user cannot read it");
                    Api.deleteRecord(a, idReq, store);
                    assertTrue(store.list(a).isEmpty(), "deleted");
                    assertTrue(throwsIAE(() -> Api.deleteRecord(a, idReq, store)), "delete twice");

                    for (int i = 0; i < 103; i++) Api.compress(req, b, store);
                    assertTrue(store.list(b).size() == 100, "only newest 100 kept");

                    // share links, usage and removal through the database
                    long sid = store.list(b).get(0).id;
                    Map<String, Object> sReq = new java.util.HashMap<>();
                    sReq.put("id", (double) sid);
                    String tok = (String) Api.shareRecord(b, sReq, store).get("token");
                    assertTrue(tok.equals(Api.shareRecord(b, sReq, store).get("token")), "same link twice (database)");
                    assertTrue(throwsIAE(() -> Api.shareRecord(a, sReq, store)), "other user cannot share it (database)");
                    assertTrue(Api.sharedView(tok, store).get("text").equals("hello hello huffman\nline 2 \u00e9 \ud83d\ude00"), "public view from database");
                    assertTrue(store.list(b).get(0).share.equals(tok), "owner list carries the token");
                    assertTrue(store.usage().get(b)[0] == 100, "usage from database");
                    assertTrue(users.listUsers().stream().anyMatch(u -> u[0].equals(b)), "listUsers");
                    Api.unshareRecord(b, sReq, store);
                    assertTrue(throwsIAE(() -> Api.sharedView(tok, store)), "unshared (database)");
                    assertTrue(store.deleteAll(b) == 100, "deleteAll (database)");
                    assertTrue(users.delete(b) && !users.delete(b), "delete user (database)");
                } finally {
                    try (java.sql.Connection c = db.connect();
                         java.sql.PreparedStatement ps = c.prepareStatement("DELETE FROM users WHERE username IN (?,?)")) {
                        ps.setString(1, a);
                        ps.setString(2, b);
                        ps.executeUpdate();            // records are removed too (ON DELETE CASCADE)
                    }
                }
            });
        }

        System.out.println("\n" + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
