package huffman;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Request handling logic, kept separate from HTTP so it can be unit tested. */
public final class Api {

    private Api() {}

    private static double round(double v, int places) {
        double m = Math.pow(10, places);
        return Math.round(v * m) / m;
    }

    private static Map<String, Object> treeToMap(HuffmanCoder.Node n) {
        if (n == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("freq", n.freq);
        if (n.isLeaf()) {
            m.put("sym", n.sym);
            m.put("label", HuffmanCoder.symbolLabel(n.sym));
        } else {
            m.put("left", treeToMap(n.left));
            m.put("right", treeToMap(n.right));
        }
        return m;
    }

    /** Size in bytes of the data after gzip (java.util.zip). */
    static int gzipSize(byte[] raw) {
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (java.util.zip.GZIPOutputStream g = new java.util.zip.GZIPOutputStream(bo)) { g.write(raw); }
            return bo.size();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Size in bytes of the data after Deflate (zlib format, best compression). */
    static int deflateSize(byte[] raw) {
        java.util.zip.Deflater d = new java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION);
        try {
            d.setInput(raw);
            d.finish();
            byte[] buf = new byte[8192];
            int total = 0;
            while (!d.finished()) total += d.deflate(buf);
            return total;
        } finally {
            d.end();
        }
    }

    /** Largest input (in bytes) that is saved to the history. */
    public static final int MAX_SAVED_BYTES = 20_000;

    /** POST /api/compress  {"text": "..."}   (no history) */
    public static Map<String, Object> compress(Map<String, Object> payload) {
        return compress(payload, null, null);
    }

    /** Same as above, and also saves a record for 'user' when a store is given. */
    public static Map<String, Object> compress(Map<String, Object> payload, String user, RecordStore store) {
        Object t = payload.get("text");
        if (!(t instanceof String)) throw new IllegalArgumentException("'text' must be a string.");
        byte[] raw = ((String) t).getBytes(StandardCharsets.UTF_8);
        HuffmanCoder.Result r = HuffmanCoder.compress(raw);

        List<Integer> syms = new ArrayList<>();
        for (int s = 0; s < 256; s++) if (r.freqs[s] > 0) syms.add(s);
        syms.sort(Comparator.<Integer>comparingInt(s -> r.codes[s].length()).thenComparingInt(s -> s));

        List<Object> codes = new ArrayList<>();
        for (int s : syms) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("byte", s);
            c.put("label", HuffmanCoder.symbolLabel(s));
            c.put("freq", r.freqs[s]);
            c.put("code", r.codes[s]);
            c.put("bits_total", r.freqs[s] * r.codes[s].length());
            codes.add(c);
        }

        int n = r.originalBytes;
        int comp = r.blob.length;
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("original_bytes", n);
        stats.put("compressed_bytes", comp);
        stats.put("header_bytes", r.headerBytes);
        stats.put("payload_bytes", r.payloadBytes);
        stats.put("payload_bits", r.payloadBits);
        stats.put("unique_symbols", syms.size());
        stats.put("entropy", round(r.entropy, 4));
        stats.put("avg_code_len", round(r.avgCodeLen, 4));
        stats.put("ratio", n > 0 ? round((double) comp / n, 4) : 0.0);
        stats.put("saved_percent", n > 0 ? round((1 - (double) comp / n) * 100, 2) : 0.0);
        stats.put("payload_only_saved_percent", n > 0 ? round((1 - (double) r.payloadBytes / n) * 100, 2) : 0.0);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stats", stats);
        out.put("codes", codes);
        out.put("tree", treeToMap(r.tree));
        Map<String, Object> trav = new LinkedHashMap<>();
        trav.put("preorder", HuffmanCoder.preOrder(r.tree));
        trav.put("inorder", HuffmanCoder.inOrder(r.tree));
        trav.put("postorder", HuffmanCoder.postOrder(r.tree));
        trav.put("levelorder", HuffmanCoder.levelOrder(r.tree));
        out.put("traversals", trav);
        out.put("bits_preview", r.bitsPreview);
        out.put("bits_truncated", r.bitsTruncated);
        out.put("data", Base64.getEncoder().encodeToString(r.blob));
        Map<String, Object> cmp = new LinkedHashMap<>();
        cmp.put("original", n);
        cmp.put("huffman", comp);
        cmp.put("deflate", deflateSize(raw));
        cmp.put("gzip", gzipSize(raw));
        out.put("compare", cmp);

        if (store != null) {
            if (n == 0) {
                out.put("saved", false);
            } else if (n > MAX_SAVED_BYTES) {
                out.put("saved", false);
                out.put("save_note", "Text is larger than " + MAX_SAVED_BYTES + " bytes, so it was not saved to history.");
            } else {
                CompressionRecord rec = new CompressionRecord();
                rec.user = user;
                String text = (String) t;
                rec.preview = text.length() > 60 ? text.substring(0, 60) + "..." : text;
                rec.originalBytes = n;
                rec.compressedBytes = comp;
                rec.uniqueSymbols = syms.size();
                rec.savedPercent = (Double) stats.get("saved_percent");
                for (Map.Entry<Integer, String> e : HuffmanCoder.codeTable(r.codes).entrySet()) {
                    rec.codes.put(String.valueOf(e.getKey()), e.getValue());
                }
                StringBuilder bits = new StringBuilder();
                for (byte b : raw) bits.append(r.codes[b & 0xFF]);
                rec.bits = bits.toString();
                out.put("saved", true);
                out.put("record_id", store.add(rec).id);
            }
        }
        return out;
    }

    // ------------------------------------------------------------ history

    /** GET /api/records */
    public static Map<String, Object> listRecords(String user, RecordStore store) {
        List<Object> rows = new ArrayList<>();
        for (CompressionRecord r : store.list(user)) rows.add(r.summary());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", rows);
        return out;
    }

    private static long idOf(Map<String, Object> payload) {
        Object id = payload.get("id");
        if (!(id instanceof Number)) throw new IllegalArgumentException("'id' must be a number.");
        return ((Number) id).longValue();
    }

    /** POST /api/records/decode  {"id": 3}  - rebuilds the text from the saved bits + code table (HashMap). */
    public static Map<String, Object> decodeRecord(String user, Map<String, Object> payload, RecordStore store) {
        CompressionRecord rec = store.get(user, idOf(payload));
        if (rec == null) throw new IllegalArgumentException("Record not found.");
        Map<String, Integer> codeToSym = new java.util.HashMap<>();
        for (Map.Entry<String, String> e : rec.codes.entrySet()) {
            codeToSym.put(e.getValue(), Integer.parseInt(e.getKey()));
        }
        byte[] raw = HuffmanCoder.decodeBits(rec.bits, codeToSym);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", new String(raw, StandardCharsets.UTF_8));
        out.put("bytes", raw.length);
        return out;
    }

    /** POST /api/records/delete  {"id": 3} */
    public static Map<String, Object> deleteRecord(String user, Map<String, Object> payload, RecordStore store) {
        if (!store.delete(user, idOf(payload))) throw new IllegalArgumentException("Record not found.");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        return out;
    }

    /** POST /api/decompress  {"data": "<base64 .huf>"} */
    public static Map<String, Object> decompress(Map<String, Object> payload) {
        Object d = payload.get("data");
        if (!(d instanceof String)) throw new IllegalArgumentException("'data' must be a base64 string.");
        byte[] blob;
        try {
            blob = Base64.getDecoder().decode(((String) d).replaceAll("\\s+", ""));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Input is not valid base64.");
        }
        String text = HuffmanCoder.decompressText(blob);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", text);
        out.put("bytes", text.getBytes(StandardCharsets.UTF_8).length);
        return out;
    }

    // ------------------------------------------------------------ share links

    private static final java.security.SecureRandom RNG = new java.security.SecureRandom();
    private static final java.util.regex.Pattern SHARE_TOKEN = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{16,64}");

    /** 128 random bits as URL-safe text. Impossible to guess, so the link itself is the "password". */
    static String newShareToken() {
        byte[] b = new byte[16];
        RNG.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /** POST /api/records/share  {"id": 3}  - creates (or returns) the public link token of one of your records. */
    public static Map<String, Object> shareRecord(String user, Map<String, Object> payload, RecordStore store) {
        String token = store.share(user, idOf(payload), newShareToken());
        if (token == null) throw new IllegalArgumentException("Record not found.");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", token);
        out.put("path", "/s/" + token);
        return out;
    }

    /** POST /api/records/unshare  {"id": 3} */
    public static Map<String, Object> unshareRecord(String user, Map<String, Object> payload, RecordStore store) {
        if (!store.unshare(user, idOf(payload))) throw new IllegalArgumentException("That record is not shared.");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        return out;
    }

    /** GET /api/share/<token>  (public, read only). Never includes the owner's name. */
    public static Map<String, Object> sharedView(String token, RecordStore store) {
        if (token == null || !SHARE_TOKEN.matcher(token).matches())
            throw new IllegalArgumentException("This link is not valid.");
        CompressionRecord rec = store.getShared(token);
        if (rec == null) throw new IllegalArgumentException("This link does not exist, or sharing was turned off.");

        Map<String, Integer> codeToSym = new java.util.HashMap<>();
        for (Map.Entry<String, String> e : rec.codes.entrySet()) codeToSym.put(e.getValue(), Integer.parseInt(e.getKey()));
        byte[] raw = HuffmanCoder.decodeBits(rec.bits, codeToSym);
        long[] freq = new long[256];
        for (byte b : raw) freq[b & 0xFF]++;

        List<Integer> syms = new ArrayList<>();
        for (String k : rec.codes.keySet()) syms.add(Integer.parseInt(k));
        syms.sort(Comparator.<Integer>comparingInt(x -> rec.codes.get(String.valueOf(x)).length()).thenComparingInt(x -> x));
        List<Object> codes = new ArrayList<>();
        for (int sym : syms) {
            String code = rec.codes.get(String.valueOf(sym));
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("byte", sym);
            c.put("label", HuffmanCoder.symbolLabel(sym));
            c.put("freq", freq[sym]);
            c.put("code", code);
            c.put("bits_total", freq[sym] * code.length());
            codes.add(c);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("created", rec.created);
        out.put("text", new String(raw, StandardCharsets.UTF_8));
        out.put("original_bytes", rec.originalBytes);
        out.put("compressed_bytes", rec.compressedBytes);
        out.put("saved_percent", rec.savedPercent);
        out.put("unique_symbols", rec.uniqueSymbols);
        out.put("bit_count", rec.bits.length());
        out.put("codes", codes);
        out.put("bits_preview", rec.bits.length() > HuffmanCoder.BIT_PREVIEW ? rec.bits.substring(0, HuffmanCoder.BIT_PREVIEW) : rec.bits);
        out.put("bits_truncated", rec.bits.length() > HuffmanCoder.BIT_PREVIEW);
        return out;
    }

    // ------------------------------------------------------------ admin

    /** Throws SecurityException (HTTP 403) unless the user is listed as an admin in the settings. */
    public static void requireAdmin(String user) {
        if (!Config.isAdmin(user)) throw new SecurityException("Admins only.");
    }

    /** GET /api/admin/users */
    public static Map<String, Object> adminUsers(String user, Auth auth, RecordStore store) {
        requireAdmin(user);
        Map<String, long[]> usage = store.usage();
        List<Object> rows = new ArrayList<>();
        long records = 0, orig = 0, comp = 0;
        for (String[] u : auth.listUsers()) {
            long[] x = usage.getOrDefault(u[0], new long[3]);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("username", u[0]);
            m.put("created", u[1]);
            m.put("compressions", x[0]);
            m.put("original_bytes", x[1]);
            m.put("compressed_bytes", x[2]);
            m.put("admin", Config.isAdmin(u[0]));
            rows.add(m);
            records += x[0]; orig += x[1]; comp += x[2];
        }
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("users", rows.size());
        totals.put("compressions", records);
        totals.put("original_bytes", orig);
        totals.put("compressed_bytes", comp);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("users", rows);
        out.put("totals", totals);
        return out;
    }

    /** POST /api/admin/delete  {"username": "bob"}  - removes the account and all its records. */
    public static Map<String, Object> adminDeleteUser(String admin, Map<String, Object> payload, Auth auth, RecordStore store) {
        requireAdmin(admin);
        Object u = payload.get("username");
        if (!(u instanceof String) || ((String) u).isBlank()) throw new IllegalArgumentException("'username' must be a string.");
        String target = ((String) u).toLowerCase();
        if (target.equals(admin.toLowerCase())) throw new IllegalArgumentException("You cannot delete your own account here.");
        long[] before = store.usage().getOrDefault(target, new long[3]);
        if (!auth.deleteUser(target)) throw new IllegalArgumentException("No such user.");
        store.deleteAll(target);                       // needed for the file store; the database does it by itself
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("records_deleted", before[0]);
        return out;
    }
}
