// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.standalone;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeoutException;

/** Project explicitly named text files onto closed templates. Nothing in the files defines a rule. */
final class TextSignalMain {
    private static final int FILE_LIMIT = 1 << 20;
    private static final int TOTAL_LIMIT = 16 * FILE_LIMIT;
    private static final int LINE_LIMIT = 65536;

    private TextSignalMain() { }

    public static void main(String[] args) throws IOException, InterruptedException, TimeoutException {
        if (args.length == 1 && "--help".equals(args[0])) {
            System.out.println("TextSignalMain [--ledger | --sha256 HEX] [--veto TEXT] ID=TEXT ID=TEXT ... -- FILE ...");
            System.out.println("TextSignalMain [--ledger | --sha256 HEX] --rules FILE -- FILE ...");
            System.out.println("TextSignalMain --export-rules [--veto TEXT] ID=TEXT ID=TEXT ...");
            System.out.println("Use distinct case-sensitive literals. Only a strict majority can select an ID.");
            System.out.println("Example from standalone: java @signals.args \"build=BUILD FAILURE\" \"docs=broken link\" -- examples/failed-build.txt");
            return;
        }
        byte[] result = run(args);
        System.out.write(result);
        if (System.out.checkError()) throw new IOException("output failed");
    }

    private static final String RULE = "unique-literal-majority-v1";

    private record Rules(TreeMap<String, String> terms, String veto) {
        private static void add(TreeMap<String, String> terms, String id, String value) throws IOException {
            if (terms.size() == 32 || !id.matches("[A-Za-z0-9_.][A-Za-z0-9_.-]{0,127}")
                    || terms.containsValue(value) || terms.putIfAbsent(id, value) != null) throw usage();
        }

        private static String literal(Object raw, boolean singleLine) throws IOException {
            if (!(raw instanceof String s) || s.isBlank() || s.length() > 256 || s.indexOf('\0') >= 0
                    || singleLine && (s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0)
                    || !StandardCharsets.UTF_8.newEncoder().canEncode(s)) throw usage();
            return s;
        }

        private static String vetoTerm(Object raw, boolean singleLine) throws IOException {
            String text = literal(raw, singleLine);
            if (text.startsWith("--")) throw usage();
            return text;
        }

        /** One bounded UTF-8 object. The existing codec rejects duplicate keys, including escaped aliases. */
        static Rules load(String file) throws IOException {
            byte[] bytes = read(file, LINE_LIMIT, "rules file");
            String raw = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            if (!(McpJson.parse(raw) instanceof Map<?, ?> data)
                    || !data.keySet().equals(Set.of("rule", "pairs", "veto")) || !RULE.equals(data.get("rule"))
                    || !(data.get("pairs") instanceof List<?> pairs) || pairs.size() < 2 || pairs.size() > 32) {
                throw usage();
            }
            var terms = new TreeMap<String, String>();
            for (Object item : pairs) {
                if (!(item instanceof List<?> pair) || pair.size() != 2 || !(pair.get(0) instanceof String id)) {
                    throw usage();
                }
                add(terms, id, literal(pair.get(1), true));
            }
            Object stop = data.get("veto");
            return new Rules(terms, stop == null ? null : vetoTerm(stop, true));
        }

        byte[] encode() throws IOException {
            var data = new LinkedHashMap<String, Object>();
            data.put("rule", RULE);
            data.put("pairs", terms.entrySet().stream().map(e -> List.of(e.getKey(), e.getValue())).toList());
            data.put("veto", veto);
            return (McpJson.encode(data, LINE_LIMIT - 1) + "\n").getBytes(StandardCharsets.UTF_8);
        }

        String policyHash() throws IOException {
            var policy = new LinkedHashMap<String, Object>();
            policy.put("rule", RULE);
            policy.put("terms", terms);
            policy.put("veto", veto);
            return hash(McpJson.encode(policy, LINE_LIMIT).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static IOException usage() {
        return new IOException("expected [--ledger | --sha256 HEX] (--rules FILE | [--veto TEXT] ID=TEXT ID=TEXT ...) -- FILE ..."
                + " or --export-rules [--veto TEXT] ID=TEXT ID=TEXT ...");
    }

    private record Options(Rules rules, String expected, boolean ledger, boolean export, List<String> files) {
        static Options parse(String[] args) throws IOException {
            var terms = new TreeMap<String, String>();
            String veto = null;
            String profile = null;
            String expected = null;
            boolean ledger = false;
            boolean export = args.length > 0 && "--export-rules".equals(args[0]);
            int i = export ? 1 : 0;
            for (; i < args.length && !"--".equals(args[i]); i++) {
                String arg = args[i];
                if ("--ledger".equals(arg) && !ledger && !export) {
                    ledger = true;
                } else if ("--sha256".equals(arg) && expected == null && !export && i + 1 < args.length) {
                    expected = args[++i];
                    if (!expected.matches("[0-9a-f]{64}")) throw usage();
                } else if ("--rules".equals(arg) && profile == null && !export && i + 1 < args.length) {
                    profile = args[++i];
                } else if ("--veto".equals(arg) && veto == null && i + 1 < args.length) {
                    veto = Rules.vetoTerm(args[++i], export);
                } else {
                    int split = arg.indexOf('=');
                    if (split < 1) throw usage();
                    Rules.add(terms, arg.substring(0, split), Rules.literal(arg.substring(split + 1), export));
                }
            }
            if (profile == null ? terms.size() < 2 : !terms.isEmpty() || veto != null) throw usage();
            if (export) {
                if (i != args.length) throw usage();
                return new Options(new Rules(terms, veto), null, false, true, List.of());
            }
            if (args.length - i < 2 || args.length - i > 129 || ledger && expected != null) throw usage();
            Rules rules = profile == null ? new Rules(terms, veto) : Rules.load(profile);
            return new Options(rules, expected, ledger, false, List.copyOf(Arrays.asList(args).subList(i + 1, args.length)));
        }
    }

    private record Observation(String origin, Map<String, Integer> lines, int vetoLine) {
        Map<String, Object> signal(Options options) {
            var losses = new TreeMap<String, Integer>();
            for (String id : options.rules().terms().keySet()) {
                if (lines.size() != 1) losses.put(id, null);
                else losses.put(id, lines.containsKey(id) ? 0 : 1000);
            }
            var row = new LinkedHashMap<String, Object>();
            row.put("origin", origin);
            row.put("weight", 1);
            row.put("loss", losses);
            row.put("veto", vetoLine != 0);
            return row;
        }
    }

    static byte[] run(String... args) throws IOException, InterruptedException, TimeoutException {
        Options options = Options.parse(args);
        if (options.export()) return options.rules().encode();
        var deadline = AgentDeadline.start(Duration.ofMinutes(1));
        String policy = options.rules().policyHash();
        var groups = new TreeMap<String, Observation>();
        var occurrences = new TreeMap<String, Integer>();
        var evidence = new ArrayList<Map<String, Object>>();
        int remaining = TOTAL_LIMIT;
        for (String path : options.files()) {
            deadline.check();
            byte[] bytes = read(path, Math.min(remaining, FILE_LIMIT), "file " + (evidence.size() + 1));
            remaining -= bytes.length;
            String digest = hash(bytes);
            Observation observation = groups.get(digest);
            if (observation == null) {
                observation = measure(options, policy, digest, bytes, deadline);
                groups.put(digest, observation);
            }
            occurrences.merge(observation.origin(), 1, Integer::sum);
            var link = new LinkedHashMap<String, Object>();
            link.put("file", evidence.size() + 1);
            link.put("sha256", digest);
            link.put("origin", observation.origin());
            link.put("firstLines", observation.lines());
            link.put("vetoLine", observation.vetoLine() == 0 ? null : observation.vetoLine());
            evidence.add(link);
        }
        byte[] ledger = project(options, groups, occurrences);
        deadline.check();
        if (options.ledger()) return ledger;
        String[] replay = options.expected() == null ? new String[0] : new String[]{"--sha256", options.expected()};
        var result = new LinkedHashMap<>(SignalChoiceMain.evaluate(new ByteArrayInputStream(ledger), replay));
        result.put("policySha256", policy);
        result.put("sources", evidence);
        return (McpJson.encode(result, 2 * FILE_LIMIT) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] read(String file, int limit, String label) throws IOException {
        try {
            Path path = Path.of(file);
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
            try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = in.readNBytes(limit + 1);
                if (bytes.length <= limit) return bytes;
            }
        } catch (IOException | IllegalArgumentException failure) {
            throw new IOException("cannot read regular " + label);
        }
        throw new IOException("input byte limit exceeded at " + label);
    }

    private static Observation measure(Options options, String policy, String digest, byte[] bytes,
                                       AgentDeadline deadline)
            throws IOException, InterruptedException, TimeoutException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        if (text.indexOf('\0') >= 0) throw new IOException("binary input");
        var lines = new TreeMap<String, Integer>();
        for (var entry : options.rules().terms().entrySet()) {
            int line = WorkspaceTools.firstLiteralLine(text, entry.getValue(), deadline);
            if (line != 0) lines.put(entry.getKey(), line);
        }
        int veto = options.rules().veto() == null ? 0 : WorkspaceTools.firstLiteralLine(text, options.rules().veto(), deadline);
        return new Observation(hash((policy + ":" + digest).getBytes(StandardCharsets.US_ASCII)), lines, veto);
    }

    /** Emit canonical rows in origin order. Retain copy counts for replay without giving copies more votes. */
    private static byte[] project(Options options, Map<String, Observation> groups,
                                  Map<String, Integer> occurrences) throws IOException {
        var header = new LinkedHashMap<String, Object>();
        header.put("version", 1);
        header.put("templates", List.copyOf(options.rules().terms().keySet()));
        header.put("groups", groups.size());
        header.put("coverage", 500);
        header.put("maximum", 499);
        header.put("margin", 0);
        var output = new ByteArrayOutputStream();
        output.writeBytes(line(header));
        var sorted = new TreeMap<String, Observation>();
        for (Observation item : groups.values()) sorted.put(item.origin(), item);
        for (Observation item : sorted.values()) {
            byte[] row = line(item.signal(options));
            for (int i = 0; i < occurrences.get(item.origin()); i++) output.writeBytes(row);
        }
        return output.toByteArray();
    }

    private static byte[] line(Object value) throws IOException {
        return (McpJson.encode(value, LINE_LIMIT) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
