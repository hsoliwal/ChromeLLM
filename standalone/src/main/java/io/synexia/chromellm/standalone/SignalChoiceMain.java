// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
package io.synexia.chromellm.standalone;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Read one host-ordered UTF-8 JSON Lines stream, propose a template or hold, and stop.
 * No provider, file lookup or execution. Keep the input as the source ledger.
 */
final class SignalChoiceMain {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.-]{1,128}");
    private static final BigInteger SCALE = BigInteger.valueOf(1000);
    private static final int LINE_LIMIT = 65536;
    private static final int UNKNOWN = -1;

    private SignalChoiceMain() { }

    public static void main(String[] args) throws IOException {
        String json = McpJson.encode(evaluate(System.in, args), 256 * 1024);
        System.out.write((json + "\n").getBytes(StandardCharsets.UTF_8));
        if (System.out.checkError()) throw new IOException("output failed");
    }

    private record Policy(List<String> templates, long groups, int coverage, int maximum, int margin) {
        static Policy read(Map<?, ?> header) throws IOException {
            if (!header.keySet().equals(Set.of("version", "templates", "groups", "coverage", "maximum", "margin"))
                    || !(header.get("templates") instanceof List<?> ids) || ids.isEmpty() || ids.size() > 128) {
                throw invalid();
            }
            number(header.get("version"), 1, 1);
            var names = new TreeSet<String>();
            for (Object id : ids) if (!names.add(identifier(id))) throw invalid();
            return new Policy(List.copyOf(names), number(header.get("groups"), 0, Long.MAX_VALUE),
                    perMille(header.get("coverage")), perMille(header.get("maximum")), perMille(header.get("margin")));
        }
    }

    private record Signal(String origin, BigInteger weight, List<Integer> losses, boolean veto) {
        static Signal read(Map<?, ?> row, List<String> names) throws IOException {
            if (!row.keySet().equals(Set.of("origin", "weight", "loss", "veto"))
                    || !(row.get("veto") instanceof Boolean veto) || !(row.get("loss") instanceof Map<?, ?> loss)
                    || loss.size() != names.size()) throw invalid();
            var terms = new ArrayList<Integer>(names.size());
            for (String name : names) {
                if (!loss.containsKey(name)) throw invalid();
                terms.add(loss.get(name) == null ? UNKNOWN : perMille(loss.get(name)));
            }
            return new Signal(identifier(row.get("origin")), BigInteger.valueOf(number(row.get("weight"), 1,
                    Long.MAX_VALUE)), List.copyOf(terms), veto);
        }
    }

    /** Keep the denominator shared across all templates. Do not average local averages. */
    private static final class Distance {
        private BigInteger known = BigInteger.ZERO;
        private BigInteger lower = BigInteger.ZERO;

        void add(BigInteger weight, int loss) {
            if (loss == UNKNOWN) return;
            known = known.add(weight);
            lower = lower.add(weight.multiply(BigInteger.valueOf(loss)));
        }

        BigInteger upper(BigInteger total) {
            return lower.add(total.subtract(known).multiply(SCALE));
        }
    }

    /** Consume all groups before emitting a decision. Memory depends on the roster and line limit. */
    static Map<String, Object> evaluate(InputStream stream, String... args) throws IOException {
        String expected = null;
        String inspect = null;
        for (int i = 0; i < args.length; i += 2) {
            if (i + 1 == args.length) throw invalid();
            if (args[i].equals("--sha256") && expected == null && args[i + 1].matches("[a-f0-9]{64}")) {
                expected = args[i + 1];
            } else if (args[i].equals("--inspect") && inspect == null) {
                inspect = identifier(args[i + 1]);
            } else throw invalid();
        }
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        var input = new BufferedInputStream(new DigestInputStream(stream, digest));
        var line = new byte[LINE_LIMIT];
        Map<?, ?> header = readLine(input, line);
        if (header == null) throw invalid();
        Policy policy = Policy.read(header);
        Summary summary = summarize(policy, input, line, inspect);
        return summary.receipt(HexFormat.of().formatHex(digest.digest()), expected);
    }

    private static Summary summarize(Policy policy, InputStream input, byte[] line, String inspect) throws IOException {
        var distances = new LinkedHashMap<String, Distance>();
        for (String name : policy.templates()) distances.put(name, new Distance());
        BigInteger total = BigInteger.ZERO;
        Signal previous = null;
        long groups = 0, occurrences = 0, first = 0, last = 0, firstVeto = 0;
        Map<?, ?> raw;
        while ((raw = readLine(input, line)) != null) {
            Signal signal = Signal.read(raw, policy.templates());
            occurrences++;
            if (signal.origin().equals(inspect)) {
                if (first == 0) first = occurrences + 1;
                last = occurrences + 1;
            }
            if (previous != null) {
                int order = previous.origin().compareTo(signal.origin());
                if (order > 0 || (order == 0 && !previous.equals(signal))) {
                    throw new IOException("origin order or conflicting copy at line " + (occurrences + 1));
                }
                if (order == 0) continue;
            }
            previous = signal;
            groups++;
            if (signal.veto() && firstVeto == 0) firstVeto = occurrences + 1;
            total = total.add(signal.weight());
            int i = 0;
            for (Distance d : distances.values()) d.add(signal.weight(), signal.losses().get(i++));
        }
        return new Summary(policy, distances, total, groups, occurrences, firstVeto, inspect, first, last);
    }

    private record Summary(Policy policy, Map<String, Distance> distances, BigInteger total, long groups,
                           long occurrences, long firstVeto, String inspect, long first, long last) {
        Map<String, Object> receipt(String sha, String expected) {
            String hold = null;
            if (expected != null && !expected.equals(sha)) hold = "STALE_INPUT";
            else if (groups == 0 || groups != policy.groups()) hold = "INCOMPLETE_ROSTER";
            else if (firstVeto != 0) hold = "MANDATORY_HOLD";
            var result = new LinkedHashMap<String, Object>();
            result.put("sha256", sha);
            if ("STALE_INPUT".equals(hold)) result.put("expectedSha256", expected);
            result.put("groups", groups);
            result.put("occurrences", occurrences);
            result.put("totalWeight", total.toString());
            result.put("firstVetoLine", firstVeto == 0 ? null : firstVeto);
            if (inspect != null) result.put("sourceLines", first == 0 ? List.of() : List.of(first, last));
            String winner = null;
            if (hold == null) {
                String best = null;
                BigInteger upper = null;
                var bounds = new LinkedHashMap<String, Object>();
                for (var entry : distances.entrySet()) {
                    Distance d = entry.getValue();
                    BigInteger worst = d.upper(total);
                    bounds.put(entry.getKey(), List.of(d.lower.toString(), worst.toString(), d.known.toString()));
                    if (upper == null || worst.compareTo(upper) < 0) {
                        best = entry.getKey();
                        upper = worst;
                    }
                }
                result.put("denominator", total.multiply(SCALE).toString());
                result.put("bounds", bounds);
                hold = check(policy, distances, total, best, upper);
                if (hold == null) winner = best;
            }
            result.put("status", winner == null ? "HOLD" : "CANDIDATE");
            result.put("reason", hold == null ? "MATCH" : hold);
            result.put("selected", winner);
            result.put("writeAuthorized", false);
            return result;
        }
    }

    private static String check(Policy policy, Map<String, Distance> distances, BigInteger total,
                                String best, BigInteger upper) {
        BigInteger known = distances.get(best).known;
        if (known.signum() == 0 || known.multiply(SCALE).compareTo(total.multiply(
                BigInteger.valueOf(policy.coverage()))) < 0) return "COVERAGE";
        if (upper.compareTo(total.multiply(BigInteger.valueOf(policy.maximum()))) > 0) return "DISTANT";
        BigInteger threshold = upper.add(total.multiply(BigInteger.valueOf(policy.margin())));
        for (var entry : distances.entrySet()) {
            if (!entry.getKey().equals(best) && threshold.compareTo(entry.getValue().lower) >= 0) return "OVERLAP";
        }
        return null;
    }

    private static Map<?, ?> readLine(InputStream input, byte[] buffer) throws IOException {
        int length = 0, value;
        while ((value = input.read()) != -1 && value != '\n') {
            if (length == buffer.length) throw new IOException("signal line too long");
            buffer[length++] = (byte) value;
        }
        if (value == -1 && length == 0) return null;
        String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(buffer, 0, length)).toString();
        if (!(McpJson.parse(json) instanceof Map<?, ?> object)) throw invalid();
        return object;
    }

    private static String identifier(Object value) throws IOException {
        if (value instanceof String name && ID.matcher(name).matches()) return name;
        throw invalid();
    }

    private static int perMille(Object value) throws IOException {
        return (int) number(value, 0, 1000);
    }

    private static long number(Object value, int min, long max) throws IOException {
        // Bound the representation before converting. Decimal and exponential integers agree.
        if (value instanceof BigDecimal n && n.precision() <= 38 && n.scale() >= -18 && n.scale() <= 38) {
            try {
                long exact = n.longValueExact();
                if (exact >= min && exact <= max) return exact;
            } catch (ArithmeticException nonIntegralOrTooLarge) {
                throw invalid();
            }
        }
        throw invalid();
    }

    private static IOException invalid() {
        return new IOException("invalid signal input or options");
    }
}
